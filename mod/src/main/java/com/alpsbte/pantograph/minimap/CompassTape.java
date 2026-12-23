package com.alpsbte.pantograph.minimap;

import java.util.stream.Stream;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ARGB;
import org.joml.Matrix3x2fStack;

/**
 * A heading tape below the minimap: the compass points and a tick every 15° scroll past as the player
 * turns, under a marker in the middle; the exact heading is in a small box below the marker. The
 * direction is the real-world one, which differs from Minecraft's north in the BTE projection.
 *
 * <p>Ticks, labels and the readout are placed on whole screen pixels, so they move smoothly without
 * blurring. The readout uses {@link Minimap#smallTextPixels small text}, so it stays below the compass
 * points in importance.
 */
final class CompassTape {

	/** The compass points every 45°, clockwise from north. */
	private static final Component[] LABELS = Stream.of("n", "ne", "e", "se", "s", "sw", "w", "nw")
			.map(point -> Component.translatable("pantograph.compass." + point)).toArray(Component[]::new);

	private static final int TICK_STEP = 15;
	/** About half the horizon across the tape, but labels 45° apart never closer than ~22 GUI units. */
	private static final double VISIBLE_DEGREES = 180;
	private static final double MIN_UNITS_PER_DEGREE = 0.5;
	/** Distance in GUI units over which labels and ticks fade in at the tape's ends. */
	private static final float FADE = 8;
	/** Minecraft draws text with an alpha byte near 0 fully opaque, so fainter labels are skipped. */
	private static final float MIN_TEXT_ALPHA = 0.03f;

	/** Rows, in GUI units from the tape's top: marker, labels (one font line, 9), then ticks and readout. */
	private static final int LABEL_TOP = 4;
	private static final int TICK_TOP = LABEL_TOP + 9;
	/** Height of a digit in font pixels. */
	private static final int DIGIT_HEIGHT = 7;

	private static final int TICK_MAJOR = 0xFFD0D0D0;
	private static final int TICK_MINOR = 0xFF808080;
	private static final int MARKER = 0xFFFFD040;
	private static final int BOX_FILL = 0xFF1A1A1A;

	private CompassTape() {}

	/** @return the tape's height in GUI units */
	static int height(int guiScale) {
		return TICK_TOP + Math.ceilDiv(readoutHeight(guiScale), guiScale) + 1;
	}

	/**
	 * @param heading true heading in degrees clockwise from north, or NaN to show "-"
	 */
	static void draw(GuiGraphicsExtractor graphics, Font font, int left, int top, int width, double heading, int guiScale) {
		int centerX = left + width / 2;
		if (Double.isNaN(heading)) {
			graphics.centeredText(font, "-", centerX, top + LABEL_TOP, Minimap.TEXT);
			return;
		}
		graphics.enableScissor(left, top, left + width, top + height(guiScale));
		drawScale(graphics, font, centerX, top, width, heading, guiScale);
		// The marker: a small triangle pointing down at the label you face.
		graphics.fill(centerX - 2, top + 1, centerX + 3, top + 2, MARKER);
		graphics.fill(centerX - 1, top + 2, centerX + 2, top + 3, MARKER);
		graphics.fill(centerX, top + 3, centerX + 1, top + 4, MARKER);
		drawReadout(graphics, font, Math.floorMod(Math.round(heading), 360) + "°", centerX, top + TICK_TOP, guiScale);
		graphics.disableScissor();
	}

	/** The scrolling ticks and compass points. */
	private static void drawScale(GuiGraphicsExtractor graphics, Font font, int centerX, int top, int width, double heading, int guiScale) {
		double unitsPerDegree = Math.max(MIN_UNITS_PER_DEGREE, width / VISIBLE_DEGREES);
		double halfSpan = width / 2.0 / unitsPerDegree;
		int tickPixels = edge(guiScale);
		Matrix3x2fStack pose = graphics.pose();
		long first = (long) Math.ceil((heading - halfSpan) / TICK_STEP);
		long last = (long) Math.floor((heading + halfSpan) / TICK_STEP);
		for (long k = first; k <= last; k++) {
			int bearing = (int) Math.floorMod(k * TICK_STEP, 360L);
			float dx = (float) ((k * TICK_STEP - heading) * unitsPerDegree);
			// On whole screen pixels.
			float x = Math.round((centerX + dx) * guiScale) / (float) guiScale;
			float room = width / 2f - Math.abs(dx);
			boolean labelled = bearing % 45 == 0;

			int tickLength = labelled ? 3 : 2;
			pose.pushMatrix();
			pose.translate(x, top + TICK_TOP);
			pose.scale(1f / guiScale);
			graphics.fill(-tickPixels / 2, 0, tickPixels - tickPixels / 2, tickLength * guiScale,
					ARGB.color(fade(room), labelled ? TICK_MAJOR : TICK_MINOR));
			pose.popMatrix();

			if (labelled) {
				Component label = LABELS[bearing / 45];
				float alpha = fade(room - font.width(label) / 2f + 2);
				if (alpha > MIN_TEXT_ALPHA) {
					int color = bearing == 0 ? Minimap.NORTH : bearing % 90 == 0 ? Minimap.TEXT : Minimap.TEXT_DIM;
					pose.pushMatrix();
					pose.translate(x, 0);
					graphics.centeredText(font, label, 0, top + LABEL_TOP, ARGB.color(alpha, color));
					pose.popMatrix();
				}
			}
		}
	}

	/** The heading in degrees, small, in a box centered below the marker, drawn in screen pixels. */
	private static void drawReadout(GuiGraphicsExtractor graphics, Font font, String text, int centerX, int boxTop, int guiScale) {
		int textPixels = Minimap.smallTextPixels(guiScale);
		int edge = edge(guiScale);
		int textWidth = (font.width(text) - 1) * textPixels;
		// Room for the widest reading, plus edge, gap and one more edge of padding on each side.
		int boxWidth = (font.width("000°") - 1) * textPixels + 6 * edge;
		int boxHeight = readoutHeight(guiScale);
		int left = centerX * guiScale - boxWidth / 2;
		int top = boxTop * guiScale;

		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.scale(1f / guiScale);
		graphics.fill(left, top, left + boxWidth, top + boxHeight, MARKER);
		graphics.fill(left + edge, top + edge, left + boxWidth - edge, top + boxHeight - edge, BOX_FILL);
		pose.translate(left + (boxWidth - textWidth) / 2, top + 2 * edge);
		pose.scale(textPixels);
		graphics.text(font, text, 0, 0, Minimap.TEXT, false);
		pose.popMatrix();
	}

	/** Height of the readout box in screen pixels: the digits, a gap and an edge above and below. */
	private static int readoutHeight(int guiScale) {
		return DIGIT_HEIGHT * Minimap.smallTextPixels(guiScale) + 4 * edge(guiScale);
	}

	/** Width of the ticks, the box's edge and the gap inside it, in screen pixels. */
	private static int edge(int guiScale) {
		return Math.max(1, guiScale / 2);
	}

	/** 0 at or below 0 GUI units of room, 1 from {@link #FADE} on. */
	private static float fade(float room) {
		return Math.clamp(room / FADE, 0f, 1f);
	}
}
