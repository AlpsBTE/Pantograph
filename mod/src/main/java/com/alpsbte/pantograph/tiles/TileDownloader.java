package com.alpsbte.pantograph.tiles;

import com.alpsbte.pantograph.Pantograph;
import com.mojang.blaze3d.platform.NativeImage;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.BlockingDeque;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.IntPredicate;
import java.util.function.IntUnaryOperator;
import java.util.stream.IntStream;
import javax.imageio.ImageIO;

/**
 * Loads tiles in the background: disk cache first, then the tile server. Decoded images are handed
 * to the sink from background threads; the sink must pass them on to the render thread.
 *
 * <p>Network use follows the OSM tile usage policy: an identifying User-Agent, few parallel
 * connections, cached tiles are only revalidated after they expire (at least 7 days), and the
 * downloader backs off when the server reports errors or rate limits. Requests the map no longer
 * needs (scrolled or zoomed away) are dropped before they are sent, newest requests go first.
 */
public final class TileDownloader implements AutoCloseable {

	/** Smallest value of all three channels for a pixel to count as "no data" white. */
	static final int NO_DATA_WHITE_MIN = 245;
	/** Fewer white pixels than this part of a tile aren't "no data", but roofs, cars or road markings. */
	static final double NO_DATA_MIN_PART = 0.01;
	/** Where imagery is missing, a corner of the tile is white, or at least this part of a side. */
	static final double NO_DATA_MIN_SIDE = 0.2;

	/** A tile not asked for again within this time is no longer on screen. */
	private static final long WANTED_WINDOW_NANOS = Duration.ofMillis(1500).toNanos();
	private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(20);
	private static final long MAX_BACKOFF_MILLIS = 60_000;

	/** Why a tile can't be shown. */
	public enum Failure {
		/** A network or server error: a later request may succeed. */
		TEMPORARY,
		/**
		 * The server has no such tile (404 or another client error). Often it just doesn't go this deep
		 * here, e.g. a national orthophoto that has its deepest zoom only in some cities.
		 */
		NOT_FOUND,
		/** The tile came but can't be shown, or is a blank white tile that marks "no map here". */
		UNUSABLE
	}

	/** What a load produced, for {@link TileTextures}. */
	public sealed interface Delivery {
		TileDownloader origin();

		TileKey key();

		/**
		 * A decoded tile. The receiver owns (and must close) the image.
		 *
		 * @param transparent whether some pixels are transparent (no data), so something should be drawn underneath
		 */
		record Image(TileDownloader origin, TileKey key, NativeImage image, boolean transparent) implements Delivery {}

		/** Nothing to show, and why. */
		record Failed(TileDownloader origin, TileKey key, Failure failure) implements Delivery {}

		/** No longer on screen: dropped without loading. */
		record Dropped(TileDownloader origin, TileKey key) implements Delivery {}
	}

