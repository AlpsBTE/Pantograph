package com.alpsbte.pantograph.grid;

import com.alpsbte.pantograph.config.PantographConfig;
import com.alpsbte.pantograph.location.ProjectionContext;
import com.alpsbte.pantograph.map.MapView;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fStack;

/**
 * Draws the block or chunk grid over the map. The lines are drawn in block coordinates through the
 * {@link GridGeometry} transform, so they follow the turned and stretched Minecraft axes. A grid that
 * would be denser than a few pixels per cell is left out.
 */
public final class GridOverlay {

	/** Fewest screen pixels between two lines; denser grids aren't drawn. */
	private static final double MIN_SPACING_PIXELS = 5;
	/** Lines must also be this many times their own width apart, so thick lines don't fill the map. */
	private static final double MIN_SPACING_PER_LINE_WIDTH = 3;
	/** Fill coordinates are whole numbers: draw in 1/64 blocks, so thin lines are possible. */
	private static final int UNITS_PER_BLOCK = 64;
	/** Block lines are this much fainter than chunk lines. */
	private static final float BLOCK_LINE_ALPHA = 0.45f;

	private GridOverlay() {}

	/**
	 * @param toGui    GUI position = toGui × (view pixel position, 1): how the view is placed on screen
	 *                 (scale to GUI units, offset, and for a turned minimap, rotation)
	 * @param guiScale screen pixels per GUI unit
	 * @param clip     visible area in view pixels: {left, top, right, bottom}
	 */
	public static void draw(GuiGraphicsExtractor graphics, MapView view, Matrix3x2f toGui, int guiScale, double[] clip,
			PantographConfig.Grid settings) {
		if (!ProjectionContext.available()) {
			return;
		}
		GridGeometry grid = GridGeometry.at(view, ProjectionContext.projection()).orElse(null);
		if (grid == null) {
			return;
		}
		// Screen pixels per block: view pixels are screen pixels.
		double perBlock = grid.pixelsPerBlock();
		int drawnWidth = settings.color == PantographConfig.Grid.Color.CONTRAST ? settings.lineWidth + 2 : settings.lineWidth;
		double minSpacing = Math.max(MIN_SPACING_PIXELS, MIN_SPACING_PER_LINE_WIDTH * drawnWidth);
		boolean chunkLines = perBlock * GridGeometry.CHUNK >= minSpacing;
		boolean blockLines = settings.type == PantographConfig.Grid.Type.BLOCKS && perBlock >= minSpacing;
		if (!chunkLines && !blockLines) {
			return;
		}

		// Block range covering the visible area (the inverse transform of its corners).
		double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, minZ = Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
		for (double[] corner : new double[][] {{clip[0], clip[1]}, {clip[2], clip[1]}, {clip[0], clip[3]}, {clip[2], clip[3]}}) {
			double[] blocks = grid.toBlocks(corner[0], corner[1]);
			minX = Math.min(minX, blocks[0]);
			maxX = Math.max(maxX, blocks[0]);
			minZ = Math.min(minZ, blocks[1]);
			maxZ = Math.max(maxZ, blocks[1]);
		}
		int fromX = (int) Math.floor(minX) - 1;
		int toX = (int) Math.ceil(maxX) + 1;
		int fromZ = (int) Math.floor(minZ) - 1;
		int toZ = (int) Math.ceil(maxZ) + 1;

		// Line half widths in 1/64 blocks for the wanted width in screen pixels.
		double unitsPerPixel = UNITS_PER_BLOCK / perBlock;
		int alpha = Math.round(settings.opacity * 2.55f);

		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.mul(toGui);
		pose.mul(new Matrix3x2f((float) grid.exX(), (float) grid.exY(), (float) grid.ezX(), (float) grid.ezY(),
				(float) grid.x0(), (float) grid.y0()));
		pose.scale(1f / UNITS_PER_BLOCK);

		if (settings.color == PantographConfig.Grid.Color.CONTRAST) {
			// Dark edges first, the light line on top.
			int dark = alpha << 24;
			int light = (alpha << 24) | 0xFFFFFF;
			lines(graphics, fromX, toX, fromZ, toZ, blockLines, chunkLines, halfWidth(settings.lineWidth + 2, unitsPerPixel),
					fade(dark, BLOCK_LINE_ALPHA), dark);
			lines(graphics, fromX, toX, fromZ, toZ, blockLines, chunkLines, halfWidth(settings.lineWidth, unitsPerPixel),
					fade(light, BLOCK_LINE_ALPHA), light);
		} else {
			int color = (alpha << 24) | settings.color.rgb();
			lines(graphics, fromX, toX, fromZ, toZ, blockLines, chunkLines, halfWidth(settings.lineWidth, unitsPerPixel),
					fade(color, BLOCK_LINE_ALPHA), color);
		}
		pose.popMatrix();
	}

	/** Lines of constant X and of constant Z over the given block range, in 1/64 blocks from the origin. */
	private static void lines(GuiGraphicsExtractor graphics, int fromX, int toX, int fromZ, int toZ, boolean blockLines,
			boolean chunkLines, int halfWidth, int blockColor, int chunkColor) {
		int zStart = fromZ * UNITS_PER_BLOCK;
		int zEnd = toZ * UNITS_PER_BLOCK;
		int xStart = fromX * UNITS_PER_BLOCK;
		int xEnd = toX * UNITS_PER_BLOCK;
		// The origin is a chunk corner, so chunk lines are at multiples of 16 from it.
		for (int x = fromX; x <= toX; x++) {
			boolean chunk = Math.floorMod(x, GridGeometry.CHUNK) == 0;
			if (chunk ? chunkLines || blockLines : blockLines) {
				int u = x * UNITS_PER_BLOCK;
				graphics.fill(u - halfWidth, zStart, u + halfWidth, zEnd, chunk ? chunkColor : blockColor);
			}
		}
		for (int z = fromZ; z <= toZ; z++) {
			boolean chunk = Math.floorMod(z, GridGeometry.CHUNK) == 0;
			if (chunk ? chunkLines || blockLines : blockLines) {
				int v = z * UNITS_PER_BLOCK;
				graphics.fill(xStart, v - halfWidth, xEnd, v + halfWidth, chunk ? chunkColor : blockColor);
			}
		}
	}

	private static int halfWidth(int pixels, double unitsPerPixel) {
		return Math.max(1, (int) Math.round(pixels * unitsPerPixel / 2));
	}

	private static int fade(int argb, float factor) {
		int alpha = Math.round((argb >>> 24) * factor);
		return (alpha << 24) | (argb & 0xFFFFFF);
	}
}
