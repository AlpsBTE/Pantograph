package com.alpsbte.pantograph.browser;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.journeymap.JourneyMap;
import com.alpsbte.pantograph.journeymap.JourneyMapOverlay;
import com.alpsbte.pantograph.journeymap.RegionFiles;
import com.alpsbte.pantograph.location.ProjectionContext;
import com.alpsbte.pantograph.projection.BteProjection;
import com.alpsbte.pantograph.projection.GeoPos;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;

/** JourneyMap's map for the map in the browser: which regions it has saved, and their images. Not on the render thread. */
final class WebJourneyMap {

	private static final long SCAN_INTERVAL_MILLIS = 3_000;

	/** The regions in a folder and when they were written. */
	private record Scan(Path folder, Map<Long, Long> regions, long at) {}

	private static volatile Scan last = null;

	private WebJourneyMap() {}

	/** How many regions were found in the last seconds, or null if the page doesn't show them; for the sidebar. */
	static Integer count() {
		Scan scan = last;
		return scan == null || System.currentTimeMillis() - scan.at() > 3 * SCAN_INTERVAL_MILLIS ? null : scan.regions().size();
	}

	private static Path folder() {
		return ProjectionContext.available() ? JourneyMap.folder(Minecraft.getInstance(), Pantograph.config().journeyMap.type) : null;
	}

	/** Names the folder, so that the page doesn't mix up worlds or map types. */
	private static String key(Path folder) {
		return Integer.toHexString(folder.toString().hashCode());
	}

	/**
	 * The regions within a range, both ends included: {folder, regions: [[x, z, written at, and lat, lon of the region's
	 * corner, of the next one along X and of the next one along Z]]}.
	 */
	static synchronized JsonObject regions(int fromX, int toX, int fromZ, int toZ) {
		long now = System.currentTimeMillis();
		AtomicReference<BteProjection> projection = new AtomicReference<>();
		Path folder = BrowserBridge.onGame(() -> {
			JourneyMap.flushIfDue();
			projection.set(ProjectionContext.projection());
			return folder();
		});
		JsonObject json = new JsonObject();
		JsonArray list = new JsonArray();
		json.add("regions", list);
		if (folder == null) {
			return json;
		}
		json.addProperty("folder", key(folder));
		if (last == null || !last.folder().equals(folder) || now - last.at() > SCAN_INTERVAL_MILLIS) {
			last = new Scan(folder, RegionFiles.scan(folder), now);
		}
		last.regions().forEach((region, written) -> {
			int x = RegionFiles.regionX(region);
			int z = RegionFiles.regionZ(region);
			GeoPos[] corners = x >= fromX && x <= toX && z >= fromZ && z <= toZ ? JourneyMapOverlay.corners(projection.get(), region) : null;
			if (corners == null) {
				return; // elsewhere, or not on the map
			}
			JsonArray entry = new JsonArray();
			entry.add(x);
			entry.add(z);
			entry.add(written);
			for (GeoPos corner : corners) {
				entry.add(corner.lat());
				entry.add(corner.lon());
			}
			list.add(entry);
		});
		return json;
	}

	/** A region's image, {@code size} pixels wide; null if it isn't there (anymore), or is being written right now. */
	static byte[] image(String folderKey, int regionX, int regionZ, int size) {
		if (size < RegionFiles.MIN_TEXTURE_SIZE || size > RegionFiles.REGION_SIZE || Integer.bitCount(size) != 1) {
			return null;
		}
		// The page has the folder from the last scan.
		Scan scan = last;
		if (scan == null || !key(scan.folder()).equals(folderKey)) {
			return null;
		}
		try {
			return image(scan.folder().resolve(RegionFiles.fileName(regionX, regionZ)), size);
		} catch (IOException e) {
			return null;
		}
	}

	/** @return null if the file isn't a region's image */
	static byte[] image(Path file, int size) throws IOException {
		if (size == RegionFiles.REGION_SIZE) {
			return Files.readAllBytes(file);
		}
		BufferedImage full = ImageIO.read(file.toFile());
		int side = RegionFiles.REGION_SIZE;
		if (full == null || full.getWidth() != side || full.getHeight() != side) {
			return null;
		}
		int[] small = RegionFiles.downscale(full.getRGB(0, 0, side, side, null, 0, side), side, side / size);
		BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
		image.setRGB(0, 0, size, size, small, 0, size);
		return GameTextures.png(image);
	}
}
