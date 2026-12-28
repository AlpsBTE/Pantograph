package com.alpsbte.pantograph.tiles;

/** The Web Mercator projection of the map's tiles: 0 to 1 across the world, from the north west. */
public final class Mercator {

	public static final double MAX_LATITUDE = 85.0511287798066;
	/** The width of the world in EPSG:3857, in its metres. */
	public static final double WORLD_METRES = 2 * Math.PI * 6_378_137;

	private Mercator() {}

	/** x of a longitude. */
	public static double x(double lon) {
		return (lon + 180) / 360;
	}

	/** y of a latitude, clamped to the map's latitudes. */
	public static double y(double lat) {
		double phi = Math.toRadians(Math.clamp(lat, -MAX_LATITUDE, MAX_LATITUDE));
		return (1 - Math.log(Math.tan(phi) + 1 / Math.cos(phi)) / Math.PI) / 2;
	}

	public static double longitudeOf(double x) {
		return x * 360 - 180;
	}

	public static double latitudeOf(double y) {
		return Math.toDegrees(Math.atan(Math.sinh(Math.PI * (1 - 2 * y))));
	}
}
