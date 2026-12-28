package com.alpsbte.pantograph.tiles;

import com.alpsbte.pantograph.Pantograph;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import javax.imageio.ImageIO;

/**
 * Tiles as served, for the map in the browser: from the disk cache the in-game map uses too, else from the tile
 * server. Blocks the calling thread. Keeps to the same rules as {@link TileDownloader}: an identifying User-Agent, few
 * parallel connections, no revalidation before a tile expires, and backing off on errors.
 */
public final class TileFetcher {

	private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(20);
	private static final long MAX_BACKOFF_MILLIS = 60_000;
	/** How often a tile waiting for a connection is checked for still being wanted. */
	private static final long WANTED_CHECK_MILLIS = 100;

	/** A tile's bytes, or why there are none (then {@code data} is null). */
	public record Result(byte[] data, TileDownloader.Failure failure) {}

	private final TileSource source;
	private final TileDiskCache cache;
	private final String userAgent;
	private final Semaphore connections;
	private int consecutiveFailures = 0;
	private long pausedUntilMillis = 0;

	public TileFetcher(TileSource source, TileDiskCache cache, int connections, String userAgent) {
		this.source = source;
		this.cache = cache;
		this.userAgent = userAgent;
		this.connections = new Semaphore(connections, true);
	}

	/**
	 * @param wanted whether the tile is still needed: asked until its download starts, which then runs to its end
	 * @return null if it isn't wanted anymore
	 */
	public Result fetch(TileKey key, BooleanSupplier wanted) throws InterruptedException {
		if (!wanted.getAsBoolean()) {
			return null;
		}
		Optional<TileDiskCache.Entry> cached = this.readCache(key);
		if (cached.isPresent() && cached.get().isFresh(Instant.now())) {
			return new Result(cached.get().data(), null);
		}
		while (!this.connections.tryAcquire(WANTED_CHECK_MILLIS, TimeUnit.MILLISECONDS)) {
			if (!wanted.getAsBoolean()) {
				return null;
			}
		}
		try {
			if (!wanted.getAsBoolean()) {
				return null;
			}
			// Another request may have fetched it while this one waited.
			cached = this.readCache(key);
			if (cached.isPresent() && cached.get().isFresh(Instant.now())) {
				return new Result(cached.get().data(), null);
			}
			Result result = this.paused() ? new Result(null, TileDownloader.Failure.TEMPORARY) : this.download(key, cached);
			// An expired tile is better than none.
			return result.data() == null && cached.isPresent() ? new Result(cached.get().data(), null) : result;
		} finally {
			this.connections.release();
		}
	}

	private Optional<TileDiskCache.Entry> readCache(TileKey key) {
		try {
			return this.cache.read(key).filter(entry -> contentType(entry.data()) != null);
		} catch (IOException e) {
			Pantograph.LOGGER.debug("Could not read cached tile {}", key, e);
			return Optional.empty();
		}
	}

	private Result download(TileKey key, Optional<TileDiskCache.Entry> cached) throws InterruptedException {
		HttpRequest.Builder request = HttpRequest.newBuilder(this.source.uri(key))
				.timeout(REQUEST_TIMEOUT)
				.header("User-Agent", this.userAgent)
				.GET();
		cached.map(TileDiskCache.Entry::etag).ifPresent(etag -> request.header("If-None-Match", etag));
		cached.map(TileDiskCache.Entry::lastModified).ifPresent(lm -> request.header("If-Modified-Since", lm));
		HttpResponse<byte[]> response;
		try {
			response = TileDownloader.HTTP.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
		} catch (IOException e) {
			Pantograph.LOGGER.debug("Tile {} failed: {}", key, e.toString());
			this.backOff();
			return new Result(null, TileDownloader.Failure.TEMPORARY);
		}

		int status = response.statusCode();
		Instant now = Instant.now();
		String etag = response.headers().firstValue("ETag").orElse(null);
		String lastModified = response.headers().firstValue("Last-Modified").orElse(null);
		if (status == 304 && cached.isPresent()) {
			this.succeeded();
			TileDiskCache.Entry old = cached.get();
			try {
				this.cache.refresh(key, TileDiskCache.expiry(response.headers(), now, false), etag != null ? etag : old.etag(), lastModified != null ? lastModified : old.lastModified());
			} catch (IOException e) {
				Pantograph.LOGGER.debug("Could not update cached tile {}", key, e);
			}
			return new Result(old.data(), null);
		}
		if (status == 200) {
			this.succeeded();
			byte[] body = response.body();
			if (contentType(body) == null) {
				return new Result(null, TileDownloader.Failure.UNUSABLE);
			}
			try {
				this.cache.write(key, new TileDiskCache.Entry(body, TileDiskCache.expiry(response.headers(), now, isEmpty(body)), etag, lastModified));
			} catch (IOException e) {
				Pantograph.LOGGER.debug("Could not cache tile {}", key, e);
			}
			return new Result(body, null);
		}
		if (status == 429 || status >= 500) {
			Pantograph.LOGGER.warn("Tile server answered {} for {}, backing off", status, key);
			this.backOff();
			return new Result(null, TileDownloader.Failure.TEMPORARY);
		}
		return new Result(null, TileDownloader.Failure.NOT_FOUND);
	}

	/** The image type of a tile, from its first bytes: PNG or JPEG; null for anything else. */
	public static String contentType(byte[] data) {
		if (data.length > 8 && (data[0] & 0xFF) == 0x89 && data[1] == 'P' && data[2] == 'N' && data[3] == 'G') {
			return "image/png";
		}
		return data.length > 3 && (data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8 && (data[2] & 0xFF) == 0xFF ? "image/jpeg" : null;
	}

	private static boolean isEmpty(byte[] data) throws IOException {
		if (!"image/png".equals(contentType(data))) {
			return false;
		}
		BufferedImage tile = ImageIO.read(new ByteArrayInputStream(data));
		return tile != null && TileDownloader.isEmpty(tile.getWidth(), tile.getHeight(), tile::getRGB);
	}

	private synchronized boolean paused() {
		return System.currentTimeMillis() < this.pausedUntilMillis;
	}

	private synchronized void succeeded() {
		this.consecutiveFailures = 0;
	}

	private synchronized void backOff() {
		this.consecutiveFailures++;
		this.pausedUntilMillis = System.currentTimeMillis() + Math.min(MAX_BACKOFF_MILLIS, 500L << Math.min(this.consecutiveFailures, 10));
	}
}
