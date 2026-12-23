package com.alpsbte.pantograph.map;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.tiles.MapLayer;
import com.alpsbte.pantograph.tiles.TileKey;
import com.alpsbte.pantograph.tiles.TileTextures;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.joml.Matrix3x2fStack;

/**
 * Draws map tiles for a {@link MapView}, one map pixel per screen pixel. Used by the map screen and
 * the minimap. Render thread only.
 */
public final class TileRenderer {

	/** Tile levels to go up looking for a lower-resolution stand-in for a missing tile. */
	private static final int MAX_FALLBACK_LEVELS = 6;

	private TileRenderer() {}

	/**
	 * Draws the visible tiles of a layer. Where the layer has no imagery (outside its bounds, a
	 * missing tile, or transparent "no data" pixels) its fallback layer is drawn underneath. Fallback
	 * tiles are only requested there, not while the layer's own tile is still loading.
	 *
	 * <p>Where the server has no tile this deep (it answered "not found"), the layer's nearest tile
	 * further up stands in, scaled up, as past the source's max zoom: national orthophotos often have
	 * their deepest zoom only in some cities. Outside the imagery that tile is "no data" too, so the
	 * fallback layer still shows there.
	 *
	 * @param ratio   screen pixels per GUI unit (the view works in screen pixels)
	 * @param originX GUI position of the view's top left corner
	 * @return which of the two layers actually put imagery on screen, for the credits
	 */
	public static Shown drawLayer(GuiGraphicsExtractor graphics, double ratio, MapView view, float originX, float originY,
			MapLayer layer, MapLayer fallback) {
		TileTextures tiles = Pantograph.tiles(layer);
		TileTextures fallbackTiles = fallback == null ? null : Pantograph.tiles(fallback);
		tiles.beginFrame();
		if (fallbackTiles != null) {
			fallbackTiles.beginFrame();
		}
		boolean layerShown = false;
		boolean fallbackShown = false;
		MapView.TileLayout layout = view.layout(view.tileZoom(layer.source().maxZoom()));
		int perSide = layout.tilesPerSide();

		for (int row = 0; row < layout.rows(); row++) {
			int tileY = layout.firstY() + row;
			if (tileY < 0 || tileY >= perSide) {
				continue;
			}
			for (int col = 0; col < layout.columns(); col++) {
				TileKey key = new TileKey(layout.tileZoom(), Math.floorMod(layout.firstX() + col, perSide), tileY);
				double x = layout.originX() + col * layout.tileSize();
				double y = layout.originY() + row * layout.tileSize();

				boolean covered = layer.covers(key);
				GpuTextureView own = covered ? tiles.get(key) : null;
				TileKey standIn = covered && own == null && tiles.isNotFound(key) ? standInFor(tiles, key) : null;
				if (fallbackTiles != null) {
					TileTextures.State state = covered ? tiles.state(key) : TileTextures.State.MISSING;
					boolean needed = standIn != null ? tiles.isTransparent(standIn)
							: state == TileTextures.State.MISSING || tiles.isTransparent(key);
					// While the layer's tile loads, show the fallback only if it is already there.
					if ((needed || state == TileTextures.State.LOADING)
							&& drawTile(graphics, ratio, originX, originY, fallbackTiles, fallback, key, needed, x, y, layout.tileSize())) {
						fallbackShown = true;
					}
				}
				if (own != null) {
					blitTile(graphics, ratio, originX, originY, own, 0, 1, 0, 1, x, y, layout.tileSize());
					layerShown = true;
				} else if (standIn != null) {
					blitPart(graphics, ratio, originX, originY, tiles.peek(standIn), key, standIn, x, y, layout.tileSize());
					layerShown = true;
				} else if (covered && tiles.state(key) == TileTextures.State.LOADING) {
					// Loading: a lower-resolution stand-in from the tiles above, if loaded. Not for a missing
					// tile, unless the server has none this deep (above): elsewhere the fallback layer belongs.
					layerShown |= drawTile(graphics, ratio, originX, originY, tiles, layer, key, false, x, y, layout.tileSize());
				}
			}
		}
		return new Shown(layerShown, fallbackShown);
	}

