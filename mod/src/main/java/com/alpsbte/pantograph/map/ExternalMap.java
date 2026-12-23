package com.alpsbte.pantograph.map;

import com.alpsbte.pantograph.projection.GeoPos;
import java.net.URI;
import java.util.Locale;

/** Map sites a spot can be opened in, from the map's right-click menu. */
public enum ExternalMap {

	/** Google's Maps URLs: a pin at the spot. */
	GOOGLE_MAPS("https://www.google.com/maps/search/?api=1&query=%1$s,%2$s"),
	/** Google Earth on the web, flying to a pin at the spot. */
	GOOGLE_EARTH("https://earth.google.com/web/search/%1$s,%2$s"),
	/** Apple Maps on the web (or the app, where one is installed): a pin at the spot. */
	APPLE_MAPS("https://maps.apple.com/?ll=%1$s,%2$s&q=%1$s,%2$s");

	private final String template;

	ExternalMap(String template) {
		this.template = template;
	}

	/** {@code pantograph.menu.open_in.<name in lower case>}: the site's name. */
	public String translationKey() {
		return "pantograph.menu.open_in." + this.name().toLowerCase(Locale.ROOT);
	}

	/** The site's page for the spot, with 7 decimals (about 1 cm). */
	public URI uri(GeoPos pos) {
		String lat = String.format(Locale.ROOT, "%.7f", pos.lat());
		String lon = String.format(Locale.ROOT, "%.7f", pos.lon());
		return URI.create(String.format(Locale.ROOT, this.template, lat, lon));
	}
}
