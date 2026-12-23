package com.alpsbte.pantograph.browser;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Writes a bitmap font as a TrueType font, so browsers can use it: every run of pixels becomes a rectangle. One em is
 * {@value #EM_PIXELS} font pixels, so at a font size of 16 px a font pixel is 2 px. Pure Java, no Minecraft classes.
 */
final class PixelFont {

	/** A glyph's rectangles {left, top, right, bottom} in font pixels, y up from the baseline, and how far the next one is. */
	record Glyph(List<double[]> rectangles, double advance) {}

	private static final int EM_PIXELS = 8;
	private static final int UNIT = 128;
	private static final int ASCENT = 8 * UNIT;
	private static final int DESCENT = 2 * UNIT;
	private static final String NAME = "Pantograph";

	private PixelFont() {}

	/** A glyph from its bitmap. {@code pixels[row][column]}; {@code ascent}: rows above the baseline; {@code scale}: size of a pixel. */
	static Glyph glyph(boolean[][] pixels, double ascent, double scale) {
		List<double[]> rectangles = new ArrayList<>();
		int width = 0;
		for (int row = 0; row < pixels.length; row++) {
			double top = ascent - row * scale;
			for (int x = 0; x < pixels[row].length; x++) {
				int start = x;
				while (x < pixels[row].length && pixels[row][x]) {
					x++;
				}
				if (x > start) {
					rectangles.add(new double[] {start * scale, top, x * scale, top - scale});
					width = Math.max(width, x);
				}
			}
		}
		// As the game spaces them: a pixel between glyphs.
		return new Glyph(rectangles, Math.floor(width * scale + 0.5) + 1);
	}

	/** The font file. */
	static byte[] write(SortedMap<Integer, Glyph> glyphs) {
		List<Glyph> all = new ArrayList<>();
		all.add(new Glyph(List.of(), 4)); // .notdef
		all.addAll(glyphs.values());

		Bytes glyf = new Bytes();
		Bytes loca = new Bytes();
		Bytes hmtx = new Bytes();
		int maxContours = 0, maxAdvance = 0, xMax = 0, yMin = 0, yMax = 0;
		for (Glyph glyph : all) {
			loca.int32(glyf.size());
			int left = 0;
			if (!glyph.rectangles().isEmpty()) {
				int[] box = glyf.glyph(glyph.rectangles());
				left = box[0];
				xMax = Math.max(xMax, box[2]);
				yMin = Math.min(yMin, box[1]);
				yMax = Math.max(yMax, box[3]);
			}
			// Unsigned in the file: negative space (servers move pictures with it) isn't possible.
			int advance = Math.clamp(units(glyph.advance()), 0, 0xFFFF);
			hmtx.int16(advance).int16(left);
			maxAdvance = Math.max(maxAdvance, advance);
			maxContours = Math.max(maxContours, glyph.rectangles().size());
		}
		loca.int32(glyf.size());

		SortedMap<String, Bytes> tables = new TreeMap<>();
		tables.put("glyf", glyf);
		tables.put("loca", loca);
		tables.put("hmtx", hmtx);
		tables.put("cmap", cmap(glyphs));
		tables.put("name", name());
		tables.put("post", new Bytes().int32(0x00030000).int32(0).int16(-UNIT).int16(UNIT).zeros(20));
		tables.put("maxp", new Bytes().int32(0x00010000).int16(all.size()).int16(4 * maxContours).int16(maxContours).int16(0).int16(0).int16(2).zeros(16));
		tables.put("hhea", new Bytes().int32(0x00010000).int16(ASCENT).int16(-DESCENT).int16(0).int16(maxAdvance).int16(0).int16(0).int16(xMax)
				.int16(1).zeros(14).int16(all.size()));
		tables.put("head", new Bytes().int32(0x00010000).int32(0x00010000).int32(0).int32(0x5F0F3CF5).int16(3).int16(EM_PIXELS * UNIT).zeros(16)
				.int16(0).int16(yMin).int16(xMax).int16(yMax).int16(0).int16(EM_PIXELS).int16(2).int16(1).int16(0));
		tables.put("OS/2", os2(glyphs));

		Bytes file = new Bytes();
		int count = tables.size();
		int power = Integer.highestOneBit(count);
		file.int32(0x00010000).int16(count).int16(16 * power).int16(Integer.numberOfTrailingZeros(power)).int16(16 * (count - power));
		int offset = 12 + 16 * count;
		int headAt = 0;
		for (Map.Entry<String, Bytes> table : tables.entrySet()) {
			byte[] data = table.getValue().toByteArray();
			file.text(table.getKey(), StandardCharsets.US_ASCII).int32(checksum(data)).int32(offset).int32(data.length);
			if (table.getKey().equals("head")) {
				headAt = offset;
			}
			offset += data.length + 3 & ~3;
		}
		for (Bytes table : tables.values()) {
			file.writeBytes(table.toByteArray());
			file.zeros(-table.size() & 3);
		}
		byte[] bytes = file.toByteArray();
		ByteBuffer.wrap(bytes).putInt(headAt + 8, 0xB1B0AFBA - checksum(bytes));
		return bytes;
	}

	/** Which glyph a character has: format 12, one group per character. */
	private static Bytes cmap(SortedMap<Integer, Glyph> glyphs) {
		Bytes groups = new Bytes();
		int index = 0;
		for (int character : glyphs.keySet()) {
			groups.int32(character).int32(character).int32(++index);
		}
		Bytes cmap = new Bytes().int16(0).int16(1).int16(3).int16(10).int32(12)
				.int16(12).int16(0).int32(16 + groups.size()).int32(0).int32(glyphs.size());
		cmap.writeBytes(groups.toByteArray());
		return cmap;
	}

	private static Bytes name() {
		Map<Integer, String> names = new TreeMap<>(Map.of(1, NAME, 2, "Regular", 4, NAME, 6, NAME));
		Bytes records = new Bytes();
		Bytes texts = new Bytes();
		names.forEach((id, text) -> {
			records.int16(3).int16(1).int16(0x409).int16(id).int16(2 * text.length()).int16(texts.size());
			texts.text(text, StandardCharsets.UTF_16BE);
		});
		Bytes name = new Bytes().int16(0).int16(names.size()).int16(6 + records.size());
		name.writeBytes(records.toByteArray());
		name.writeBytes(texts.toByteArray());
		return name;
	}

	private static Bytes os2(SortedMap<Integer, Glyph> glyphs) {
		int first = glyphs.isEmpty() ? 0 : Math.min(0xFFFF, glyphs.firstKey());
		int last = glyphs.isEmpty() ? 0 : Math.min(0xFFFF, glyphs.lastKey());
		return new Bytes().int16(4).int16(6 * UNIT).int16(400).int16(5).int16(0)
				.int16(4 * UNIT).int16(4 * UNIT).int16(0).int16(UNIT).int16(4 * UNIT).int16(4 * UNIT).int16(0).int16(4 * UNIT)
				.int16(UNIT).int16(3 * UNIT).int16(0).zeros(10).zeros(16).text("BTE ", StandardCharsets.US_ASCII).int16(0x40).int16(first).int16(last)
				.int16(ASCENT).int16(-DESCENT).int16(0).int16(ASCENT).int16(DESCENT).int32(1).int32(0)
				.int16(5 * UNIT).int16(7 * UNIT).int16(0).int16(' ').int16(0);
	}

	private static int units(double pixels) {
		return (int) Math.round(pixels * UNIT);
	}

	private static int checksum(byte[] data) {
		int sum = 0;
		for (int i = 0; i < data.length; i++) {
			sum += (data[i] & 0xFF) << 8 * (3 - i % 4);
		}
		return sum;
	}

	/** Big-endian bytes. */
	private static final class Bytes extends ByteArrayOutputStream {

		Bytes int16(int value) {
			this.write(value >> 8);
			this.write(value);
			return this;
		}

		Bytes int32(int value) {
			return this.int16(value >> 16).int16(value);
		}

		Bytes zeros(int count) {
			this.writeBytes(new byte[count]);
			return this;
		}

		Bytes text(String text, java.nio.charset.Charset charset) {
			this.writeBytes(text.getBytes(charset));
			return this;
		}

		/** A glyph's outline. @return its box: {left, bottom, right, top} */
		int[] glyph(List<double[]> rectangles) {
			int[] box = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
			List<int[]> points = new ArrayList<>();
			for (double[] r : rectangles) {
				int left = units(r[0]), top = units(r[1]), right = units(r[2]), bottom = units(r[3]);
				points.addAll(List.of(new int[] {left, bottom}, new int[] {left, top}, new int[] {right, top}, new int[] {right, bottom}));
				box = new int[] {Math.min(box[0], left), Math.min(box[1], bottom), Math.max(box[2], right), Math.max(box[3], top)};
			}
			this.int16(rectangles.size()).int16(box[0]).int16(box[1]).int16(box[2]).int16(box[3]);
			for (int i = 0; i < rectangles.size(); i++) {
				this.int16(4 * i + 3);
			}
			this.int16(0); // no instructions
			for (int i = 0; i < points.size(); i++) {
				this.write(1); // a corner, not a curve
			}
			for (int axis = 0; axis < 2; axis++) {
				int previous = 0;
				for (int[] point : points) {
					this.int16(point[axis] - previous);
					previous = point[axis];
				}
			}
			this.zeros(-this.size() & 3);
			return box;
		}
	}
}
