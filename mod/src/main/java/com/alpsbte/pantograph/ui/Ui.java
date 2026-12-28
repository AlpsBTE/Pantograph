package com.alpsbte.pantograph.ui;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/** Colours, small pixel glyphs and buttons of the panels on the map, in the sidebar's style. GUI units. */
public final class Ui {

	public static final int BACKGROUND = 0xE6101418;
	public static final int BORDER = 0xFF5A5F66;
	public static final int HEADER = 0xFF1C2127;
	public static final int HOVER = 0xFF293039;
	public static final int SEPARATOR = 0xFF33373C;
	public static final int CONTROL = 0xFF2A3038;
	public static final int CONTROL_HOVER = 0xFF3A4350;
	/** The blue of selected and main controls, used across Pantograph's screens. */
	public static final int ACCENT = 0xFF4A90E2;
	public static final int ACCENT_HOVER = 0xFF5CA0F0;
	public static final int SELECTED = 0xFF2F5F9E;
	public static final int TEXT = 0xFFFFFFFF;
	public static final int TEXT_SOFT = 0xFFE0E0E0;
	public static final int TEXT_DIM = 0xFFA0A0A0;
	public static final int TEXT_DISABLED = 0xFF606060;
	public static final int STAR = 0xFFFFC83D;
	public static final int STAR_OFF = 0xFF4A5058;
	public static final int STAR_OFF_HOVER = 0xFF8A9098;
	public static final int DANGER = 0xFFE05050;
	public static final int WARNING = 0xFFFFD050;

	/** 7×7 glyphs, '#' = pixel. */
	public static final String[] STAR_GLYPH = {
			"...#...",
			"..###..",
			"#######",
			".#####.",
			"..###..",
			".##.##.",
			"##...##"};
	public static final String[] RUN_GLYPH = {
			".#.....",
			".##....",
			".###...",
			".####..",
			".###...",
			".##....",
			".#....."};
	public static final String[] EDIT_GLYPH = {
			".....##",
			"....###",
			"...###.",
			"..###..",
			".###...",
			"###....",
			"##....."};
	public static final String[] DELETE_GLYPH = {
			"#.....#",
			".#...#.",
			"..#.#..",
			"...#...",
			"..#.#..",
			".#...#.",
			"#.....#"};
	public static final String[] PLUS_GLYPH = {
			"...#...",
			"...#...",
			"...#...",
			"#######",
			"...#...",
			"...#...",
			"...#..."};
	public static final String[] BACK_GLYPH = {
			"...#...",
			"..#....",
			".#.....",
			"#######",
			".#.....",
			"..#....",
			"...#..."};
	public static final String[] CHECK_GLYPH = {
			".......",
			"......#",
			".....##",
			"#...##.",
			"##.##..",
			".###...",
			"..#...."};
	/** Shown and hidden layers. */
	public static final String[] EYE_GLYPH = {
			"...#####...",
			".##.....##.",
			"#...###...#",
			"#...###...#",
			"#...###...#",
			".##.....##.",
			"...#####..."};
	public static final String[] EYE_CLOSED_GLYPH = {
			"...........",
			"...........",
			"#.........#",
			".##.....##.",
			"...#####...",
			".#...#...#.",
			"..........."};
	/** What a layer shows: streets, a photo, the globe; or just a layer. */
	public static final String[] MAP_GLYPH = {
			"##########",
			"#..#.....#",
			"#..#.....#",
			"#..#######",
			"#..#.....#",
			"#..#.....#",
			"####.....#",
			"#..#.....#",
			"#..#.....#",
			"##########"};
	public static final String[] PHOTO_GLYPH = {
			"##########",
			"#........#",
			"#.##.....#",
			"#.##..#..#",
			"#....###.#",
			"#.#.######",
			"##########",
			"##########"};
	public static final String[] GLOBE_GLYPH = {
			"...####...",
			".###..###.",
			".#.#..#.#.",
			"##########",
			"#..#..#..#",
			"#..#..#..#",
			"##########",
			".#.#..#.#.",
			".###..###.",
			"...####..."};
	public static final String[] LAYERS_GLYPH = {
			"....##....",
			"..######..",
			"##########",
			"..######..",
			"....##....",
			"##......##",
			"..##..##..",
			"....##...."};

