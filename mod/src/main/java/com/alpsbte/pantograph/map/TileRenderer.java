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
	 * What a source has for one square of the map.
	 *
	 * @param texture     its tile there, or one further up; null if it has nothing (yet)
	 * @param tile        which tile that is
	 * @param transparent whether what is below shows through
	 * @param loading     whether the source's own tile is still to come
	 */
	private record Piece(GpuTextureView texture, TileKey tile, boolean transparent, boolean loading) {
		static final Piece NOTHING = new Piece(null, null, true, false);
	}

	private TileRenderer() {}

	/**
	 * Draws the visible tiles of the layers. Where one has no imagery (outside its area, a missing tile, or
	 * transparent "no data" pixels), the ones below it show. Tiles of a lower layer are only requested there, not where
	 * it is covered or while the tile above is still loading. A layer's own sources don't wait for each other: they have its
	 * parts next to each other.
	 *
	 * @param ratio   screen pixels per GUI unit (the view works in screen pixels)
	 * @param originX GUI position of the view's top left corner
	 * @param layers  topmost first
	 * @return the sources to credit: those that put imagery on screen, or the topmost there while nothing is loaded yet
	 */
	public static List<TileSource> draw(GuiGraphicsExtractor graphics, double ratio, MapView view, float originX, float originY,
			List<MapLayer> layers) {
		if (layers.isEmpty()) {
			return List.of();
		}
		List<TileSource> sources = layers.stream().flatMap(layer -> layer.sources().stream()).toList();
		int count = sources.size();
		// Only of those that have imagery on screen.
		TileTextures[] tiles = new TileTextures[count];
		int maxZoom = sources.stream().mapToInt(TileSource::maxZoom).max().getAsInt();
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
				// Down to the first one that covers what is below it, then drawn from there up.
				int depth = 0;
				boolean request = true;
				boolean covered = false;
				for (MapLayer layer : layers) {
					int below = depth + layer.sources().size();
					boolean loading = false;
					while (depth < below && !covered) {
						Piece piece = Piece.NOTHING;
						if (sources.get(depth).covers(square)) {
							if (tiles[depth] == null) {
								tiles[depth] = Pantograph.tiles(sources.get(depth));
								tiles[depth].beginFrame();
							}
							piece = pieceOf(tiles[depth], square, request);
						}
						pieces[depth++] = piece;
						covered = !piece.transparent();
						loading |= piece.loading();
					}
					if (covered) {
						break;
					}
					request &= !loading;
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
		Pantograph.closeIdleTiles();
		List<TileSource> credited = IntStream.range(0, count).filter(i -> shown[i]).mapToObj(sources::get).toList();
		return !credited.isEmpty() ? credited
				: IntStream.range(0, count).filter(i -> tiles[i] != null).limit(1).mapToObj(sources::get).toList();
	}

	/** The credits of sources, each once: {@link TileSource#attribution} or {@link TileSource#shortAttribution}. */
	public static List<String> credits(List<TileSource> sources, Function<TileSource, String> credit) {
		return sources.stream().map(credit).filter(text -> !text.isBlank()).distinct().toList();
	}

	/**
	 * What a source has for a square it covers: its tile, or the deepest one there is if the square is deeper than the source goes.
	 *
	 * <p>Where the server has no tile this deep (it answered "not found"), the source's nearest tile further up stands
	 * in, scaled up: national orthophotos often have their deepest zoom only in some cities. Outside the imagery that
	 * tile is "no data" too, so what is below still shows there.
	 *
	 * @param request whether to ask for tiles that aren't loaded
	 */
	private static Piece pieceOf(TileTextures tiles, TileKey square, boolean request) {
		TileSource source = tiles.source();
		TileKey own = square.ancestor(Math.max(0, square.z() - source.maxZoom()));
		if (!request) {
			return loadedPiece(tiles, own, false);
		}
		for (int levels = 0; levels <= Math.min(own.z() - source.minZoom(), MAX_STAND_IN_LEVELS); levels++) {
			TileKey tile = own.ancestor(levels);
			GpuTextureView texture = tiles.get(tile);
			if (texture != null) {
				return new Piece(texture, tile, tiles.isTransparent(tile), false);
			}
			if (tiles.isLoading(tile)) {
				// The one right above a tile that isn't there usually is; further up, the source more likely has nothing here.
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
