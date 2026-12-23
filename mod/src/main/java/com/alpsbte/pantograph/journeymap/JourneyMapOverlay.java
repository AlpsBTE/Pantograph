package com.alpsbte.pantograph.journeymap;

import com.alpsbte.pantograph.config.PantographConfig;
import com.alpsbte.pantograph.grid.GridGeometry;
import com.alpsbte.pantograph.location.ProjectionContext;
import com.alpsbte.pantograph.map.MapView;
import com.alpsbte.pantograph.projection.BteProjection;
import com.alpsbte.pantograph.projection.GeoPos;
import com.mojang.renderpearl.api.textures.FilterMode;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import net.buildtheearth.terracore.geo.projection.OutOfProjectionBoundsException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fStack;

/**
 * Draws JourneyMap's map of the world over the map layer. Each region image is placed by the exact map position of
 * three of its corners, so it follows the turned and stretched Minecraft axes like the grid does; over one region
 * (512 blocks) the projection is as good as linear. Render thread only.
 */
public final class JourneyMapOverlay {

	/** Regions smaller than this on screen (in pixels) aren't drawn: the map is zoomed out too far to see them. */
	private static final double MIN_REGION_PIXELS = 2;
	/** How often JourneyMap is asked to save its changes while the full map shows its tiles. */
	private static final long FLUSH_INTERVAL_MILLIS = 10_000;
	/** How long after asking it to save the folder is listed again (it saves on its own thread). */
	private static final long RESCAN_AFTER_FLUSH_MILLIS = 1_500;
	private static final int MAX_CACHED_CORNERS = 20_000;

	private static JourneyMapTiles tiles;
	private static long flushedAt = 0;
	private static int drawn = 0;
	/** Map positions of each region's corners (origin, +X, +Z), for {@link #cornersProjection}. */
	private static final Map<Long, GeoPos[]> CORNERS = new HashMap<>();
	private static BteProjection cornersProjection;

	private JourneyMapOverlay() {}

	/**
	 * @param toGui   GUI position = toGui × (view pixel position, 1), as for the grid
	 * @param clip    visible area in view pixels: {left, top, right, bottom}
	 * @param fullMap whether this is the map screen (JourneyMap is then asked to save its changes now and then)
	 */
	public static void draw(GuiGraphicsExtractor graphics, MapView view, Matrix3x2f toGui, double[] clip,
			PantographConfig.JourneyMap settings, boolean fullMap) {
		drawn = 0;
		if (!JourneyMap.installed()) {
			return;
		}
		Minecraft client = Minecraft.getInstance();
		Path folder = ProjectionContext.available() ? JourneyMap.folder(client, settings.type) : null;
		JourneyMapTiles regions = tiles();
		regions.beginFrame(folder);
		if (folder == null) {
			return;
		}
		long now = System.currentTimeMillis();
		if (fullMap && now - flushedAt > FLUSH_INTERVAL_MILLIS) {
			flushedAt = now;
			JourneyMap.flush();
			regions.rescanSoon(RESCAN_AFTER_FLUSH_MILLIS);
		}
		if (regions.regions().isEmpty()) {
			return;
		}

		BteProjection projection = ProjectionContext.projection();
		GridGeometry geometry = GridGeometry.at(view, projection).orElse(null);
		if (geometry == null) {
			return;
		}
		double regionPixels = geometry.pixelsPerBlock() * RegionFiles.REGION_SIZE;
		if (regionPixels < MIN_REGION_PIXELS) {
			return;
		}
		if (projection != cornersProjection || CORNERS.size() > MAX_CACHED_CORNERS) {
			CORNERS.clear();
			cornersProjection = projection;
		}

		// Regions around the visible area (by the transform at the center, with a margin for where it is off).
		double[] range = geometry.visibleBlocks(clip);
		double minX = range[0], maxX = range[1], minZ = range[2], maxZ = range[3];
		double marginX = (maxX - minX) * 0.25;
		double marginZ = (maxZ - minZ) * 0.25;
		int fromX = (int) Math.floorDiv((long) Math.floor(geometry.originX() + minX - marginX), RegionFiles.REGION_SIZE);
		int toX = (int) Math.floorDiv((long) Math.floor(geometry.originX() + maxX + marginX), RegionFiles.REGION_SIZE);
		int fromZ = (int) Math.floorDiv((long) Math.floor(geometry.originZ() + minZ - marginZ), RegionFiles.REGION_SIZE);
		int toZ = (int) Math.floorDiv((long) Math.floor(geometry.originZ() + maxZ + marginZ), RegionFiles.REGION_SIZE);

		int size = RegionFiles.textureSize(regionPixels);
		int color = (Math.round(settings.opacity * 2.55f) << 24) | 0xFFFFFF;
		Matrix3x2fStack pose = graphics.pose();
		long span = ((long) toX - fromX + 1) * ((long) toZ - fromZ + 1);
		if (span <= regions.regions().size()) {
			for (int rx = fromX; rx <= toX; rx++) {
				for (int rz = fromZ; rz <= toZ; rz++) {
					long key = RegionFiles.key(rx, rz);
					if (regions.regions().containsKey(key)) {
						drawRegion(graphics, pose, view, toGui, clip, projection, regions, key, size, regionPixels, color);
					}
				}
			}
		} else {
			for (long key : regions.regions().keySet()) {
				int rx = RegionFiles.regionX(key);
				int rz = RegionFiles.regionZ(key);
				if (rx >= fromX && rx <= toX && rz >= fromZ && rz <= toZ) {
					drawRegion(graphics, pose, view, toGui, clip, projection, regions, key, size, regionPixels, color);
				}
			}
		}
	}

