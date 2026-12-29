package com.alpsbte.pantograph.map;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.projection.GeoPos;
import com.alpsbte.pantograph.tiles.LayerCategory;
import com.alpsbte.pantograph.tiles.LayerLabel;
import com.alpsbte.pantograph.tiles.LayerNames;
import com.alpsbte.pantograph.tiles.MapLayer;
import com.alpsbte.pantograph.tiles.Mercator;
import com.alpsbte.pantograph.tiles.TileKey;
import com.alpsbte.pantograph.tiles.TileSource;
import com.alpsbte.pantograph.tiles.TileTextures;
import com.alpsbte.pantograph.ui.Ui;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/**
 * Draws what a layer is, the same in every list: a little picture of what it shows where the player is, then its
 * {@link LayerLabel}. Without anything to show there, an icon of its category is in the picture's place. GUI units.
 */
public final class LayerPainter implements AutoCloseable {

	/** Height of a row, with room around the picture. */
	public static final int ROW_HEIGHT = 24;

	private static final int PICTURE_SIZE = 18;
	private static final int TEXT_LEFT = PICTURE_SIZE + 4;
	/** How much of a tile is in a picture, in its pixels: all of it would be too small to make out. */
	private static final int PICTURE_PIXELS = 96;
	private static final float PICTURE_PART = (float) PICTURE_PIXELS / MapView.TILE_SIZE;
	/** Tile levels to go up for a picture if there is none this deep. */
	private static final int MAX_LEVELS_UP = 3;
	/** Tiles kept per source: the picture's, and those it was made of at the places before. */
	private static final int MAX_LOADED = 8;

	private final Surroundings surroundings;
	/** Per source. Not the map's own: a layer in the menu may not be on the map, and its picture is another zoom's. */
	private final Map<TileSource, TileTextures> tiles = new HashMap<>();
	/** The last picture per layer id, which stays until the next one is loaded. */
	private final Map<String, Picture> pictures = new HashMap<>();
	/** What the layers are called, by themselves and under their place. */
	private final Map<MapLayer, LayerLabel> labels = new IdentityHashMap<>();
	private final Map<MapLayer, LayerLabel> labelsUnderPlace = new IdentityHashMap<>();

	/** Part of a tile: its top left corner, from 0 to 1. */
	private record Picture(TileTextures tiles, TileKey tile, float u, float v) {

		/** The part around a place, as far as the tile goes. */
		static Picture around(GeoPos place, TileTextures tiles, TileKey tile) {
			int perSide = TileKey.tilesPerSide(tile.z());
			return new Picture(tiles, tile, start(Mercator.x(place.lon()) * perSide - tile.x()), start(Mercator.y(place.lat()) * perSide - tile.y()));
		}

		private static float start(double at) {
			return Math.clamp((float) at - PICTURE_PART / 2, 0, 1 - PICTURE_PART);
		}
	}

	LayerPainter(Surroundings surroundings) {
		this.surroundings = surroundings;
	}

	/** Call every frame, before drawing. */
	void beginFrame() {
		this.tiles.values().forEach(TileTextures::beginFrame);
	}

	@Override
	public void close() {
		this.tiles.values().forEach(TileTextures::close);
		this.tiles.clear();
		this.pictures.clear();
		this.labels.clear();
		this.labelsUnderPlace.clear();
	}

