package com.alpsbte.pantograph.browser;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.map.PlayerHeads;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.util.List;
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

	private static final String FONT = "default";
	private static final int FACE = 8;
	private static final int SKIN_SIZE = 64;

	/** More rectangles than any letter has, and few enough for a font file: only menu pictures have more. */
	private static final int MAX_RECTANGLES = 2000;

	private static byte[] font = null;

	private GameTextures() {}

	/** A file of the game's assets, e.g. {@code textures/gui/sprites/widget/button.png}. */
	static byte[] read(String path) throws IOException {
		try (InputStream in = Minecraft.getInstance().getResourceManager().open(Identifier.withDefaultNamespace(path))) {
			return in.readAllBytes();
		}
	}

	/** Reads the font again when next asked for. */
	static synchronized void clear() {
		font = null;
	}

	/**
	 * The game's font as a TrueType font: its bitmap glyphs, so the Latin, Greek and Cyrillic ones. For others the
	 * browser takes its own font.
	 */
	static synchronized byte[] font() throws IOException {
		if (font == null) {
			SortedMap<Integer, PixelFont.Glyph> glyphs = new TreeMap<>();
			addFont(FONT, glyphs, 0);
			font = PixelFont.write(glyphs);
		}
		return font;
	}

	/**
	 * Adds a font's glyphs; those that are there already come first in the game too. Every resource pack may have a part
	 * of the font: they add up, the topmost pack first.
	 */
	private static void addFont(String name, SortedMap<Integer, PixelFont.Glyph> glyphs, int depth) {
		for (Resource part : Minecraft.getInstance().getResourceManager().getResourceStack(Identifier.withDefaultNamespace("font/" + name + ".json")).reversed()) {
			try (Reader reader = part.openAsReader()) {
				for (JsonElement provider : JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("providers")) {
					addProvider(provider.getAsJsonObject(), glyphs, depth);
				}
			} catch (IOException | RuntimeException e) {
				Pantograph.LOGGER.warn("Browser map: could not read the font {} of {}", name, part.sourcePackId(), e);
			}
		}
	}

	/** One that can't be read is left out, not the rest of the font. */
	private static void addProvider(JsonObject provider, SortedMap<Integer, PixelFont.Glyph> glyphs, int depth) {
		try {
			switch (provider.get("type").getAsString()) {
				case "reference" -> {
					Identifier id = Identifier.parse(provider.get("id").getAsString());
					if (depth < 4 && id.getNamespace().equals(Identifier.DEFAULT_NAMESPACE)) {
						addFont(id.getPath(), glyphs, depth + 1);
					}
				}
				case "space" -> provider.getAsJsonObject("advances").asMap().forEach((character, advance) ->
						glyphs.putIfAbsent(character.codePointAt(0), new PixelFont.Glyph(List.of(), advance.getAsDouble())));
				case "bitmap" -> addBitmap(provider, glyphs);
				default -> { } // unifont and TrueType fonts
			}
		} catch (IOException | RuntimeException e) {
			Pantograph.LOGGER.warn("Browser map: could not read a part of the font: {}", provider.get("file"), e);
		}
	}

	private static void addBitmap(JsonObject provider, SortedMap<Integer, PixelFont.Glyph> glyphs) throws IOException {
		Identifier file = Identifier.parse(provider.get("file").getAsString()).withPrefix("textures/");
		BufferedImage image;
		try (InputStream in = Minecraft.getInstance().getResourceManager().open(file)) {
			image = ImageIO.read(in);
		}
		int height = provider.has("height") ? provider.get("height").getAsInt() : 8;
		int ascent = provider.get("ascent").getAsInt();
		var rows = provider.getAsJsonArray("chars");
		int cellHeight = image.getHeight() / rows.size();
		for (int row = 0; row < rows.size(); row++) {
			int[] characters = rows.get(row).getAsString().codePoints().toArray();
			int cellWidth = image.getWidth() / characters.length;
			for (int column = 0; column < characters.length; column++) {
				if (characters[column] == 0 || glyphs.containsKey(characters[column])) {
					continue;
				}
				boolean[][] pixels = new boolean[cellHeight][cellWidth];
				boolean colored = false;
				for (int y = 0; y < cellHeight; y++) {
					for (int x = 0; x < cellWidth; x++) {
						int color = image.getRGB(column * cellWidth + x, row * cellHeight + y);
						pixels[y][x] = color >>> 24 != 0;
						colored |= pixels[y][x] && ((color >> 16 & 0xFF) != (color & 0xFF) || (color >> 8 & 0xFF) != (color & 0xFF));
					}
				}
				PixelFont.Glyph glyph = PixelFont.glyph(pixels, ascent, (double) height / cellHeight);
				// A font has no colours: a picture (servers have badges and menus as characters) would be a solid block. Just its space.
				boolean picture = colored || glyph.rectangles().size() > MAX_RECTANGLES;
				glyphs.put(characters[column], picture ? new PixelFont.Glyph(List.of(), glyph.advance()) : glyph);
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
