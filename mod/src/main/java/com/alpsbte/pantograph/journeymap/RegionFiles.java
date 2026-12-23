package com.alpsbte.pantograph.journeymap;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.HashMap;
import java.util.Map;

/**
 * JourneyMap's map images on disk: one 512×512 PNG per region of 512×512 blocks (one pixel per block), named
 * {@code <regionX>,<regionZ>.png}, in a folder per map type ({@code day}, {@code night}, {@code topo}, ...). Pure
 * Java, no Minecraft classes.
 */
public final class RegionFiles {

	/** Blocks along one side of a region, and pixels along one side of its image. */
	public static final int REGION_SIZE = 512;
	/** The smallest image a region is scaled down to. */
	public static final int MIN_TEXTURE_SIZE = 16;

	private RegionFiles() {}

	/** One key for a region coordinate. */
	public static long key(int regionX, int regionZ) {
		return ((long) regionX << 32) | (regionZ & 0xFFFFFFFFL);
	}

	public static int regionX(long key) {
		return (int) (key >> 32);
	}

	public static int regionZ(long key) {
		return (int) key;
	}

	/** The region of a file name like {@code -12,345.png}, or null if it isn't one. */
	public static long[] parse(String fileName) {
		if (!fileName.endsWith(".png")) {
			return null;
		}
		String name = fileName.substring(0, fileName.length() - 4);
		int comma = name.indexOf(',');
		if (comma <= 0 || comma == name.length() - 1) {
			return null;
		}
		try {
			return new long[] {Integer.parseInt(name.substring(0, comma)), Integer.parseInt(name.substring(comma + 1))};
		} catch (NumberFormatException e) {
			return null;
		}
	}

	public static String fileName(int regionX, int regionZ) {
		return regionX + "," + regionZ + ".png";
	}

	/**
	 * The image size to draw a region with when it covers {@code screenPixels} on screen: the smallest power of two
	 * from {@link #MIN_TEXTURE_SIZE} to {@link #REGION_SIZE} that is at least that big, so it is never scaled up
	 * from a smaller copy than needed and at most halved on screen.
	 */
	public static int textureSize(double screenPixels) {
		int size = MIN_TEXTURE_SIZE;
		while (size < REGION_SIZE && size < screenPixels) {
			size *= 2;
		}
		return size;
	}

	/**
	 * Scales a square ARGB image down by a whole factor, averaging each block of pixels. Colours are weighted by
	 * their alpha, so the transparent (unmapped) pixels next to mapped ones don't darken them.
	 *
	 * @param argb  {@code size × size} pixels, row by row
	 * @param size  side length of the image
	 * @param factor how many pixels along a side become one
	 * @return {@code size / factor} squared pixels
	 */
	public static int[] downscale(int[] argb, int size, int factor) {
		int out = size / factor;
		int[] result = new int[out * out];
		int count = factor * factor;
		for (int oy = 0; oy < out; oy++) {
			for (int ox = 0; ox < out; ox++) {
				long a = 0, r = 0, g = 0, b = 0;
				for (int y = oy * factor; y < (oy + 1) * factor; y++) {
					int row = y * size;
					for (int x = ox * factor; x < (ox + 1) * factor; x++) {
						int pixel = argb[row + x];
						int alpha = pixel >>> 24;
						a += alpha;
						r += (long) ((pixel >> 16) & 0xFF) * alpha;
						g += (long) ((pixel >> 8) & 0xFF) * alpha;
						b += (long) (pixel & 0xFF) * alpha;
					}
				}
				result[oy * out + ox] = a == 0 ? 0
						: (int) (Math.round((double) a / count) << 24 | (r / a) << 16 | (g / a) << 8 | (b / a));
			}
		}
		return result;
	}

	/** The regions in a folder and when each was last written (milliseconds). Empty if there is no such folder. */
	public static Map<Long, Long> scan(Path folder) {
		Map<Long, Long> regions = new HashMap<>();
		if (folder == null || !Files.isDirectory(folder)) {
			return regions;
		}
		try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, "*.png")) {
			for (Path file : files) {
				long[] region = parse(file.getFileName().toString());
				if (region == null) {
					continue;
				}
				try {
					BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class);
					if (attributes.isRegularFile() && attributes.size() > 0) {
						regions.put(key((int) region[0], (int) region[1]), attributes.lastModifiedTime().toMillis());
					}
				} catch (IOException e) {
					// Deleted or being replaced right now: picked up by the next scan.
				}
			}
		} catch (IOException e) {
			// Folder gone: no regions.
		}
		return regions;
	}
}
