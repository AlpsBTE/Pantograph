package com.alpsbte.pantograph.tiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alpsbte.pantograph.projection.GeoPos;
import java.util.Locale;
import org.junit.jupiter.api.Test;

class CountriesTest {

	@Test
	void whereAPlaceIs() {
		assertEquals("AT", Countries.nearest(new GeoPos(48.2082, 16.3738), 10), "Vienna");
		assertEquals("LI", Countries.nearest(new GeoPos(47.141, 9.522), 10), "Vaduz, a kilometre from Switzerland");
		assertEquals("AT", Countries.nearest(new GeoPos(47.237, 9.6), 10), "Feldkirch");
		assertEquals("CH", Countries.nearest(new GeoPos(47.21, 9.488), 10), "Haag, over the Rhine from Liechtenstein");
		assertEquals("LI", Countries.nearest(new GeoPos(47.214, 9.56), 10), "Schaanwald, at the Austrian border");
		assertEquals("AT", Countries.nearest(new GeoPos(47.27, 9.54), 10), "Bangs, where all three meet");
		assertEquals("CH", Countries.nearest(new GeoPos(46.204, 6.143), 10), "Geneva, almost surrounded by France");
		assertEquals("JP", Countries.nearest(new GeoPos(35.68, 139.76), 10), "Tokyo");
		assertEquals("US", Countries.nearest(new GeoPos(21.307, -157.858), 10), "Honolulu, on the coast");
		assertEquals("FJ", Countries.nearest(new GeoPos(-16.6, -179.99), 60), "across the 180th meridian");
		assertEquals("FR", Countries.nearest(new GeoPos(-20.8789, 55.4481), 10), "Réunion");
		assertNull(Countries.nearest(new GeoPos(0, -20), 10), "the Atlantic");
		assertNull(Countries.nearest(new GeoPos(19.427026799880096, -67.6531968244479), 10), "the Caribbean");
	}

	@Test
	void distances() {
		GeoPos vienna = new GeoPos(48.2082, 16.3738);
		assertEquals(0, Countries.distance("AT", vienna));
		assertEquals(40, Countries.distance("SK", vienna), 5);
		assertEquals(9000, Countries.distance("JP", vienna), 2500, "far away only roughly");
		// Across the 180th meridian, not around the world.
		assertTrue(Countries.distance("FJ", new GeoPos(-16.5, -179)) < 200);
	}

	@Test
	void areas() {
		assertTrue(Countries.touches("CH", new GeoBounds(46, 8, 47, 9)));
		assertTrue(Countries.touches("CH", new GeoBounds(40, 0, 50, 20)), "all of it");
		assertFalse(Countries.touches("CH", new GeoBounds(48.1, 16.2, 48.3, 16.5)), "Vienna");
	}

	@Test
	void names() {
		assertEquals("Österreich", Countries.name("AT", Locale.GERMANY));
		assertEquals("Austria", Countries.name("AT", Locale.ENGLISH));
		assertTrue(Countries.exists("LI"));
		assertFalse(Countries.exists("UK"));
	}
}
