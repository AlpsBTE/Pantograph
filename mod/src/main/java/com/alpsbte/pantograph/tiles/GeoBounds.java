package com.alpsbte.pantograph.tiles;

/** A latitude/longitude rectangle (not crossing the antimeridian), in degrees. */
public record GeoBounds(double minLat, double minLon, double maxLat, double maxLon) {

	/** Whether the two rectangles overlap. */
	public boolean intersects(GeoBounds other) {
		return this.minLat < other.maxLat && other.minLat < this.maxLat && this.minLon < other.maxLon && other.minLon < this.maxLon;
	}

	/** Whether {@code other} lies completely inside this rectangle. */
	public boolean contains(GeoBounds other) {
		return this.minLat <= other.minLat && other.maxLat <= this.maxLat && this.minLon <= other.minLon && other.maxLon <= this.maxLon;
	}

	/** The area covered by a Web Mercator tile. */
	public static GeoBounds ofTile(TileKey key) {
		double n = TileKey.tilesPerSide(key.z());
		double west = key.x() / n * 360 - 180;
		double east = (key.x() + 1) / n * 360 - 180;
		double north = Math.toDegrees(Math.atan(Math.sinh(Math.PI * (1 - 2 * key.y() / n))));
		double south = Math.toDegrees(Math.atan(Math.sinh(Math.PI * (1 - 2 * (key.y() + 1) / n))));
		return new GeoBounds(south, west, north, east);
	}
}