	/**
	 * Draws the layer into a row whose content starts at {@code x}.
	 *
	 * @param underPlace see {@link LayerLabel#of}
	 * @return what there was no room for, as a tooltip; null if everything is there
	 */
	public Component draw(GuiGraphicsExtractor graphics, Font font, MapLayer layer, boolean underPlace, int x, int top, int width,
			int titleColor, int detailColor) {
		this.drawPicture(graphics, layer, x, top + (ROW_HEIGHT - PICTURE_SIZE) / 2);

		LayerLabel label = (underPlace ? this.labelsUnderPlace : this.labels).computeIfAbsent(layer,
				unused -> LayerLabel.of(layer, underPlace, LayerNames.GAME));
		int room = width - TEXT_LEFT;
		String title = Ui.fit(font, font.width(label.title()) <= room ? label.title() : label.shortTitle(), room);
		// Whole details only, but always the first.
		List<String> details = new ArrayList<>(label.details());
		while (details.size() > 1 && font.width(String.join(LayerLabel.SEPARATOR, details)) > room) {
			details.removeLast();
		}
		String detail = Ui.fit(font, String.join(LayerLabel.SEPARATOR, details), room);
		int textLeft = x + TEXT_LEFT;
		if (detail.isEmpty()) {
			graphics.text(font, title, textLeft, top + (ROW_HEIGHT - font.lineHeight) / 2 + 1, titleColor, false);
		} else {
			graphics.text(font, title, textLeft, top + 3, titleColor, false);
			graphics.text(font, detail, textLeft, top + 4 + font.lineHeight, detailColor, false);
		}
		return title.equals(label.title()) && detail.equals(label.detail()) ? null
				: Component.literal(label.title() + "\n" + label.detail());
	}

	private void drawPicture(GuiGraphicsExtractor graphics, MapLayer layer, int left, int top) {
		graphics.fill(left, top, left + PICTURE_SIZE, top + PICTURE_SIZE, Ui.SEPARATOR);
		graphics.fill(left + 1, top + 1, left + PICTURE_SIZE - 1, top + PICTURE_SIZE - 1, Ui.CONTROL);
		Ui.glyphCentered(graphics, icon(layer.category()), left, top, PICTURE_SIZE, PICTURE_SIZE, Ui.TEXT_DIM);
		// Over the icon, which stays visible where a tile is empty: some servers have such tiles outside their country.
		this.drawTile(graphics, layer, left, top);
	}

	/** From the first source that has a tile there. */
	private void drawTile(GuiGraphicsExtractor graphics, MapLayer layer, int left, int top) {
		if (this.surroundings.sourcesHere(layer).stream().noneMatch(source -> this.findPicture(layer, source))) {
			this.pictures.remove(layer.id());
		}
		Picture picture = this.pictures.get(layer.id());
		GpuTextureView texture = picture == null ? null : picture.tiles().get(picture.tile());
		if (texture == null) {
			return;
		}
		graphics.outline(left, top, PICTURE_SIZE, PICTURE_SIZE, 0xFF000000);
		graphics.blit(texture, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR), left + 1, top + 1,
				left + PICTURE_SIZE - 1, top + PICTURE_SIZE - 1, picture.u(), picture.u() + PICTURE_PART, picture.v(), picture.v() + PICTURE_PART);
	}

	/** @return whether the source has a tile for the picture, or may have one that is still loading */
	private boolean findPicture(MapLayer layer, TileSource source) {
		TileTextures tiles = this.tiles.computeIfAbsent(source,
				unused -> new TileTextures(source, Pantograph.tileCache(source), 1, Pantograph.userAgent(), MAX_LOADED));
		GeoPos place = this.surroundings.place();
		TileKey key = TileKey.at(place, layer.pictureZoom(source));
		for (int up = 0; up < MAX_LEVELS_UP && key.z() > source.minZoom() && tiles.get(key) == null && tiles.isNotFound(key); up++) {
			key = key.ancestor(1);
		}
		if (tiles.get(key) != null) {
			this.pictures.put(layer.id(), Picture.around(place, tiles, key));
			return true;
		}
		return tiles.isLoading(key);
	}

	private static String[] icon(LayerCategory category) {
		return switch (category) {
			case MAP -> Ui.MAP_GLYPH;
			case ORTHOPHOTO -> Ui.PHOTO_GLYPH;
			case SATELLITE -> Ui.GLOBE_GLYPH;
			case OTHER -> Ui.LAYERS_GLYPH;
		};
	}
}