	private static void drawRegion(GuiGraphicsExtractor graphics, Matrix3x2fStack pose, MapView view, Matrix3x2f toGui,
			double[] clip, BteProjection projection, JourneyMapTiles regions, long key, int size, double regionPixels, int color) {
		GeoPos[] corners = CORNERS.computeIfAbsent(key, k -> corners(projection, k));
		if (corners == null) {
			return;
		}
		double[] origin = view.toScreen(corners[0]);
		double[] alongX = view.toScreen(corners[1]);
		double[] alongZ = view.toScreen(corners[2]);
		double oppositeX = alongX[0] + alongZ[0] - origin[0];
		double oppositeY = alongX[1] + alongZ[1] - origin[1];
		if (Math.max(Math.max(origin[0], oppositeX), Math.max(alongX[0], alongZ[0])) < clip[0]
				|| Math.min(Math.min(origin[0], oppositeX), Math.min(alongX[0], alongZ[0])) > clip[2]
				|| Math.max(Math.max(origin[1], oppositeY), Math.max(alongX[1], alongZ[1])) < clip[1]
				|| Math.min(Math.min(origin[1], oppositeY), Math.min(alongX[1], alongZ[1])) > clip[3]) {
			return;
		}
		JourneyMapTiles.Texture texture = regions.get(key, size);
		if (texture == null) {
			return;
		}
		int textureSize = texture.size();
		// Blocks bigger than a screen pixel: sharp; scaled down: smooth.
		texture.texture().setFilter(regionPixels / textureSize >= 1 ? FilterMode.NEAREST : FilterMode.LINEAR);
		pose.pushMatrix();
		pose.mul(toGui);
		pose.mul(new Matrix3x2f(
				(float) ((alongX[0] - origin[0]) / textureSize), (float) ((alongX[1] - origin[1]) / textureSize),
				(float) ((alongZ[0] - origin[0]) / textureSize), (float) ((alongZ[1] - origin[1]) / textureSize),
				(float) origin[0], (float) origin[1]));
		graphics.blit(RenderPipelines.GUI_TEXTURED, texture.id(), 0, 0, 0f, 0f, textureSize, textureSize,
				textureSize, textureSize, textureSize, textureSize, color);
		pose.popMatrix();
		drawn++;
	}

	/** Map positions of a region's corner and of the corners one region along X and along Z; null if off the projection. */
	private static GeoPos[] corners(BteProjection projection, long key) {
		double x = (double) RegionFiles.regionX(key) * RegionFiles.REGION_SIZE;
		double z = (double) RegionFiles.regionZ(key) * RegionFiles.REGION_SIZE;
		try {
			return new GeoPos[] {projection.toGeo(x, z), projection.toGeo(x + RegionFiles.REGION_SIZE, z),
					projection.toGeo(x, z + RegionFiles.REGION_SIZE)};
		} catch (OutOfProjectionBoundsException e) {
			return null;
		}
	}

	/** Regions drawn in the last frame (stand-ins included). */
	public static int drawnRegions() {
		return drawn;
	}

	/** Why nothing is shown, or how much JourneyMap has mapped; for the sidebar. Null while the overlay is off. */
	public static Component status() {
		if (!com.alpsbte.pantograph.Pantograph.config().journeyMap.show) {
			return null;
		}
		Minecraft client = Minecraft.getInstance();
		return switch (JourneyMap.status(client)) {
			case NOT_INSTALLED -> Component.translatable("pantograph.journeymap.status.not_installed");
			case UNSUPPORTED -> Component.translatable("pantograph.journeymap.status.unsupported");
			case NO_WORLD -> Component.translatable("pantograph.journeymap.status.no_world");
			case READY -> {
				if (!ProjectionContext.available()) {
					yield Component.translatable("pantograph.journeymap.status.no_projection");
				}
				if (tiles == null || !tiles.scanned()) {
					yield Component.translatable("pantograph.journeymap.status.loading");
				}
				int count = tiles.regions().size();
				yield count == 0 ? Component.translatable("pantograph.journeymap.status.empty")
						: Component.translatable("pantograph.journeymap.status.regions", count);
			}
		};
	}

	/** Forgets the world's tiles, e.g. after a disconnect. */
	public static void reset() {
		if (tiles != null) {
			tiles.clear();
		}
		CORNERS.clear();
		JourneyMap.reset();
		flushedAt = 0;
	}

	public static void close() {
		if (tiles != null) {
			tiles.close();
			tiles = null;
		}
		CORNERS.clear();
	}

	private static JourneyMapTiles tiles() {
		if (tiles == null) {
			tiles = new JourneyMapTiles();
		}
		return tiles;
	}
}
