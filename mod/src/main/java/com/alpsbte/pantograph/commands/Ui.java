package com.alpsbte.pantograph.commands;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/** Colours, small pixel glyphs and buttons of the WorldEdit panel, in the sidebar's style. GUI units. */
public final class Ui {

	static final int BACKGROUND = 0xE6101418;
	static final int BORDER = 0xFF5A5F66;
	static final int HEADER = 0xFF1C2127;
	static final int HOVER = 0xFF293039;
	static final int SEPARATOR = 0xFF33373C;
	static final int CONTROL = 0xFF2A3038;
	static final int CONTROL_HOVER = 0xFF3A4350;
	/** The blue of selected and main controls, used across Pantograph's screens. */
	public static final int ACCENT = 0xFF4A90E2;
	public static final int ACCENT_HOVER = 0xFF5CA0F0;
	static final int SELECTED = 0xFF2F5F9E;
	static final int TEXT = 0xFFFFFFFF;
	static final int TEXT_SOFT = 0xFFE0E0E0;
	static final int TEXT_DIM = 0xFFA0A0A0;
	static final int TEXT_DISABLED = 0xFF606060;
	static final int STAR = 0xFFFFC83D;
	static final int STAR_OFF = 0xFF4A5058;
	static final int STAR_OFF_HOVER = 0xFF8A9098;
	static final int DANGER = 0xFFE05050;
	static final int WARNING = 0xFFFFD050;

	/** 7×7 glyphs, '#' = pixel. */
	static final String[] STAR_GLYPH = {
			"...#...",
			"..###..",
			"#######",
			".#####.",
			"..###..",
			".##.##.",
			"##...##"};
	static final String[] RUN_GLYPH = {
			".#.....",
			".##....",
			".###...",
			".####..",
			".###...",
			".##....",
			".#....."};
	static final String[] EDIT_GLYPH = {
			".....##",
			"....###",
			"...###.",
			"..###..",
			".###...",
			"###....",
			"##....."};
	static final String[] DELETE_GLYPH = {
			"#.....#",
			".#...#.",
			"..#.#..",
			"...#...",
			"..#.#..",
			".#...#.",
			"#.....#"};
	static final String[] PLUS_GLYPH = {
			"...#...",
			"...#...",
			"...#...",
			"#######",
			"...#...",
			"...#...",
			"...#..."};
	static final String[] BACK_GLYPH = {
			"...#...",
			"..#....",
			".#.....",
			"#######",
			".#.....",
			"..#....",
			"...#..."};
	private Ui() {}

	/** Draws a glyph with its top left at x, y; runs of pixels as one fill each. */
	static void glyph(GuiGraphicsExtractor graphics, String[] glyph, int x, int y, int color) {
		for (int row = 0; row < glyph.length; row++) {
			String line = glyph[row];
			int col = 0;
			while (col < line.length()) {
				if (line.charAt(col) != '#') {
					col++;
					continue;
				}
				int start = col;
				while (col < line.length() && line.charAt(col) == '#') {
					col++;
				}
				graphics.fill(x + start, y + row, x + col, y + row + 1, color);
			}
		}
	}

	/** A glyph centred in a box. */
	static void glyphCentered(GuiGraphicsExtractor graphics, String[] glyph, int left, int top, int width, int height, int color) {
		glyph(graphics, glyph, left + (width - glyph[0].length()) / 2, top + (height - glyph.length) / 2, color);
	}

	static boolean inside(double mouseX, double mouseY, int left, int top, int width, int height) {
		return mouseX >= left && mouseX < left + width && mouseY >= top && mouseY < top + height;
	}

	/** A box with a border, as the sidebar's controls. */
	static void box(GuiGraphicsExtractor graphics, int left, int top, int width, int height, int fill) {
		graphics.fill(left, top, left + width, top + height, BORDER);
		graphics.fill(left + 1, top + 1, left + width - 1, top + height - 1, fill);
	}

	/**
	 * A text button.
	 *
	 * @param primary filled with the accent colour (the main action)
	 */
	static void button(GuiGraphicsExtractor graphics, Font font, Component label, int left, int top, int width, int height,
			boolean hovered, boolean enabled, boolean primary) {
		int fill = !enabled ? CONTROL : primary ? (hovered ? ACCENT_HOVER : ACCENT) : (hovered ? CONTROL_HOVER : CONTROL);
		box(graphics, left, top, width, height, fill);
		int color = enabled ? TEXT : TEXT_DISABLED;
		graphics.centeredText(font, label, left + width / 2, top + (height - font.lineHeight) / 2 + 1, color);
	}

	/** Width of a text button for a label. */
	static int buttonWidth(Font font, Component label) {
		return font.width(label) + 12;
	}

	/** A tooltip for the next frame, its lines split at line breaks and wrapped. */
	static void tooltip(GuiGraphicsExtractor graphics, Font font, Component text, int mouseX, int mouseY) {
		graphics.setTooltipForNextFrame(font, font.split(text, 240), mouseX, mouseY);
	}

	/** Text cut to a width, with an ellipsis if it doesn't fit. */
	static String fit(Font font, String text, int width) {
		if (font.width(text) <= width) {
			return text;
		}
		return font.plainSubstrByWidth(text, Math.max(0, width - font.width("…"))) + "…";
	}
}
