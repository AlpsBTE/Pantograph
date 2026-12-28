package com.alpsbte.pantograph.map;

import com.alpsbte.pantograph.Pantograph;
import com.alpsbte.pantograph.tiles.MapLayer;
import com.alpsbte.pantograph.tiles.TileKey;
import com.alpsbte.pantograph.tiles.TileSource;
import com.alpsbte.pantograph.tiles.TileTextures;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.util.List;
import java.util.function.Function;
import java.util.stream.IntStream;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.joml.Matrix3x2fStack;

/**
 * Draws map tiles for a {@link MapView}, one map pixel per screen pixel. Used by the map screen and
 * the minimap. Render thread only.
 */
public final class TileRenderer {

	/** Tile levels to go up looking for a lower-resolution stand-in for a missing tile. */
	private static final int MAX_STAND_IN_LEVELS = 6;

	/**
	 * What a layer has for one square of the map.
	 *
	 * @param texture     its tile there, or one further up; null if it has nothing (yet)
	 * @param tile        which tile that is
	 * @param transparent whether what is below shows through
	 * @param loading     whether the layer's own tile is still to come
	 */
	private record Piece(GpuTextureView texture, TileKey tile, boolean transparent, boolean loading) {
		static final Piece NOTHING = new Piece(null, null, true, false);
	}

	private TileRenderer() {}

	/**
	 * Draws the visible tiles of the layers. Where a layer has no imagery (outside its area, a missing tile, or
	 * transparent "no data" pixels), the ones below it show. Tiles of a lower layer are only requested there, not where
	 * it is covered or while the tile above is still loading.
	 *
	 * @param ratio   screen pixels per GUI unit (the view works in screen pixels)
	 * @param originX GUI position of the view's top left corner
	 * @param layers  topmost first
	 * @return the layers to credit: those that put imagery on screen, or the topmost while nothing is loaded yet
	 */
	public static List<MapLayer> draw(GuiGraphicsExtractor graphics, double ratio, MapView view, float originX, float originY,
			List<MapLayer> layers) {
		if (layers.isEmpty()) {
			return List.of();
		}
		int count = layers.size();
		TileTextures[] tiles = new TileTextures[count];
		int maxZoom = 0;
		for (int i = 0; i < count; i++) {
			tiles[i] = Pantograph.tiles(layers.get(i));
			tiles[i].beginFrame();
			maxZoom = Math.max(maxZoom, layers.get(i).source().maxZoom());
		}
		boolean[] shown = new boolean[count];
		Piece[] pieces = new Piece[count];
		// One grid for all of them; those that don't go as deep are scaled up in it.
		MapView.TileLayout layout = view.layout(view.tileZoom(maxZoom));
		int perSide = layout.tilesPerSide();

		for (int row = 0; row < layout.rows(); row++) {
			int tileY = layout.firstY() + row;
			if (tileY < 0 || tileY >= perSide) {
				continue;
			}
			for (int col = 0; col < layout.columns(); col++) {
				TileKey square = new TileKey(layout.tileZoom(), Math.floorMod(layout.firstX() + col, perSide), tileY);
				// Down to the first layer that covers what is below it, then drawn from there up.
				int depth = 0;
				boolean request = true;
				boolean covered = false;
				while (depth < count && !covered) {
					Piece piece = pieceOf(layers.get(depth), tiles[depth], square, request);
					pieces[depth++] = piece;
					covered = !piece.transparent();
					request &= !piece.loading();
				}
				double x = layout.originX() + col * layout.tileSize();
				double y = layout.originY() + row * layout.tileSize();
				while (--depth >= 0) {
					if (pieces[depth].texture() != null) {
						blit(graphics, ratio, originX, originY, pieces[depth], square, x, y, layout.tileSize());
						shown[depth] = true;
					}
				}
			}
		}
		List<MapLayer> credited = IntStream.range(0, count).filter(i -> shown[i]).mapToObj(layers::get).toList();
		return credited.isEmpty() ? layers.subList(0, 1) : credited;
	}

	/** The credits of layers, each once: {@link TileSource#attribution} or {@link TileSource#shortAttribution}. */
	public static List<String> credits(List<MapLayer> layers, Function<TileSource, String> credit) {
		return layers.stream().map(MapLayer::source).map(credit).filter(text -> !text.isBlank()).distinct().toList();
	}

	/**
	 * What a layer has for a square: its tile, or the deepest one there is if the square is deeper than the source goes.
	 *
	 * <p>Where the server has no tile this deep (it answered "not found"), the layer's nearest tile further up stands
	 * in, scaled up: national orthophotos often have their deepest zoom only in some cities. Outside the imagery that
	 * tile is "no data" too, so what is below still shows there.
	 *
	 * @param request whether to ask for tiles that aren't loaded
	 */
	private static Piece pieceOf(MapLayer layer, TileTextures tiles, TileKey square, boolean request) {
		if (!layer.covers(square)) {
			return Piece.NOTHING;
		}
		TileKey own = square.ancestor(Math.max(0, square.z() - layer.source().maxZoom()));
		if (!request) {
			return loadedPiece(tiles, own, false);
		}
		for (int levels = 0; levels <= Math.min(own.z() - layer.source().minZoom(), MAX_STAND_IN_LEVELS); levels++) {
			TileKey tile = own.ancestor(levels);
			GpuTextureView texture = tiles.get(tile);
			if (texture != null) {
				return new Piece(texture, tile, tiles.isTransparent(tile), false);
			}
			if (tiles.isLoading(tile)) {
				// The one right above a tile that isn't there usually is; further up, the layer more likely has nothing here.
				return levels <= 1 ? loadedPiece(tiles, own, true) : Piece.NOTHING;
			}
			if (!tiles.isNotFound(tile)) {
				// Failed, or a blank one that marks "no map here".
				return Piece.NOTHING;
			}
		}
		return Piece.NOTHING;
	}

	/** The tile, or the nearest one further up, that is loaded already. */
	private static Piece loadedPiece(TileTextures tiles, TileKey own, boolean loading) {
		for (int levels = 0; levels <= Math.min(own.z(), MAX_STAND_IN_LEVELS); levels++) {
			TileKey tile = own.ancestor(levels);
			GpuTextureView texture = tiles.peek(tile);
			if (texture != null) {
				return new Piece(texture, tile, tiles.isTransparent(tile), loading);
			}
		}
		return new Piece(null, null, true, loading);
	}

	/** Draws the part of a tile that covers {@code square} into its place at {@code x}, {@code y} (screen pixels). */
	private static void blit(GuiGraphicsExtractor graphics, double ratio, float originX, float originY, Piece piece, TileKey square,
			double x, double y, double size) {
		int levels = square.z() - piece.tile().z();
		float part = 1f / (1 << levels);
		float u = (square.x() - (piece.tile().x() << levels)) * part;
		float v = (square.y() - (piece.tile().y() << levels)) * part;
		GpuSampler sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(originX + (float) (x / ratio), originY + (float) (y / ratio));
		pose.scale((float) (size / ratio / MapView.TILE_SIZE));
		graphics.blit(piece.texture(), sampler, 0, 0, MapView.TILE_SIZE, MapView.TILE_SIZE, u, u + part, v, v + part);
		pose.popMatrix();
	}
}
