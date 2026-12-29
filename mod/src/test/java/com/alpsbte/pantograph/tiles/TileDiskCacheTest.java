package com.alpsbte.pantograph.tiles;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.http.HttpHeaders;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TileDiskCacheTest {

	private static final Instant NOW = Instant.parse("2026-12-17T12:00:00Z");

	private static HttpHeaders headers(Map<String, String> values) {
		return HttpHeaders.of(values.entrySet().stream()
				.collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, e -> List.of(e.getValue()))), (a, b) -> true);
	}

	@Test
	void shortMaxAgeIsRaisedToTheMinimum() {
		Instant expiry = TileDiskCache.expiry(headers(Map.of("Cache-Control", "max-age=3600, public")), NOW, false);
		assertEquals(NOW.plus(TileDiskCache.MIN_TTL), expiry);
	}

	@Test
	void longMaxAgeIsKept() {
		Instant expiry = TileDiskCache.expiry(headers(Map.of("Cache-Control", "public, max-age=2592000")), NOW, false);
		assertEquals(NOW.plus(Duration.ofDays(30)), expiry);
	}

	@Test
	void expiresIsRelativeToTheServerDate() {
		Instant expiry = TileDiskCache.expiry(headers(Map.of(
				"Date", "Thu, 17 Dec 2026 10:00:00 GMT",
				"Expires", "Thu, 31 Dec 2026 10:00:00 GMT")), NOW, false);
		assertEquals(NOW.plus(Duration.ofDays(14)), expiry);
	}

	@Test
	void noHeadersMeansMinimum() {
		assertEquals(NOW.plus(TileDiskCache.MIN_TTL), TileDiskCache.expiry(headers(Map.of()), NOW, false));
	}

	/** It may be empty just because the server had a problem. */
	@Test
	void emptyTilesAreAskedForAgainSooner() {
		assertEquals(NOW.plus(TileDiskCache.MIN_TTL_EMPTY), TileDiskCache.expiry(headers(Map.of()), NOW, true));
		assertEquals(NOW.plus(Duration.ofDays(1)), TileDiskCache.expiry(headers(Map.of("Cache-Control", "max-age=86400")), NOW, true));
	}

	@Test
	void writeReadRefresh(@TempDir Path dir) throws IOException {
		TileDiskCache cache = new TileDiskCache(dir);
		TileKey key = new TileKey(16, 35748, 22724);
		assertTrue(cache.read(key).isEmpty());

		byte[] data = {1, 2, 3, 4};
		cache.write(key, new TileDiskCache.Entry(data, NOW, "\"abc\"", null));
		assertEquals(dir.resolve("16/35748/22724.tile"), cache.dataPath(key));

		TileDiskCache.Entry entry = cache.read(key).orElseThrow();
		assertArrayEquals(data, entry.data());
		assertEquals("\"abc\"", entry.etag());
		assertFalse(entry.isFresh(NOW));
		assertTrue(entry.isFresh(NOW.minusSeconds(1)));

		cache.refresh(key, entry, headers(Map.of("Last-Modified", "Wed, 16 Dec 2026 10:00:00 GMT")));
		entry = cache.read(key).orElseThrow();
		assertTrue(entry.isFresh(Instant.now()));
		assertEquals("\"abc\"", entry.etag());
		assertEquals("Wed, 16 Dec 2026 10:00:00 GMT", entry.lastModified());
		try (var files = Files.list(dir.resolve("16/35748"))) {
			assertEquals(2, files.count(), "no temp files left behind");
		}
	}

	/** Also if the server says that it is still the same. */
	@Test
	void emptyTilesStayShortLived(@TempDir Path dir) throws IOException {
		TileDiskCache cache = new TileDiskCache(dir);
		TileKey key = new TileKey(1, 0, 0);
		for (int argb : new int[] {0x00000000, 0xFF405060}) {
			BufferedImage image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
			image.setRGB(0, 0, argb);
			ByteArrayOutputStream png = new ByteArrayOutputStream();
			ImageIO.write(image, "png", png);
			Instant soon = Instant.now().plus(Duration.ofDays(1));

			cache.write(key, png.toByteArray(), headers(Map.of()));
			TileDiskCache.Entry entry = cache.read(key).orElseThrow();
			assertEquals(argb != 0, entry.isFresh(soon));
			cache.refresh(key, entry, headers(Map.of()));
			assertEquals(argb != 0, cache.read(key).orElseThrow().isFresh(soon));
		}
	}

	@Test
	void sourceIdIsStableAndSafe() {
		String id = sourceId("https://tile.openstreetmap.org/{z}/{x}/{y}.png");
		assertTrue(id.matches("tile\\.openstreetmap\\.org-[0-9a-f]{8}"), id);
		assertEquals(id, sourceId("https://tile.openstreetmap.org/{z}/{x}/{y}.png"));
		assertNotEquals(id, sourceId("https://tile.openstreetmap.org/{z}/{x}/{y}@2x.png"));
		String wms = sourceId("https://data.bev.gv.at/geoserver/wms?BBOX={bbox}");
		assertTrue(wms.matches("data\\.bev\\.gv\\.at-[0-9a-f]{8}"), wms);
	}

	private static String sourceId(String urlTemplate) {
		return TileSource.of(urlTemplate, 19, "").id();
	}

	@Test
	void ancestorTile() {
		assertEquals(new TileKey(14, 8937, 5681), new TileKey(16, 35748, 22724).ancestor(2));
	}
}
