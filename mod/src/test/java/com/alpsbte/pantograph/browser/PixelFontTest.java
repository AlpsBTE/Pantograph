package com.alpsbte.pantograph.browser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Font;
import java.awt.font.FontRenderContext;
import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

class PixelFontTest {

	/** An "L" three pixels wide and seven high, in an 8×8 cell. */
	private static PixelFont.Glyph letterL() {
		boolean[][] pixels = new boolean[8][8];
		for (int row = 0; row < 7; row++) {
			pixels[row][0] = true;
		}
		pixels[6][1] = pixels[6][2] = true;
		return PixelFont.glyph(pixels, 7, 1);
	}

	@Test
	void writesAFontOthersCanRead() throws Exception {
		TreeMap<Integer, PixelFont.Glyph> glyphs = new TreeMap<>();
		glyphs.put((int) ' ', new PixelFont.Glyph(List.of(), 4));
		glyphs.put((int) 'L', letterL());
		glyphs.put((int) 'M', letterL());
		glyphs.put((int) 'ß', letterL());
		Font font = Font.createFont(Font.TRUETYPE_FONT, new ByteArrayInputStream(PixelFont.write(glyphs))).deriveFont(16f);
		for (char character : " LMß".toCharArray()) {
			assertTrue(font.canDisplay(character), "has " + character);
		}
		assertFalse(font.canDisplay('A'));
		assertFalse(font.canDisplay('N'));

		// At 16 px, a font pixel is 2 px: three wide and one apart, seven above the baseline.
		FontRenderContext context = new FontRenderContext(null, true, true);
		var glyph = font.createGlyphVector(context, "ßL");
		assertEquals(8, glyph.getGlyphMetrics(0).getAdvance(), 0.01);
		var box = glyph.getGlyphOutline(1).getBounds2D();
		assertEquals(8, box.getMinX(), 0.01);
		assertEquals(14, box.getMaxX(), 0.01);
		assertEquals(-14, box.getMinY(), 0.01);
		assertEquals(0, box.getMaxY(), 0.01);
	}
}
