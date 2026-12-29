package com.alpsbte.pantograph.tiles;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.net.http.HttpHeaders;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Optional;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;

/**
 * Tiles on disk: {@code <root>/<z>/<x>/<y>.tile} holds the bytes as served, {@code <y>.meta} the
 * expiry and validators. Thread-safe: writes go to a temp file and are moved into place.
 */
public final class TileDiskCache {

	/**
	 * Tiles are kept at least this long before asking the server again, whatever its headers say.
	 * The OSM tile policy asks clients to cache for at least 7 days.
	 */
	public static final Duration MIN_TTL = Duration.ofDays(7);
	/** The same for a tile with nothing on it: some servers send one when they can't reach the data. */
	static final Duration MIN_TTL_EMPTY = Duration.ofHours(1);

	private static final Pattern MAX_AGE = Pattern.compile("(?:^|[,\\s])max-age\\s*=\\s*\"?(\\d+)\"?", Pattern.CASE_INSENSITIVE);

	private final Path root;

	public TileDiskCache(Path root) {
		this.root = root;
	}

	public Path root() {
		return this.root;
	}

	/**
	 * @param data         the tile as served (PNG, JPEG, ...)
	 * @param expiresAt    when to revalidate
	 * @param etag         ETag of the response, or null
	 * @param lastModified Last-Modified of the response, or null
	 */
	public record Entry(byte[] data, Instant expiresAt, String etag, String lastModified) {

		public boolean isFresh(Instant now) {
			return now.isBefore(this.expiresAt);
		}
	}

	public Optional<Entry> read(TileKey key) throws IOException {
		byte[] data;
		try {
			data = Files.readAllBytes(this.dataPath(key));
		} catch (NoSuchFileException e) {
			return Optional.empty();
		}
		Properties meta = new Properties();
		try (Reader reader = Files.newBufferedReader(this.metaPath(key))) {
			meta.load(reader);
		} catch (NoSuchFileException e) {
			// Data without meta: treat as expired, so it's served while being revalidated.
		}
		Instant expiresAt = Instant.EPOCH;
		try {
			expiresAt = Instant.ofEpochMilli(Long.parseLong(meta.getProperty("expires", "0")));
		} catch (NumberFormatException ignored) {
			// expired
		}
		return Optional.of(new Entry(data, expiresAt, meta.getProperty("etag"), meta.getProperty("lastModified")));
	}

	/** A tile just as it was served. */
	public void write(TileKey key, byte[] data, HttpHeaders headers) throws IOException {
		this.write(key, new Entry(data, expiry(headers, Instant.now(), isEmpty(data)),
				headers.firstValue("ETag").orElse(null), headers.firstValue("Last-Modified").orElse(null)));
	}

	public void write(TileKey key, Entry entry) throws IOException {
		Path data = this.dataPath(key);
		Files.createDirectories(data.getParent());
		replace(data, tmp -> Files.write(tmp, entry.data()));
		this.writeMeta(key, entry.expiresAt(), entry.etag(), entry.lastModified());
	}

	/** After a 304: the stored tile is still good. */
	public void refresh(TileKey key, Entry stored, HttpHeaders headers) throws IOException {
		this.writeMeta(key, expiry(headers, Instant.now(), isEmpty(stored.data())),
				headers.firstValue("ETag").orElse(stored.etag()), headers.firstValue("Last-Modified").orElse(stored.lastModified()));
	}

	private static boolean isEmpty(byte[] data) {
		if (!"image/png".equals(TileFetcher.contentType(data))) {
			return false;
		}
		try {
			BufferedImage tile = ImageIO.read(new ByteArrayInputStream(data));
			return tile != null && TileDownloader.isEmpty(tile.getWidth(), tile.getHeight(), tile::getRGB);
		} catch (IOException | RuntimeException | LinkageError e) {
			return false;
		}
	}

	private void writeMeta(TileKey key, Instant expiresAt, String etag, String lastModified) throws IOException {
		Properties meta = new Properties();
		meta.setProperty("expires", Long.toString(expiresAt.toEpochMilli()));
		if (etag != null) meta.setProperty("etag", etag);
		if (lastModified != null) meta.setProperty("lastModified", lastModified);
		Path path = this.metaPath(key);
		Files.createDirectories(path.getParent());
		replace(path, tmp -> {
			try (Writer writer = Files.newBufferedWriter(tmp)) {
				meta.store(writer, null);
			}
		});
	}

	Path dataPath(TileKey key) {
		return this.root.resolve(Integer.toString(key.z())).resolve(Integer.toString(key.x())).resolve(key.y() + ".tile");
	}

	Path metaPath(TileKey key) {
		return this.root.resolve(Integer.toString(key.z())).resolve(Integer.toString(key.x())).resolve(key.y() + ".meta");
	}

	/**
	 * When a response expires: the later of what the server allows (Cache-Control max-age, else
	 * Expires relative to Date) and {@link #MIN_TTL}, or {@link #MIN_TTL_EMPTY}.
	 */
	static Instant expiry(HttpHeaders headers, Instant now, boolean empty) {
		Duration ttl = Duration.ZERO;

		Optional<String> cacheControl = headers.firstValue("Cache-Control");
		Matcher maxAge = MAX_AGE.matcher(cacheControl.orElse(""));
		if (maxAge.find()) {
			try {
				ttl = Duration.ofSeconds(Long.parseLong(maxAge.group(1)));
			} catch (NumberFormatException ignored) {
				// absurdly large: the least applies
			}
		} else {
			Optional<Instant> expires = headers.firstValue("Expires").flatMap(TileDiskCache::parseHttpDate);
			if (expires.isPresent()) {
				// Relative to the server's clock, in case ours is off.
				Instant date = headers.firstValue("Date").flatMap(TileDiskCache::parseHttpDate).orElse(now);
				ttl = Duration.between(date, expires.get());
			}
		}

		Duration least = empty ? MIN_TTL_EMPTY : MIN_TTL;
		return now.plus(ttl.compareTo(least) < 0 ? least : ttl);
	}

	static Optional<Instant> parseHttpDate(String value) {
		try {
			return Optional.of(ZonedDateTime.parse(value.trim(), DateTimeFormatter.RFC_1123_DATE_TIME.withLocale(Locale.ROOT)).toInstant());
		} catch (DateTimeParseException e) {
			return Optional.empty();
		}
	}

	private interface FileWriter {
		void write(Path tmp) throws IOException;
	}

	private static void replace(Path target, FileWriter writer) throws IOException {
		Path tmp = Files.createTempFile(target.getParent(), target.getFileName().toString(), ".tmp");
		try {
			writer.write(tmp);
			try {
				Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (AtomicMoveNotSupportedException e) {
				Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
			}
		} finally {
			Files.deleteIfExists(tmp);
		}
	}
}
