package com.alpsbte.pantograph.selection;

import com.alpsbte.pantograph.config.PantographConfig;
import com.alpsbte.pantograph.map.MapView;
import com.alpsbte.pantograph.protocol.Message;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fStack;
import org.joml.Vector2f;

/**
 * Draws the WorldEdit selection on a map: the selected area tinted, its outline with a dark edge (visible on maps
 * and imagery), and markers for pos1 and every pos2. Shared by the map screen and the minimap.
 *
 * <p>The area is filled row by row in screen pixels and the outline drawn in screen pixels too, so both stay
 * crisp at any GUI scale and in any rotation of the minimap.
 */
public final class SelectionOverlay {

	private static final int FILL_ALPHA = 0x38;
	private static final int EDGE = 0x101010;
	private static final int EDGE_ALPHA = 0xB0;
	private static final int SECONDARY_FILL = 0xFFFFFF;
	private static final float OTHER_WORLD_FADE = 0.55f;
	private static final float HOVER_RADIUS = 4;

	private SelectionOverlay() {}

	/**
	 * @param toGui    view pixels to GUI units
	 * @param clip     visible area in GUI units: left, top, right, bottom
	 * @param markers  whether to draw pos markers (pos1 in the selection's colour, pos2s white)
	 * @param mouseX   mouse in GUI units, for hovering markers (NaN for none)
	 * @return the marker under the mouse, or null
	 */
	public static WorldEditSelection.Marker draw(GuiGraphicsExtractor graphics, MapView view, Matrix3x2f toGui,
			int guiScale, float[] clip, PantographConfig.Selection settings, boolean markers, int lineWidth,
			double mouseX, double mouseY) {
		WorldEditSelection.Placed placed = WorldEditSelection.placed();
		if (placed == null) {
			return null;
		}
		float fade = placed.inOtherWorld() ? OTHER_WORLD_FADE : 1f;
		int rgb = settings.color.rgb();

		// Outline in screen pixels.
		List<float[]> outline = new ArrayList<>(placed.outline().size());
		for (var pos : placed.outline()) {
			outline.add(toPixels(view, toGui, guiScale, pos));
		}
		float[] pixelClip = {clip[0] * guiScale, clip[1] * guiScale, clip[2] * guiScale, clip[3] * guiScale};

		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.scale(1f / guiScale);
		if (placed.closed() && settings.fill) {
			fill(graphics, outline, pixelClip, argb(FILL_ALPHA * fade, rgb));
		}
		if (outline.size() >= 2) {
			int edges = placed.closed() ? outline.size() : outline.size() - 1;
			int edgeColor = argb(EDGE_ALPHA * fade, EDGE);
			int lineColor = argb(0xFF * fade, rgb);
			strokes(graphics, outline, edges, lineWidth + 2, edgeColor, pixelClip);
			strokes(graphics, outline, edges, lineWidth, lineColor, pixelClip);
		}
		pose.popMatrix();

		if (!markers) {
			return null;
		}
		WorldEditSelection.Marker hovered = null;
		// pos2s first, pos1 on top.
		for (int pass = 0; pass < 2; pass++) {
			for (WorldEditSelection.Marker marker : placed.markers()) {
				if (marker.point().primary() != (pass == 1)) {
					continue;
				}
				float[] pixels = toPixels(view, toGui, guiScale, marker.pos());
				float x = pixels[0] / guiScale;
				float y = pixels[1] / guiScale;
				if (x < clip[0] - 8 || y < clip[1] - 8 || x > clip[2] + 8 || y > clip[3] + 8) {
					continue;
				}
				drawMarker(graphics, pixels[0], pixels[1], guiScale, marker.point().primary(), rgb, fade);
				if (Math.abs(mouseX - x) <= HOVER_RADIUS && Math.abs(mouseY - y) <= HOVER_RADIUS) {
					hovered = marker;
				}
			}
		}
		return hovered;
	}

	/** Tooltip of a marker: which position, its block, and its world if it isn't the player's. */
	public static List<Component> tooltip(WorldEditSelection.Marker marker) {
		Message.SelectionPoint point = marker.point();
		WorldEditSelection.Placed placed = WorldEditSelection.placed();
		List<Component> lines = new ArrayList<>();
		lines.add(Component.translatable(point.primary() ? "pantograph.selection.marker.pos1" : "pantograph.selection.marker.pos2"));
		// A polygon's corners have no height of their own.
		boolean flat = placed != null && placed.selection().shape() == Message.Shape.POLYGON;
		String block = flat
				? String.format(Locale.ROOT, "%d, %d", point.x(), point.z())
				: String.format(Locale.ROOT, "%d, %d, %d", point.x(), point.y(), point.z());
		lines.add(Component.literal(block).withStyle(ChatFormatting.GRAY));
		if (placed != null) {
			if (flat || placed.selection().shape() == Message.Shape.CYLINDER) {
				lines.add(Component.translatable("pantograph.selection.marker.height", placed.selection().minY(), placed.selection().maxY())
						.withStyle(ChatFormatting.GRAY));
			}
			if (placed.inOtherWorld()) {
				lines.add(Component.translatable("pantograph.players.world", placed.selection().world()).withStyle(ChatFormatting.GRAY));
			}
		}
		return lines;
	}

