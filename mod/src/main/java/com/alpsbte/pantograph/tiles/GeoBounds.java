package com.alpsbte.pantograph.tiles;

import com.alpsbte.pantograph.projection.GeoPos;

/** A latitude/longitude rectangle (not crossing the antimeridian), in degrees. */
public record GeoBounds(double minLat, double minLon, double maxLat, double maxLon) {

	/** Of latitude. */
	private static final double KM_PER_DEGREE = 111.2;

	/** Whether the two rectangles overlap. */
	public boolean intersects(GeoBounds other) {
		return this.minLat < other.maxLat && other.minLat < this.maxLat && this.minLon < other.maxLon && other.minLon < this.maxLon;
	}

	public boolean contains(GeoPos pos) {
		return this.minLat <= pos.lat() && pos.lat() <= this.maxLat && this.minLon <= pos.lon() && pos.lon() <= this.maxLon;
	}

	/** How far a place is from the rectangle, in km; 0 inside. */
	public double distance(GeoPos pos) {
		double lat = Math.max(0, Math.max(this.minLat - pos.lat(), pos.lat() - this.maxLat));
		double lon = Math.max(0, Math.max(this.minLon - pos.lon(), pos.lon() - this.maxLon));
		return Math.hypot(lat, lon * Math.cos(Math.toRadians(pos.lat()))) * KM_PER_DEGREE;
	}

	/** The rectangle with a margin around it. */
	public GeoBounds grown(double km) {
		double lat = km / KM_PER_DEGREE;
		double lon = lat / Math.max(0.05, Math.cos(Math.toRadians((this.minLat + this.maxLat) / 2)));
		return new GeoBounds(this.minLat - lat, this.minLon - lon, this.maxLat + lat, this.maxLon + lon);
	}

	/** The area covered by a Web Mercator tile. */
	public static GeoBounds ofTile(TileKey key) {
		double n = TileKey.tilesPerSide(key.z());
		return new GeoBounds(Mercator.latitudeOf((key.y() + 1) / n), Mercator.longitudeOf(key.x() / n),
				Mercator.latitudeOf(key.y() / n), Mercator.longitudeOf((key.x() + 1) / n));
	}
}
