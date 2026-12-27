package com.alpsbte.pantograph.tiles;

import com.alpsbte.pantograph.projection.GeoPos;

/** An XYZ (slippy map) tile: zoom, column, row. */
public record TileKey(int z, int x, int y) {

	/** The tile a place is in. */
	public static TileKey at(GeoPos pos, int zoom) {
		int perSide = tilesPerSide(zoom);
		return new TileKey(zoom, Math.clamp((int) (Mercator.x(pos.lon()) * perSide), 0, perSide - 1),
				Math.clamp((int) (Mercator.y(pos.lat()) * perSide), 0, perSide - 1));
	}

	/** The tile at {@code levels} zoom levels less that contains this one. */
	public TileKey ancestor(int levels) {
		return new TileKey(this.z - levels, this.x >> levels, this.y >> levels);
	}

	/** Tiles per side at this zoom. */
	public static int tilesPerSide(int z) {
		return 1 << z;
	}

	@Override
	public String toString() {
		return this.z + "/" + this.x + "/" + this.y;
	}
}
