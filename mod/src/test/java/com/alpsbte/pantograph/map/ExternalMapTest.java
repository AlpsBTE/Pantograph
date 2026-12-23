package com.alpsbte.pantograph.map;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.alpsbte.pantograph.projection.GeoPos;
import java.util.Locale;
import org.junit.jupiter.api.Test;

class ExternalMapTest {

	private static final GeoPos STEPHANSDOM = new GeoPos(48.2085, 16.3731);

	@Test
	void pagesForASpot() {
		assertEquals("https://www.google.com/maps/search/?api=1&query=48.2085000,16.3731000",
				ExternalMap.GOOGLE_MAPS.uri(STEPHANSDOM).toString());
		assertEquals("https://earth.google.com/web/search/48.2085000,16.3731000",
				ExternalMap.GOOGLE_EARTH.uri(STEPHANSDOM).toString());
		assertEquals("https://maps.apple.com/?ll=48.2085000,16.3731000&q=48.2085000,16.3731000",
				ExternalMap.APPLE_MAPS.uri(STEPHANSDOM).toString());
	}

	@Test
	void southWestAndDecimalCommaLocales() {
		Locale before = Locale.getDefault();
		Locale.setDefault(Locale.GERMANY);
		try {
			assertEquals("https://earth.google.com/web/search/-33.8567844,-151.2152967",
					ExternalMap.GOOGLE_EARTH.uri(new GeoPos(-33.8567844, -151.2152967)).toString());
		} finally {
			Locale.setDefault(before);
		}
	}
}
