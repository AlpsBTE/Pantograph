package com.alpsbte.pantograph.projection;

/**
 * Thrown when a point lies outside the projected area (the ocean gaps between the projection's
 * triangles, or coordinates out of the longitude/latitude range). Shared stackless instance, since
 * it is thrown on every frame for positions far outside the map.
 */
public final class OutOfProjectionBoundsException extends Exception {

	private static final OutOfProjectionBoundsException INSTANCE = new OutOfProjectionBoundsException();

	private OutOfProjectionBoundsException() {
		super(null, null, false, false);
	}

	public static OutOfProjectionBoundsException get() {
		return INSTANCE;
	}

	/** Throws if {@code |longitude| > 180} or {@code |latitude| > 90}. */
	public static void checkLongitudeLatitudeInRange(double longitude, double latitude) throws OutOfProjectionBoundsException {
		if (!(Math.abs(longitude) <= 180) || !(Math.abs(latitude) <= 90)) {
			throw INSTANCE;
		}
	}
}
