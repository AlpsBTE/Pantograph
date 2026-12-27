package com.alpsbte.pantograph.tiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class OutlineTest {

	/** At zoom 1 the tile east of Greenwich and north of the equator is 180° wide: a box over its west half, with a hole. */
	private static final Outline BOX = new Outline(new double[][][] {
			{{0, -10}, {90, -10}, {90, 85.06}, {0, 85.06}},
			{{22.5, 66.6}, {67.5, 66.6}, {67.5, 79.2}, {22.5, 79.2}}});
	private static final TileKey NORTH_EAST = new TileKey(1, 1, 0);

	@Test
	void touchesAndContains() {
		assertTrue(BOX.touches(NORTH_EAST));
		assertFalse(BOX.contains(NORTH_EAST));
		assertFalse(BOX.touches(new TileKey(2, 3, 1)), "its east half");
		assertTrue(BOX.contains(new TileKey(3, 4, 3)), "north of the equator, below the hole");
		assertFalse(BOX.touches(new TileKey(5, 19, 5)), "in the hole");
	}

	@Test
	void cut() {
		boolean[][] kept = new boolean[8][8];
		for (boolean[] row : kept) {
			java.util.Arrays.fill(row, true);
		}
		BOX.cut(NORTH_EAST, 8, 8, (x, y) -> kept[y][x] = false);
		StringBuilder picture = new StringBuilder();
		for (boolean[] row : kept) {
			for (boolean pixel : row) {
				picture.append(pixel ? '#' : '.');
			}
			picture.append('\n');
		}
		assertEquals("""
				####....
				####....
				#..#....
				#..#....
				####....
				####....
				####....
				####....
				""", picture.toString());
	}

	@Test
	void whatIsInsideStays() {
		BOX.cut(new TileKey(3, 4, 3), 8, 8, (x, y) -> {
			throw new AssertionError("erased " + x + ", " + y);
		});
	}
}
