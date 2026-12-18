package com.alpsbte.pantograph.selection;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alpsbte.pantograph.protocol.Message;
import java.util.List;
import org.junit.jupiter.api.Test;

class SelectionGeometryTest {

	private static Message.Selection selection(Message.Shape shape, int... xz) {
		List<Message.SelectionPoint> points = new java.util.ArrayList<>();
		for (int i = 0; i < xz.length; i += 2) {
			points.add(new Message.SelectionPoint(i == 0, xz[i], 64, xz[i + 1]));
		}
		return new Message.Selection("Terra1", shape, 64, 64, points, 0, 0, 0, 0);
	}

	@Test
	void cuboidCoversBothCornerBlocks() {
		SelectionGeometry.Outline outline = SelectionGeometry.outline(selection(Message.Shape.CUBOID, 10, 5, 2, 8));
		assertTrue(outline.closed());
		assertEquals(4, outline.points().size(), "short edges stay whole");
		assertArrayEquals(new double[] {2, 5}, outline.points().get(0));
		assertArrayEquals(new double[] {11, 5}, outline.points().get(1));
		assertArrayEquals(new double[] {11, 9}, outline.points().get(2));
		assertArrayEquals(new double[] {2, 9}, outline.points().get(3));

		// Only pos1 so far: its own block.
		SelectionGeometry.Outline one = SelectionGeometry.outline(selection(Message.Shape.CUBOID, 3, 4));
		assertArrayEquals(new double[] {4, 5}, one.points().get(2));
	}

	@Test
	void longEdgesAreSplit() {
		SelectionGeometry.Outline outline = SelectionGeometry.outline(selection(Message.Shape.CUBOID, 0, 0, 999, 0));
		// 1000 blocks long: 8 pieces of 125; the 1-block edges stay whole.
		assertEquals(8 + 1 + 8 + 1, outline.points().size());
		SelectionGeometry.Outline huge = SelectionGeometry.outline(selection(Message.Shape.CUBOID, 0, 0, 99_999, 0));
		assertEquals(2 * SelectionGeometry.MAX_PIECES_PER_EDGE + 2, huge.points().size());
	}

	@Test
	void polygonsGoThroughEveryCornerInOrder() {
		SelectionGeometry.Outline poly = SelectionGeometry.outline(selection(Message.Shape.POLYGON, 0, 0, 10, 0, 10, 10, 0, 10, -5, 5));
		assertTrue(poly.closed());
		assertEquals(5, poly.points().size());
		assertArrayEquals(new double[] {-4.5, 5.5}, poly.points().get(4), "block centres");

		SelectionGeometry.Outline line = SelectionGeometry.outline(selection(Message.Shape.POLYGON, 0, 0, 10, 0));
		assertFalse(line.closed());
		assertEquals(2, line.points().size());
		assertTrue(SelectionGeometry.outline(selection(Message.Shape.POLYGON, 0, 0)).points().isEmpty());
	}

	@Test
	void convexSelectionsShowTheirHull() {
		// A square with a point inside and one on an edge.
		SelectionGeometry.Outline hull = SelectionGeometry.outline(selection(Message.Shape.CONVEX, 0, 0, 5, 5, 10, 0, 10, 10, 0, 10, 5, 0));
		assertTrue(hull.closed());
		assertEquals(4, hull.points().size());
	}

	@Test
	void ellipses() {
		SelectionGeometry.Outline ellipse = SelectionGeometry.outline(
				new Message.Selection("Terra1", Message.Shape.CYLINDER, 0, 10, List.of(new Message.SelectionPoint(true, 5, 0, 5)),
						5.5, 5.5, 8.5, 4.5));
		assertEquals(SelectionGeometry.ELLIPSE_POINTS, ellipse.points().size());
		assertArrayEquals(new double[] {14, 5.5}, ellipse.points().get(0), 1e-9);
		assertArrayEquals(new double[] {5.5, 10}, ellipse.points().get(SelectionGeometry.ELLIPSE_POINTS / 4), 1e-9);
	}

	@Test
	void segmentClipping() {
		assertArrayEquals(new float[] {0, 5, 10, 5}, SelectionOverlay.clipSegment(-10, 5, 20, 5, 0, 0, 10, 10), 1e-5f);
		assertEquals(null, SelectionOverlay.clipSegment(-10, -5, 20, -5, 0, 0, 10, 10));
		assertArrayEquals(new float[] {2, 2, 3, 3}, SelectionOverlay.clipSegment(2, 2, 3, 3, 0, 0, 10, 10), 1e-5f);
	}
}
