package com.alpsbte.pantograph.selection;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.alpsbte.pantograph.protocol.Message;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The preview while a point is dragged, and which point counts as the last one added. */
class WorldEditSelectionTest {

	@Test
	void draggingAPolygonCornerMovesOnlyThatCorner() {
		Message.Selection polygon = new Message.Selection("Terra1", Message.Shape.POLYGON, 60, 70, List.of(
				new Message.SelectionPoint(true, 0, 60, 0), new Message.SelectionPoint(false, 10, 60, 0),
				new Message.SelectionPoint(false, 10, 60, 10)), 0, 0, 0, 0);
		Message.Selection moved = WorldEditSelection.moved(polygon,
				new WorldEditSelection.Move(1, polygon.points().get(1), 20, -5));
		assertEquals(new Message.SelectionPoint(false, 20, 60, -5), moved.points().get(1));
		assertEquals(polygon.points().get(0), moved.points().get(0));
		assertEquals(polygon.points().get(2), moved.points().get(2));
	}

	@Test
	void roundShapesMoveWithTheirCentre() {
		Message.Selection cylinder = new Message.Selection("Terra1", Message.Shape.CYLINDER, 0, 10,
				List.of(new Message.SelectionPoint(true, 5, 0, 5)), 5.5, 5.5, 8.5, 4.5);
		Message.Selection moved = WorldEditSelection.moved(cylinder, new WorldEditSelection.Move(0, cylinder.points().get(0), 15, 0));
		assertEquals(15.5, moved.centerX());
		assertEquals(0.5, moved.centerZ());
		assertEquals(8.5, moved.radiusX(), "same size");
	}

	private static Message.Selection cuboid(Message.SelectionPoint... points) {
		return new Message.Selection("Terra1", Message.Shape.CUBOID, 0, 0, List.of(points), 0, 0, 0, 0);
	}

	private static Message.Selection polygon(int minY, int... xz) {
		List<Message.SelectionPoint> points = new ArrayList<>();
		for (int i = 0; i < xz.length; i += 2) {
			points.add(new Message.SelectionPoint(i == 0, xz[i], minY, xz[i + 1]));
		}
		return new Message.Selection("Terra1", Message.Shape.POLYGON, minY, minY + 10, points, 0, 0, 0, 0);
	}

	@Test
	void theCuboidCornerSetLastIsTheLastAdded() {
		Message.SelectionPoint pos1 = new Message.SelectionPoint(true, 0, 60, 0);
		Message.SelectionPoint pos2 = new Message.SelectionPoint(false, 10, 60, 10);
		Message.SelectionPoint newPos1 = new Message.SelectionPoint(true, -5, 60, 0);
		assertEquals(0, WorldEditSelection.changedPoint(cuboid(pos1, pos2), cuboid(newPos1, pos2), -1));
		assertEquals(1, WorldEditSelection.changedPoint(cuboid(pos1), cuboid(pos1, pos2), -1));
		// pos2 first, then pos1: pos1 is the new one, though it comes first.
		assertEquals(0, WorldEditSelection.changedPoint(cuboid(pos2), cuboid(pos1, pos2), -1));
		assertEquals(0, WorldEditSelection.changedPoint(cuboid(pos1, pos2), cuboid(pos1, pos2), 0), "unchanged: still pos1");
	}

	@Test
	void aNewPolygonCornerIsTheLastAddedEvenIfItLowersTheFloor() {
		assertEquals(2, WorldEditSelection.changedPoint(polygon(60, 0, 0, 10, 0), polygon(55, 0, 0, 10, 0, 10, 10), -1));
	}

	@Test
	void unknownWhenTheWholeSelectionIsNewOrAPointWasRemoved() {
		assertEquals(-1, WorldEditSelection.changedPoint(Message.Selection.NONE, polygon(60, 0, 0, 10, 0), -1),
				"just subscribed: the last point in WorldEdit's order counts");
		assertEquals(-1, WorldEditSelection.changedPoint(polygon(60, 0, 0), polygon(60, 5, 5, 10, 0), 0), "two new points");
		assertEquals(-1, WorldEditSelection.changedPoint(polygon(60, 0, 0, 10, 0, 10, 10), polygon(60, 0, 0, 10, 0), 2));
	}
}