	/**
	 * A square marker, placed in screen pixels like the outline: rounded to whole GUI units it would jump against
	 * the outline while the map moves.
	 */
	private static void drawMarker(GuiGraphicsExtractor graphics, float pixelX, float pixelY, int guiScale, boolean primary,
			int rgb, float fade) {
		int half = (primary ? 3 : 2) * guiScale;
		int border = guiScale;
		int cx = Math.round(pixelX);
		int cy = Math.round(pixelY);
		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.scale(1f / guiScale);
		graphics.fill(cx - half - border, cy - half - border, cx + half + border, cy + half + border, argb(0xFF * fade, EDGE));
		graphics.fill(cx - half, cy - half, cx + half, cy + half, argb(0xFF * fade, primary ? rgb : SECONDARY_FILL));
		pose.popMatrix();
	}

	private static float[] toPixels(MapView view, Matrix3x2f toGui, int guiScale, com.alpsbte.pantograph.projection.GeoPos pos) {
		double[] xy = view.toScreen(pos);
		Vector2f gui = toGui.transformPosition((float) xy[0], (float) xy[1], new Vector2f());
		return new float[] {gui.x * guiScale, gui.y * guiScale};
	}

	/** Even-odd scanline fill, one pixel row at a time, inside the clip. */
	static void fill(GuiGraphicsExtractor graphics, List<float[]> polygon, float[] clip, int color) {
		float top = Float.MAX_VALUE;
		float bottom = -Float.MAX_VALUE;
		for (float[] p : polygon) {
			top = Math.min(top, p[1]);
			bottom = Math.max(bottom, p[1]);
		}
		int firstRow = (int) Math.floor(Math.max(top, clip[1]));
		int lastRow = (int) Math.ceil(Math.min(bottom, clip[3]));
		float[] crossings = new float[polygon.size()];
		for (int row = firstRow; row < lastRow; row++) {
			float y = row + 0.5f;
			int count = 0;
			for (int i = 0, j = polygon.size() - 1; i < polygon.size(); j = i++) {
				float[] a = polygon.get(i);
				float[] b = polygon.get(j);
				if ((a[1] <= y) != (b[1] <= y)) {
					crossings[count++] = a[0] + (y - a[1]) * (b[0] - a[0]) / (b[1] - a[1]);
				}
			}
			java.util.Arrays.sort(crossings, 0, count);
			for (int k = 0; k + 1 < count; k += 2) {
				int left = Math.round(Math.max(crossings[k], clip[0]));
				int right = Math.round(Math.min(crossings[k + 1], clip[2]));
				if (right > left) {
					graphics.fill(left, row, right, row + 1, color);
				}
			}
		}
	}

	/** Straight lines of the given width between consecutive points (pixel units), with square joints. */
	private static void strokes(GuiGraphicsExtractor graphics, List<float[]> points, int edges, int width, int color, float[] clip) {
		Matrix3x2fStack pose = graphics.pose();
		float margin = width + 1;
		for (int i = 0; i < edges; i++) {
			float[] a = points.get(i);
			float[] b = points.get((i + 1) % points.size());
			float[] clipped = clipSegment(a[0], a[1], b[0], b[1], clip[0] - margin, clip[1] - margin, clip[2] + margin, clip[3] + margin);
			if (clipped == null) {
				continue;
			}
			float dx = clipped[2] - clipped[0];
			float dy = clipped[3] - clipped[1];
			int length = Math.round((float) Math.hypot(dx, dy));
			pose.pushMatrix();
			pose.translate(clipped[0], clipped[1]);
			pose.rotate((float) Math.atan2(dy, dx));
			graphics.fill(0, -width / 2, Math.max(length, 1), width - width / 2, color);
			pose.popMatrix();
		}
		// Joints: fill the notches where two lines meet at an angle.
		for (int i = 0; i < points.size(); i++) {
			float[] p = points.get(i);
			if (p[0] < clip[0] - margin || p[1] < clip[1] - margin || p[0] > clip[2] + margin || p[1] > clip[3] + margin) {
				continue;
			}
			int x = Math.round(p[0]);
			int y = Math.round(p[1]);
			graphics.fill(x - width / 2, y - width / 2, x + width - width / 2, y + width - width / 2, color);
		}
	}

	/** Liang–Barsky: the part of a segment inside a rectangle, or null. */
	static float[] clipSegment(float x0, float y0, float x1, float y1, float left, float top, float right, float bottom) {
		float t0 = 0;
		float t1 = 1;
		float dx = x1 - x0;
		float dy = y1 - y0;
		float[] p = {-dx, dx, -dy, dy};
		float[] q = {x0 - left, right - x0, y0 - top, bottom - y0};
		for (int i = 0; i < 4; i++) {
			if (p[i] == 0) {
				if (q[i] < 0) {
					return null;
				}
			} else {
				float t = q[i] / p[i];
				if (p[i] < 0) {
					t0 = Math.max(t0, t);
				} else {
					t1 = Math.min(t1, t);
				}
			}
		}
		return t0 > t1 ? null : new float[] {x0 + t0 * dx, y0 + t0 * dy, x0 + t1 * dx, y0 + t1 * dy};
	}

	private static int argb(float alpha, int rgb) {
		return (Math.clamp(Math.round(alpha), 0, 255) << 24) | (rgb & 0xFFFFFF);
	}
}
