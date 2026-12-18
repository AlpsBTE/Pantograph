package com.alpsbte.pantograph.location;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alpsbte.pantograph.projection.BteProjection;
import com.alpsbte.pantograph.projection.GeoPos;
import com.alpsbte.pantograph.projection.ProjectionSettings;
import org.junit.jupiter.api.Test;

class PlayerLocatorTest {

	private static final BteProjection PROJECTION = new BteProjection(ProjectionSettings.DEFAULT);

	@Test
	void bearingBasics() {
		GeoPos origin = new GeoPos(0, 0);
		assertEquals(0, PlayerLocator.bearing(origin, new GeoPos(1, 0)), 1e-9);
		assertEquals(90, PlayerLocator.bearing(origin, new GeoPos(0, 1)), 1e-9);
		assertEquals(180, PlayerLocator.bearing(origin, new GeoPos(-1, 0)), 1e-9);
		assertEquals(270, PlayerLocator.bearing(origin, new GeoPos(0, -1)), 1e-9);
	}

	/** Facing towards a real-world point north of the player gives a heading of about 0. */
	@Test
	void headingFollowsTheProjection() throws Exception {
		GeoPos vienna = new GeoPos(48.2082, 16.3738);
		double[] here = PROJECTION.fromGeo(vienna);
		double[] north = PROJECTION.fromGeo(new GeoPos(48.2182, 16.3738));
		double dx = north[0] - here[0];
		double dz = north[1] - here[1];
		// Minecraft yaw for direction (dx, dz): yaw 0 = +Z, 90 = -X.
		float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));

		PlayerLocator.Fix fix = PlayerLocator.locate(PROJECTION, here[0], here[1], yaw).orElseThrow();
		assertEquals(vienna.lat(), fix.pos().lat(), 1e-6);
		assertEquals(vienna.lon(), fix.pos().lon(), 1e-6);
		double error = Math.abs(((fix.heading() + 180) % 360) - 180);
		assertTrue(error < 0.5, "heading " + fix.heading());
	}

	@Test
	void outsideTheProjectionIsEmpty() {
		assertTrue(PlayerLocator.locate(PROJECTION, 1e9, 1e9, 0).isEmpty());
	}

	@Test
	void addressNormalization() {
		assertEquals("play.example.net", ProjectionContext.normalizeAddress(" Play.Example.net:25565 "));
		assertEquals("localhost:25566", ProjectionContext.normalizeAddress("localhost:25566"));
	}
}
