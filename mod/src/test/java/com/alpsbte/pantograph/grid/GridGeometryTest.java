package com.alpsbte.pantograph.grid;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alpsbte.pantograph.map.MapView;
import com.alpsbte.pantograph.projection.BteProjection;
import com.alpsbte.pantograph.projection.GeoPos;
import com.alpsbte.pantograph.projection.ProjectionSettings;
import org.junit.jupiter.api.Test;

class GridGeometryTest {

	private static final BteProjection PROJECTION = new BteProjection(ProjectionSettings.DEFAULT);

	private static MapView view(GeoPos center, double zoom) {
		MapView view = new MapView(zoom, 0, 24);
		view.setViewport(2560, 1440);
		view.setCenter(center);
		return view;
	}

	/** Largest distance between the transform and the exact projection, in view pixels, over the whole viewport. */
	private static double maxError(MapView view) throws Exception {
		GridGeometry grid = GridGeometry.at(view, PROJECTION).orElseThrow();
		double max = 0;
		for (double sx = 0; sx <= view.width(); sx += view.width() / 8) {
			for (double sy = 0; sy <= view.height(); sy += view.height() / 8) {
				double[] blocks = grid.toBlocks(sx, sy);
				double[] exact = GridGeometry.screen(view, PROJECTION, grid.originX() + blocks[0], grid.originZ() + blocks[1]);
				max = Math.max(max, Math.hypot(exact[0] - sx, exact[1] - sy));
			}
		}
		return max;
	}

	/**
	 * Chunk lines show from about 4 pixels per chunk on (zoom ~15 at these latitudes). Even at that
	 * zoom, over a 2560 px wide window, the transform is off by at most a pixel or two.
	 */
	@Test
	void transformIsCloseToExact() throws Exception {
		for (GeoPos place : new GeoPos[] {new GeoPos(48.2082, 16.3738), new GeoPos(46.0207, 7.7491), new GeoPos(64.1466, -21.9426)}) {
			assertTrue(maxError(view(place, 15)) < 2.5, "zoom 15 at " + place.format() + ": " + maxError(view(place, 15)));
			assertTrue(maxError(view(place, 18)) < 0.5, "zoom 18 at " + place.format() + ": " + maxError(view(place, 18)));
		}
	}

	@Test
	void originIsAChunkCornerNearTheCenter() throws Exception {
		MapView view = view(new GeoPos(48.2082, 16.3738), 18);
		GridGeometry grid = GridGeometry.at(view, PROJECTION).orElseThrow();
		assertEquals(0, Math.floorMod(grid.originX(), 16));
		assertEquals(0, Math.floorMod(grid.originZ(), 16));
		double[] center = grid.toScreen(8, 8);
		assertTrue(Math.hypot(center[0] - 1280, center[1] - 720) < 16 * grid.pixelsPerBlock(), "origin chunk is at the center");
	}

	/** Conformal: blocks are square on the map, just turned. */
	@Test
	void blocksAreSquare() {
		GridGeometry grid = GridGeometry.at(view(new GeoPos(46.0207, 7.7491), 19), PROJECTION).orElseThrow();
		double ex = Math.hypot(grid.exX(), grid.exY());
		double ez = Math.hypot(grid.ezX(), grid.ezY());
		assertEquals(ex, ez, ex * 0.002);
		assertEquals(0, grid.exX() * grid.ezX() + grid.exY() * grid.ezY(), ex * ez * 0.002, "axes at right angles");
	}

	@Test
	void inverseRoundTrips() {
		GridGeometry grid = GridGeometry.at(view(new GeoPos(48.2082, 16.3738), 17), PROJECTION).orElseThrow();
		double[] screen = grid.toScreen(37.5, -12.25);
		double[] blocks = grid.toBlocks(screen[0], screen[1]);
		assertEquals(37.5, blocks[0], 1e-9);
		assertEquals(-12.25, blocks[1], 1e-9);
	}
}
