package com.alpsbte.pantograph.projection;

import java.util.Locale;

/** A WGS84 position in degrees. */
public record GeoPos(double lat, double lon) {

	/** "lat, lon" with 7 decimals (about 1 cm), the format /tpll accepts. */
	public String format() {
		return String.format(Locale.ROOT, "%.7f, %.7f", this.lat, this.lon);
	}
}