	/** Shared, as each has a thread of its own, and every layer in a list has a downloader for its picture. */
	static final HttpClient HTTP = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(10))
			.followRedirects(HttpClient.Redirect.NORMAL)
			.build();

	private final TileSource source;
	private final TileDiskCache cache;
	private final String userAgent;
	private final Consumer<Delivery> sink;

	private final ExecutorService diskPool;
	private final BlockingDeque<TileKey> netQueue = new LinkedBlockingDeque<>();
	private final Set<TileKey> inFlight = ConcurrentHashMap.newKeySet();
	private final ConcurrentHashMap<TileKey, Long> wantedAt = new ConcurrentHashMap<>();
	private final Thread[] workers;

	private final AtomicInteger consecutiveFailures = new AtomicInteger();
	private volatile long pausedUntilMillis = 0;
	private volatile boolean closed = false;

	private final AtomicInteger downloads = new AtomicInteger();
	private final AtomicInteger cacheHits = new AtomicInteger();

	public TileDownloader(TileSource source, TileDiskCache cache, int connections, String userAgent, Consumer<Delivery> sink) {
		this.source = source;
		this.cache = cache;
		this.userAgent = userAgent;
		this.sink = sink;
		this.diskPool = Executors.newSingleThreadExecutor(Thread.ofPlatform().name("Pantograph tile cache").daemon().factory());
		this.workers = new Thread[connections];
		for (int i = 0; i < connections; i++) {
			this.workers[i] = Thread.ofPlatform().name("Pantograph tile download #" + (i + 1)).daemon().start(this::networkLoop);
		}
	}

	public TileSource source() {
		return this.source;
	}

	/** Load a tile. Call once per tile; {@link #touch} keeps it wanted while it is on screen. */
	public void load(TileKey key) {
		this.touch(key);
		try {
			this.diskPool.execute(() -> this.loadFromDisk(key));
		} catch (RejectedExecutionException e) {
			// closed
		}
	}

	/** The tile is still on screen. */
	public void touch(TileKey key) {
		this.wantedAt.put(key, System.nanoTime());
	}

	public int queuedDownloads() {
		return this.netQueue.size() + this.inFlight.size();
	}

	public int downloads() {
		return this.downloads.get();
	}

	public int cacheHits() {
		return this.cacheHits.get();
	}

	@Override
	public void close() {
		this.closed = true;
		this.diskPool.shutdownNow();
		for (Thread worker : this.workers) {
			worker.interrupt();
		}
		this.netQueue.clear();
		this.wantedAt.clear();
	}

	private boolean isWanted(TileKey key) {
		Long at = this.wantedAt.get(key);
		return at != null && System.nanoTime() - at < WANTED_WINDOW_NANOS;
	}

	private void loadFromDisk(TileKey key) {
		if (this.closed) return;
		Optional<TileDiskCache.Entry> cached;
		try {
			cached = this.cache.read(key);
		} catch (IOException e) {
			Pantograph.LOGGER.debug("Could not read cached tile {}", key, e);
			cached = Optional.empty();
		}

		if (cached.isPresent()) {
			NativeImage image = decode(key, cached.get().data());
			if (image != null) {
				this.cacheHits.incrementAndGet();
				this.deliver(this.imageDelivery(key, image));
				if (cached.get().isFresh(Instant.now())) {
					this.wantedAt.remove(key);
					return;
				}
				// Stale: shown already, revalidate in the background.
			}
		}

		if (!this.isWanted(key)) {
			this.wantedAt.remove(key);
			if (cached.isEmpty()) {
				this.deliver(new Delivery.Dropped(this, key));
			}
			return;
		}
		this.netQueue.offerFirst(key);
	}

	private void networkLoop() {
		while (!this.closed) {
			TileKey key;
			try {
				long pause = this.pausedUntilMillis - System.currentTimeMillis();
				if (pause > 0) {
					Thread.sleep(pause);
				}
				key = this.netQueue.takeFirst();
			} catch (InterruptedException e) {
				return;
			}
			if (!this.isWanted(key)) {
				this.wantedAt.remove(key);
				this.deliver(new Delivery.Dropped(this, key));
				continue;
			}
			if (!this.inFlight.add(key)) {
				continue;
			}
			try {
				this.download(key);
			} catch (InterruptedException e) {
				return;
			} finally {
				this.inFlight.remove(key);
				this.wantedAt.remove(key);
			}
		}
	}

	private void download(TileKey key) throws InterruptedException {
		Optional<TileDiskCache.Entry> cached;
		try {
			cached = this.cache.read(key);
		} catch (IOException e) {
			cached = Optional.empty();
		}

		HttpRequest.Builder request = HttpRequest.newBuilder(this.source.uri(key))
				.timeout(REQUEST_TIMEOUT)
				.header("User-Agent", this.userAgent)
				.GET();
		cached.map(TileDiskCache.Entry::etag).ifPresent(etag -> request.header("If-None-Match", etag));
		cached.map(TileDiskCache.Entry::lastModified).ifPresent(lm -> request.header("If-Modified-Since", lm));

		HttpResponse<byte[]> response;
		try {
			response = HTTP.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
		} catch (IOException e) {
			if (this.closed) return;
			Pantograph.LOGGER.debug("Tile {} failed: {}", key, e.toString());
			this.backOff();
			this.failUnlessCached(key, cached, Failure.TEMPORARY);
			return;
		}

		int status = response.statusCode();
		if (status == 304 && cached.isPresent()) {
			this.consecutiveFailures.set(0);
			try {
				this.cache.refresh(key, cached.get(), response.headers());
			} catch (IOException e) {
				Pantograph.LOGGER.debug("Could not update cached tile {}", key, e);
			}
			return;
		}

		if (status == 200) {
			this.consecutiveFailures.set(0);
			this.downloads.incrementAndGet();
			byte[] body = this.source.withoutStamp(response.body());
			NativeImage image = decode(key, body);
			if (image == null) {
				this.failUnlessCached(key, cached, Failure.UNUSABLE);
				return;
			}
			try {
				this.cache.write(key, body, response.headers());
			} catch (IOException e) {
				Pantograph.LOGGER.debug("Could not cache tile {}", key, e);
			}
			this.deliver(this.imageDelivery(key, image));
			return;
		}

		if (status == 429 || status >= 500) {
			Pantograph.LOGGER.warn("Tile server answered {} for {}, backing off", status, key);
			this.backOff();
			this.failUnlessCached(key, cached, Failure.TEMPORARY);
			return;
		}

		// 404 and other client errors: the tile doesn't exist (e.g. beyond the server's zoom).
		Pantograph.LOGGER.debug("Tile server answered {} for {}", status, key);
		this.failUnlessCached(key, cached, Failure.NOT_FOUND);
	}

	/**
	 * What to hand on for a decoded tile: a completely white tile of a source that marks missing tiles
	 * that way counts as missing; otherwise the image, noting whether it has transparent pixels (its own, or
	 * those made transparent: "no data" and what is outside the source's outline), so what is below gets drawn.
	 */
	private Delivery imageDelivery(TileKey key, NativeImage image) {
		PixelReader pixels = image::getPixel;
		if (!eraseNoData(this.source, key, image.getWidth(), image.getHeight(), pixels,
				(x, y) -> image.setPixel(x, y, image.getPixel(x, y) & 0x00FFFFFF))) {
			image.close();
			return new Delivery.Failed(this, key, Failure.UNUSABLE);
		}
		return new Delivery.Image(this, key, image, hasTransparency(image.getWidth(), image.getHeight(), pixels));
	}

	/**
	 * Erases what isn't the source's imagery: "no data" white, and what is outside its outline.
	 *
	 * @return false if the tile is completely white, and so counts as missing
	 */
	public static boolean eraseNoData(TileSource source, TileKey key, int width, int height, PixelReader pixels, Outline.Eraser eraser) {
		if ((source.whiteTileIsMissing() || source.whiteIsNoData()) && isBlankWhite(width, height, pixels)) {
			return false;
		}
		if (source.whiteIsNoData()) {
			clearNoDataWhite(width, height, pixels, eraser);
		}
		if (source.outline() != null) {
			source.outline().cut(key, width, height, eraser);
		}
		return true;
	}

	/** Reads one pixel as ARGB. */
	@FunctionalInterface
	public interface PixelReader {
		int argb(int x, int y);
	}

	/** Whether every pixel is opaque near-white: an empty tile of a source that pads its edges with white. */
	static boolean isBlankWhite(int width, int height, PixelReader pixels) {
		return all(width, height, pixels, argb -> (argb >>> 24) == 0xFF && isNoDataWhite(argb));
	}

	/** Whether every pixel is fully transparent. */
	static boolean isEmpty(int width, int height, PixelReader pixels) {
		return all(width, height, pixels, argb -> (argb >>> 24) == 0);
	}

	/** Whether any pixel isn't fully opaque (e.g. a PNG that is transparent outside the source's area). */
	static boolean hasTransparency(int width, int height, PixelReader pixels) {
		return !all(width, height, pixels, argb -> (argb >>> 24) == 0xFF);
	}

	private static boolean all(int width, int height, PixelReader pixels, IntPredicate condition) {
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				if (!condition.test(pixels.argb(x, y))) {
					return false;
				}
			}
		}
		return true;
	}

	/** Makes near-white pixels transparent, if there are enough of them to be "no data". */
	static void clearNoDataWhite(int width, int height, PixelReader pixels, Outline.Eraser eraser) {
		int white = 0;
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				if (isNoDataWhite(pixels.argb(x, y))) {
					white++;
				}
			}
		}
		if (white < NO_DATA_MIN_PART * width * height
				|| !isNoDataSide(width, x -> pixels.argb(x, 0)) && !isNoDataSide(width, x -> pixels.argb(x, height - 1))
				&& !isNoDataSide(height, y -> pixels.argb(0, y)) && !isNoDataSide(height, y -> pixels.argb(width - 1, y))) {
			return;
		}
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				if (isNoDataWhite(pixels.argb(x, y))) {
					eraser.erase(x, y);
				}
			}
		}
	}

	private static boolean isNoDataSide(int length, IntUnaryOperator argb) {
		return isNoDataWhite(argb.applyAsInt(0)) || isNoDataWhite(argb.applyAsInt(length - 1))
				|| IntStream.range(0, length).map(argb).filter(TileDownloader::isNoDataWhite).count() >= NO_DATA_MIN_SIDE * length;
	}

	static boolean isNoDataWhite(int argb) {
		int r = (argb >> 16) & 0xFF;
		int g = (argb >> 8) & 0xFF;
		int b = argb & 0xFF;
		return Math.min(r, Math.min(g, b)) >= NO_DATA_WHITE_MIN;
	}

	private void failUnlessCached(TileKey key, Optional<TileDiskCache.Entry> cached, Failure failure) {
		if (cached.isEmpty()) {
			this.deliver(new Delivery.Failed(this, key, failure));
		}
	}

	private void backOff() {
		int failures = this.consecutiveFailures.incrementAndGet();
		long delay = Math.min(MAX_BACKOFF_MILLIS, 500L << Math.min(failures, 10));
		this.pausedUntilMillis = System.currentTimeMillis() + delay;
	}

	private void deliver(Delivery delivery) {
		if (this.closed) {
			if (delivery instanceof Delivery.Image image) {
				image.image().close();
			}
			return;
		}
		this.sink.accept(delivery);
	}

	/** PNG through Minecraft's decoder, anything else (JPEG, ...) through ImageIO. Null if undecodable. */
	private static NativeImage decode(TileKey key, byte[] data) {
		if (isPng(data)) {
			try {
				return NativeImage.read(data);
			} catch (IOException e) {
				Pantograph.LOGGER.debug("Could not decode tile {}", key, e);
				return null;
			}
		}
		try {
			BufferedImage buffered = ImageIO.read(new ByteArrayInputStream(data));
			if (buffered == null) {
				Pantograph.LOGGER.debug("Tile {} is not an image ({} bytes)", key, data.length);
				return null;
			}
			NativeImage image = new NativeImage(buffered.getWidth(), buffered.getHeight(), false);
			for (int y = 0; y < buffered.getHeight(); y++) {
				for (int x = 0; x < buffered.getWidth(); x++) {
					image.setPixel(x, y, buffered.getRGB(x, y));
				}
			}
			return image;
		} catch (IOException | RuntimeException | LinkageError e) {
			Pantograph.LOGGER.debug("Could not decode tile {}", key, e);
			return null;
		}
	}

	private static boolean isPng(byte[] data) {
		return data.length > 8 && (data[0] & 0xFF) == 0x89 && data[1] == 'P' && data[2] == 'N' && data[3] == 'G';
	}
}
