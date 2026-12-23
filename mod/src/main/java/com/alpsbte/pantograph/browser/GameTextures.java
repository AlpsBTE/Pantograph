package com.alpsbte.pantograph.browser;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.map.PlayerHeads;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.UUID;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;

/** The game's own looks for the map in the browser, with the player's resource packs: its font, buttons and player heads. */
final class GameTextures {

	private static final Identifier DEFAULT_FONT = Identifier.withDefaultNamespace("default");
	private static final int FACE = 8;
	private static final int SKIN_SIZE = 64;

	/** More rectangles than any letter has, and few enough for a font file: only menu pictures have more. */
	private static final int MAX_RECTANGLES = 2000;

	/**
	 * Where a character is in an image, in the image's pixels; {@code scale}: font pixels per image pixel;
	 * {@code picture}: whether it is one, rather than a letter.
	 */
	private record Cell(Identifier file, int x, int y, int width, int height, int ascent, double scale, boolean picture) {}

	/** A font's characters: all of them, and those from images. */
	private static final class LoadedFont {
		final SortedMap<Integer, PixelFont.Glyph> glyphs = new TreeMap<>();
		final Map<Integer, Cell> cells = new HashMap<>();
	}

	/** The fonts read since the resource packs last changed. Reading them is slow, and locks only this. */
	private static final class Fonts {
		private final Map<Identifier, LoadedFont> loaded = new HashMap<>();
		/** The default font for the browser. */
		private byte[] file = null;

		synchronized LoadedFont load(Identifier id) {
			LoadedFont font = this.loaded.get(id);
			if (font == null) {
				font = new LoadedFont();
				addFont(id, font, 0);
				if (!id.equals(DEFAULT_FONT)) {
					// Only the default font is written to a file; the others needn't keep their shapes.
					font.glyphs.replaceAll((character, glyph) -> new PixelFont.Glyph(List.of(), glyph.advance()));
				}
				this.loaded.put(id, font);
			}
			return font;
		}

		synchronized byte[] file() throws IOException {
			if (this.file == null) {
				this.file = PixelFont.write(this.load(DEFAULT_FONT).glyphs);
			}
			return this.file;
		}
	}

	private static volatile Fonts fonts = new Fonts();
	private static volatile int revision = 0;

	private GameTextures() {}

	/** A file of the game's assets, e.g. {@code textures/gui/sprites/widget/button.png}. */
	static byte[] read(String path) throws IOException {
		try (InputStream in = Minecraft.getInstance().getResourceManager().open(Identifier.withDefaultNamespace(path))) {
			return in.readAllBytes();
		}
	}

	/** Reads the fonts again when next asked for. Render thread only, which never waits for one being read. */
	static void clear() {
		fonts = new Fonts();
		revision++;
	}

	/** Changes when the fonts may have. */
	static int fontRevision() {
		return revision;
	}

	/**
	 * The game's font as a TrueType font: its bitmap glyphs, so the Latin, Greek and Cyrillic ones. For others the
	 * browser takes its own font.
	 */
	static byte[] font() throws IOException {
		return fonts.file();
	}

	/**
	 * What the page can't draw with {@link #font}: a font's pictures as {character: [width, height, ascent, advance]}, and
	 * its spaces as {character: advance}, which may be negative. In font pixels. Not on the render thread: may read many files.
	 */
	static JsonObject describeFont(Identifier id) {
		Fonts current = fonts;
		LoadedFont font = current.load(id);
		LoadedFont letters = current.load(DEFAULT_FONT);
		JsonObject pictures = new JsonObject();
		font.cells.forEach((character, cell) -> {
			// Other fonts often include the default one.
			if (cell.picture() || !cell.equals(letters.cells.get(character))) {
				JsonArray size = new JsonArray();
				size.add(cell.width() * cell.scale());
				size.add(cell.height() * cell.scale());
				size.add(cell.ascent());
				size.add(font.glyphs.get(character).advance());
				pictures.add(Character.toString(character), size);
			}
		});
		JsonObject spaces = new JsonObject();
		font.glyphs.forEach((character, glyph) -> {
			if (character != ' ' && !font.cells.containsKey(character)) {
				spaces.addProperty(Character.toString(character), glyph.advance());
			}
		});
		JsonObject json = new JsonObject();
		json.add("pictures", pictures);
		json.add("spaces", spaces);
		return json;
	}

	/** A character's picture, in its own colours. Null if the font has none, or it can't be read. */
	static byte[] glyph(Identifier font, int character) {
		Cell cell = fonts.load(font).cells.get(character);
		if (cell == null) {
			return null;
		}
		try {
			return png(image(cell.file()).getSubimage(cell.x(), cell.y(), cell.width(), cell.height()));
		} catch (IOException e) {
			Pantograph.LOGGER.warn("Browser map: could not read {}", cell.file(), e);
			return null;
		}
	}

	/**
	 * Adds a font's glyphs; those that are there already come first in the game too. Every resource pack may have a part
	 * of the font: they add up, the topmost pack first.
	 */
	private static void addFont(Identifier id, LoadedFont font, int depth) {
		for (Resource part : Minecraft.getInstance().getResourceManager().getResourceStack(id.withPath(path -> "font/" + path + ".json")).reversed()) {
			try (Reader reader = part.openAsReader()) {
				for (JsonElement provider : JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("providers")) {
					addProvider(provider.getAsJsonObject(), font, depth);
				}
			} catch (IOException | RuntimeException e) {
				Pantograph.LOGGER.warn("Browser map: could not read the font {} of {}", id, part.sourcePackId(), e);
			}
		}
	}

