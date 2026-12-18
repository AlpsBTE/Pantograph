package com.alpsbte.pantograph.tiles;

/** An XYZ (slippy map) tile: zoom, column, row. */
public record TileKey(int z, int x, int y) {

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
