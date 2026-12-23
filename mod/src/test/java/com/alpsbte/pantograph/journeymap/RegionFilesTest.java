package com.alpsbte.pantograph.journeymap;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RegionFilesTest {

	@Test
	void parsesJourneyMapRegionNames() {
		assertArrayEquals(new long[] {6160, -8971}, RegionFiles.parse("6160,-8971.png"));
		assertArrayEquals(new long[] {-1, 0}, RegionFiles.parse("-1,0.png"));
		assertNull(RegionFiles.parse("6160,-8971.jmc"));
		assertNull(RegionFiles.parse(",5.png"));
		assertNull(RegionFiles.parse("5,.png"));
		assertNull(RegionFiles.parse("a,b.png"));
		assertNull(RegionFiles.parse("overworld.png"));
		assertEquals("6160,-8971.png", RegionFiles.fileName(6160, -8971));
	}

	@Test
	void keysRoundTripNegativeCoordinates() {
		for (int[] region : new int[][] {{0, 0}, {-1, -1}, {6160, -8971}, {-200000, 300000}, {Integer.MIN_VALUE, Integer.MAX_VALUE}}) {
			long key = RegionFiles.key(region[0], region[1]);
			assertEquals(region[0], RegionFiles.regionX(key));
			assertEquals(region[1], RegionFiles.regionZ(key));
		}
	}

	@Test
	void textureSizeIsTheSmallestPowerOfTwoCoveringTheScreenSize() {
		assertEquals(16, RegionFiles.textureSize(2));
		assertEquals(16, RegionFiles.textureSize(16));
		assertEquals(32, RegionFiles.textureSize(16.5));
		assertEquals(256, RegionFiles.textureSize(200));
		assertEquals(512, RegionFiles.textureSize(300));
		// Zoomed in past one pixel per block: the full image, scaled up.
		assertEquals(512, RegionFiles.textureSize(4096));
	}

	@Test
	void downscalingIgnoresTransparentPixels() {
		int red = 0xFFFF0000;
		int clear = 0x00000000;
		// 2×2 → 1: one red pixel, three unmapped ones: red, at a quarter of the opacity.
		int[] scaled = RegionFiles.downscale(new int[] {red, clear, clear, clear}, 2, 2);
		assertEquals(1, scaled.length);
		assertEquals(0x40FF0000, scaled[0]);
		// Nothing mapped stays fully transparent.
		assertEquals(0, RegionFiles.downscale(new int[] {clear, clear, clear, clear}, 2, 2)[0]);
		// Opaque pixels average.
		int[] mixed = RegionFiles.downscale(new int[] {0xFF000000, 0xFFFFFFFF, 0xFF000000, 0xFFFFFFFF}, 2, 2);
		assertEquals(0xFF7F7F7F, mixed[0]);
		// 4×4 by 2 keeps the layout.
		int[] grid = new int[16];
		grid[0] = red;
		grid[15] = 0xFF0000FF;
		int[] quarter = RegionFiles.downscale(grid, 4, 2);
		assertEquals(4, quarter.length);
		assertEquals(0x40FF0000, quarter[0]);
		assertEquals(0, quarter[1]);
		assertEquals(0x400000FF, quarter[3]);
	}

	@Test
	void scanFindsRegionImagesOnly(@TempDir Path folder) throws Exception {
		Files.write(folder.resolve("1,2.png"), new byte[] {1});
		Files.write(folder.resolve("-3,-4.png"), new byte[] {1});
		Files.write(folder.resolve("empty,0.png"), new byte[] {1});
		Files.write(folder.resolve("5,6.png"), new byte[0]);
		Files.write(folder.resolve("c.1.2.jmc"), new byte[] {1});
		Files.createDirectory(folder.resolve("7,8.png"));
		Map<Long, Long> regions = RegionFiles.scan(folder);
		assertEquals(2, regions.size());
		assertTrue(regions.containsKey(RegionFiles.key(1, 2)));
		assertTrue(regions.containsKey(RegionFiles.key(-3, -4)));
		assertTrue(RegionFiles.scan(folder.resolve("missing")).isEmpty());
		assertTrue(RegionFiles.scan(null).isEmpty());
	}
}