	/** One that can't be read is left out, not the rest of the font. */
	private static void addProvider(JsonObject provider, LoadedFont font, int depth) {
		try {
			switch (provider.get("type").getAsString()) {
				case "reference" -> {
					if (depth < 4) {
						addFont(Identifier.parse(provider.get("id").getAsString()), font, depth + 1);
					}
				}
				case "space" -> provider.getAsJsonObject("advances").asMap().forEach((character, advance) ->
						font.glyphs.putIfAbsent(character.codePointAt(0), new PixelFont.Glyph(List.of(), advance.getAsDouble())));
				case "bitmap" -> addBitmap(provider, font);
				default -> { } // unifont and TrueType fonts
			}
		} catch (IOException | RuntimeException e) {
			Pantograph.LOGGER.warn("Browser map: could not read a part of the font: {}", provider.get("file"), e);
		}
	}

	private static BufferedImage image(Identifier file) throws IOException {
		try (InputStream in = Minecraft.getInstance().getResourceManager().open(file)) {
			BufferedImage image = ImageIO.read(in);
			if (image == null) {
				throw new IOException("Not an image: " + file);
			}
			return image;
		}
	}

	private static void addBitmap(JsonObject provider, LoadedFont font) throws IOException {
		Identifier file = Identifier.parse(provider.get("file").getAsString()).withPrefix("textures/");
		BufferedImage image = image(file);
		int height = provider.has("height") ? provider.get("height").getAsInt() : 8;
		int ascent = provider.get("ascent").getAsInt();
		var rows = provider.getAsJsonArray("chars");
		int cellHeight = image.getHeight() / rows.size();
		double scale = (double) height / cellHeight;
		for (int row = 0; row < rows.size(); row++) {
			int[] characters = rows.get(row).getAsString().codePoints().toArray();
			int cellWidth = image.getWidth() / characters.length;
			for (int column = 0; column < characters.length; column++) {
				int character = characters[column];
				if (character == 0 || font.glyphs.containsKey(character)) {
					continue;
				}
				int left = column * cellWidth;
				int top = row * cellHeight;
				boolean[][] pixels = new boolean[cellHeight][cellWidth];
				boolean white = true;
				for (int y = 0; y < cellHeight; y++) {
					for (int x = 0; x < cellWidth; x++) {
						int color = image.getRGB(left + x, top + y);
						pixels[y][x] = color >>> 24 != 0;
						white &= !pixels[y][x] || color == 0xFFFFFFFF;
					}
				}
				PixelFont.Glyph glyph = PixelFont.glyph(pixels, ascent, scale);
				// The font file has no colours: a picture (servers have badges and menus as characters) would be a solid block.
				// There it is just its space, and the page draws it itself where it can.
				boolean picture = !white || glyph.rectangles().size() > MAX_RECTANGLES || Character.getType(character) == Character.PRIVATE_USE;
				if (picture) {
					glyph = new PixelFont.Glyph(List.of(), glyph.advance());
				}
				font.cells.put(character, new Cell(file, left, top, cellWidth, cellHeight, ascent, scale, picture));
				font.glyphs.put(character, glyph);
			}
		}
	}

	// Player heads

	/** Changes when the player's skin does, e.g. once it has been downloaded. Render thread only. */
	static String skinKey(UUID id) {
		return Integer.toHexString(skin(id).hashCode());
	}

	private static Identifier skin(UUID id) {
		return PlayerHeads.skinOf(id).body().texturePath();
	}

	/** The front of a player's head with its outer layer, one pixel per skin pixel. Null if it can't be read. */
	static byte[] head(UUID id) {
		BufferedImage head = BrowserBridge.onGame(() -> {
			Identifier skin = skin(id);
			// Downloaded skins are kept in memory, the default ones are files.
			if (Minecraft.getInstance().getTextureManager().getTexture(skin) instanceof DynamicTexture texture && texture.getPixels() != null) {
				return face(texture.getPixels());
			}
			try (InputStream in = Minecraft.getInstance().getResourceManager().open(skin); NativeImage image = NativeImage.read(in)) {
				return face(image);
			} catch (IOException e) {
				Pantograph.LOGGER.debug("Browser map: no pixels for skin {}", skin, e);
				return null;
			}
		});
		return head == null ? null : png(head);
	}

	private static BufferedImage face(NativeImage skin) {
		int scale = Math.max(1, skin.getWidth() / SKIN_SIZE);
		BufferedImage face = new BufferedImage(FACE, FACE, BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < FACE; y++) {
			for (int x = 0; x < FACE; x++) {
				int outer = skin.getPixel((5 * FACE + x) * scale, (FACE + y) * scale);
				face.setRGB(x, y, outer >>> 24 != 0 ? outer : skin.getPixel((FACE + x) * scale, (FACE + y) * scale));
			}
		}
		return face;
	}

	static byte[] png(BufferedImage image) {
		ByteArrayOutputStream png = new ByteArrayOutputStream();
		try {
			ImageIO.write(image, "png", png);
		} catch (IOException e) {
			throw new java.io.UncheckedIOException(e);
		}
		return png.toByteArray();
	}
}
