package com.alpsbte.pantograph.map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alpsbte.pantograph.projection.GeoPos;
import com.alpsbte.pantograph.tiles.Mercator;
import org.junit.jupiter.api.Test;

class MapViewTest {

	private static final GeoPos VIENNA = new GeoPos(48.2082, 16.3738);

	private static MapView view(double zoom) {
		MapView view = new MapView(zoom, 0, 21);
		view.setViewport(1920, 1080);
		view.setCenter(VIENNA);
		return view;
	}

	@Test
	void centerIsInTheMiddleOfTheScreen() {
		MapView view = view(16);
		double[] xy = view.toScreen(VIENNA);
		assertEquals(960, xy[0], 1e-6);
		assertEquals(540, xy[1], 1e-6);
	}

	@Test
	void screenRoundTrip() {
		MapView view = view(14.3);
		GeoPos pos = view.fromScreen(123.5, 987.25);
		double[] xy = view.toScreen(pos);
		assertEquals(123.5, xy[0], 1e-6);
		assertEquals(987.25, xy[1], 1e-6);
	}

	@Test
	void zoomAroundKeepsTheAnchorInPlace() {
		MapView view = view(12);
		GeoPos anchor = view.fromScreen(300, 200);
		view.zoomAround(300, 200, 1.75);
		assertEquals(13.75, view.zoom(), 1e-9);
		double[] xy = view.toScreen(anchor);
		assertEquals(300, xy[0], 1e-6);
		assertEquals(200, xy[1], 1e-6);
	}

	@Test
	void panMovesContentWithTheDrag() {
		MapView view = view(15);
		view.pan(100, -50);
		double[] xy = view.toScreen(VIENNA);
		assertEquals(1060, xy[0], 1e-6);
		assertEquals(490, xy[1], 1e-6);
	}

	/** Stephansplatz at zoom 16 is in OSM tile 35748/22724. */
	@Test
	void layoutCoversTheViewportWithTheRightTiles() {
		MapView view = view(16);
		MapView.TileLayout layout = view.layout(16);
		assertEquals(256, layout.tileSize(), 1e-9);
		assertTrue(layout.originX() <= 0 && layout.originX() > -256);
		assertTrue(layout.originY() <= 0 && layout.originY() > -256);
		assertTrue(layout.originX() + layout.columns() * layout.tileSize() >= 1920);
		assertTrue(layout.originY() + layout.rows() * layout.tileSize() >= 1080);

		// The tile under the screen center.
		int col = layout.firstX() + (int) Math.floor((960 - layout.originX()) / layout.tileSize());
		int row = layout.firstY() + (int) Math.floor((540 - layout.originY()) / layout.tileSize());
		assertEquals(35748, col);
		assertEquals(22724, row);
	}

	@Test
	void fractionalZoomScalesTiles() {
		MapView view = view(16.5);
		assertEquals(17, view.tileZoom(19));
		assertEquals(256 * Math.pow(2, -0.5), view.layout(17).tileSize(), 1e-9);
		assertEquals(15, view.tileZoom(15));
	}

	@Test
	void wrapsAroundTheAntimeridian() {
		MapView view = new MapView(5, 0, 21);
		view.setViewport(800, 600);
		view.setCenter(new GeoPos(-17, 179.5));
		double[] east = view.toScreen(new GeoPos(-17, -179.5));
		assertTrue(east[0] > 400, "a point just across the antimeridian is to the right");
		assertEquals(-179.5, view.fromScreen(east[0], east[1]).lon(), 1e-6);
	}

	@Test
	void latitudeIsClampedToMercatorLimit() {
		MapView view = new MapView(2, 0, 21);
		view.setViewport(800, 600);
		view.setCenter(new GeoPos(89.9, 0));
		assertEquals(Mercator.MAX_LATITUDE, view.center().lat(), 1e-6);
	}
}