	private Ui() {}

	/** Draws a glyph with its top left at x, y; runs of pixels as one fill each. */
	public static void glyph(GuiGraphicsExtractor graphics, String[] glyph, int x, int y, int color) {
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
	public static void glyphCentered(GuiGraphicsExtractor graphics, String[] glyph, int left, int top, int width, int height, int color) {
		glyph(graphics, glyph, left + (width - glyph[0].length()) / 2, top + (height - glyph.length) / 2, color);
	}

	/** A small triangle: pointing down when expanded, right when collapsed. */
	public static void arrow(GuiGraphicsExtractor graphics, int x, int centerY, boolean expanded, int color) {
		if (expanded) {
			for (int row = 0; row < 3; row++) {
				graphics.fill(x + row, centerY - 1 + row, x + 5 - row, centerY + row, color);
			}
		} else {
			for (int col = 0; col < 3; col++) {
				graphics.fill(x + 1 + col, centerY - 2 + col, x + 2 + col, centerY + 3 - col, color);
			}
		}
	}

	public static boolean inside(double mouseX, double mouseY, int left, int top, int width, int height) {
		return mouseX >= left && mouseX < left + width && mouseY >= top && mouseY < top + height;
	}

	/** A box with a border, as the sidebar's controls. */
	public static void box(GuiGraphicsExtractor graphics, int left, int top, int width, int height, int fill) {
		box(graphics, left, top, width, height, BORDER, fill);
	}

	public static void box(GuiGraphicsExtractor graphics, int left, int top, int width, int height, int border, int fill) {
		graphics.fill(left, top, left + width, top + height, border);
		graphics.fill(left + 1, top + 1, left + width - 1, top + height - 1, fill);
	}

	/**
	 * The cross that closes a panel, in a square.
	 *
	 * @return its tooltip if the mouse is over it, else null
	 */
	public static Component closeButton(GuiGraphicsExtractor graphics, int left, int top, int size, int mouseX, int mouseY) {
		boolean hovered = inside(mouseX, mouseY, left, top, size, size);
		if (hovered) {
			graphics.fill(left, top, left + size, top + size, HOVER);
		}
		glyphCentered(graphics, DELETE_GLYPH, left, top, size, size, hovered ? TEXT : TEXT_DIM);
		return hovered ? Component.translatable("pantograph.commands.close").append(Component.literal(" (Esc)").withStyle(ChatFormatting.GRAY)) : null;
	}

	/**
	 * A text button.
	 *
	 * @param primary filled with the accent colour (the main action)
	 */
	public static void button(GuiGraphicsExtractor graphics, Font font, Component label, int left, int top, int width, int height,
			boolean hovered, boolean enabled, boolean primary) {
		int fill = !enabled ? CONTROL : primary ? (hovered ? ACCENT_HOVER : ACCENT) : (hovered ? CONTROL_HOVER : CONTROL);
		box(graphics, left, top, width, height, fill);
		int color = enabled ? TEXT : TEXT_DISABLED;
		graphics.centeredText(font, label, left + width / 2, top + (height - font.lineHeight) / 2 + 1, color);
	}

	/** Width of a text button for a label. */
	public static int buttonWidth(Font font, Component label) {
		return font.width(label) + 12;
	}

	/** A tooltip for the next frame, its lines split at line breaks and wrapped. */
	public static void tooltip(GuiGraphicsExtractor graphics, Font font, Component text, int mouseX, int mouseY) {
		graphics.setTooltipForNextFrame(font, font.split(text, 240), mouseX, mouseY);
	}

	/** A tooltip's text with a grey line below it; either may be null. */
	public static Component withHint(Component text, Component hint) {
		return text == null ? hint : hint == null ? text : text.copy().append("\n").append(hint.copy().withStyle(ChatFormatting.GRAY));
	}

	/** Text cut to a width, with an ellipsis if it doesn't fit. */
	public static String fit(Font font, String text, int width) {
		if (font.width(text) <= width) {
			return text;
		}
		return font.plainSubstrByWidth(text, Math.max(0, width - font.width("…"))) + "…";
	}
}
