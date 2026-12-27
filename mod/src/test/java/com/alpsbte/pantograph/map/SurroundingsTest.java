package com.alpsbte.pantograph.map;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.alpsbte.pantograph.projection.GeoPos;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class SurroundingsTest {

	private static final GeoPos VIENNA = new GeoPos(48.2082, 16.3738);
	private static final GeoPos TOKYO = new GeoPos(35.6812, 139.7671);

	/** Wherever the map was moved to. */
	@Test
	void goByThePlayer() {
		assertEquals(VIENNA, around(Optional.of(VIENNA)).place());
	}

	@Test
	void goByTheMapWithoutAPlayer() {
		GeoPos place = around(Optional.empty()).place();
		assertEquals(TOKYO.lat(), place.lat(), 1e-6);
		assertEquals(TOKYO.lon(), place.lon(), 1e-6);
	}

	private static Surroundings around(Optional<GeoPos> player) {
		MapView view = new MapView(16, 2, 20);
		view.setViewport(1000, 600);
		view.setCenter(TOKYO);
		Surroundings surroundings = new Surroundings();
		surroundings.update(view, player);
		return surroundings;
	}
}