	/**
	 * Which layers put imagery on screen.
	 *
	 * @param layer    the selected layer
	 * @param fallback its fallback
	 */
	public record Shown(boolean layer, boolean fallback) {

		/** The credits to show: of each layer on screen; the selected layer's while nothing is loaded yet. */
		public java.util.List<String> credits(MapLayer selected, MapLayer fallbackLayer, boolean shortForm) {
			java.util.List<String> credits = new java.util.ArrayList<>();
			if (this.layer || !this.fallback) {
				credits.add(shortForm ? selected.source().shortAttribution() : selected.source().attribution());
			}
			if (this.fallback && fallbackLayer != null) {
				credits.add(shortForm ? fallbackLayer.source().shortAttribution() : fallbackLayer.source().attribution());
			}
			credits.removeIf(String::isBlank);
			return credits;
		}
	}

	/**
	 * Draws the area of {@code key} from a layer: its tile (requested if {@code request}), else the
	 * matching part of a loaded tile further up. Deeper than the layer goes, the matching part of its
	 * deepest tile is used.
	 *
	 * @return whether anything was drawn
	 */
	private static boolean drawTile(GuiGraphicsExtractor graphics, double ratio, float originX, float originY, TileTextures tiles, MapLayer layer, TileKey key,
			boolean request, double x, double y, double size) {
		int maxZoom = layer.source().maxZoom();
		int first = Math.max(0, key.z() - maxZoom);
		for (int levels = first; levels <= Math.min(key.z(), first + MAX_FALLBACK_LEVELS); levels++) {
			TileKey source = key.ancestor(levels);
			boolean deepest = levels == first;
			GpuTextureView texture = request && deepest ? tiles.get(source) : tiles.peek(source);
			if (texture != null) {
				blitPart(graphics, ratio, originX, originY, texture, key, source, x, y, size);
				return true;
			}
		}
		return false;
	}

	/**
	 * The nearest loaded tile above one the server doesn't have, past others it doesn't have either;
	 * requests the next one up if it isn't known yet. Null while there is none (yet), or a tile on the
	 * way failed otherwise (a blank one marks "no map here": the fallback layer belongs there).
	 */
	private static TileKey standInFor(TileTextures tiles, TileKey key) {
		for (int levels = 1; levels <= Math.min(key.z(), MAX_FALLBACK_LEVELS); levels++) {
			TileKey up = key.ancestor(levels);
			if (tiles.get(up) != null) {
				return up;
			}
			if (!tiles.isNotFound(up)) {
				return null;
			}
		}
		return null;
	}

	/** Draws the part of {@code source}'s texture, a tile further up, that covers {@code key}. */
	private static void blitPart(GuiGraphicsExtractor graphics, double ratio, float originX, float originY, GpuTextureView texture,
			TileKey key, TileKey source, double x, double y, double size) {
		int levels = key.z() - source.z();
		float part = 1f / (1 << levels);
		float u0 = (key.x() - (source.x() << levels)) * part;
		float v0 = (key.y() - (source.y() << levels)) * part;
		blitTile(graphics, ratio, originX, originY, texture, u0, u0 + part, v0, v0 + part, x, y, size);
	}

	/** Draws (part of) a tile texture into the screen square at {@code x}, {@code y} (screen pixels). */
	private static void blitTile(GuiGraphicsExtractor graphics, double ratio, float originX, float originY, GpuTextureView texture, float u0, float u1, float v0, float v1,
			double x, double y, double size) {
		GpuSampler sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(originX + (float) (x / ratio), originY + (float) (y / ratio));
		pose.scale((float) (size / ratio / MapView.TILE_SIZE));
		graphics.blit(texture, sampler, 0, 0, MapView.TILE_SIZE, MapView.TILE_SIZE, u0, u1, v0, v1);
		pose.popMatrix();
	}

}
