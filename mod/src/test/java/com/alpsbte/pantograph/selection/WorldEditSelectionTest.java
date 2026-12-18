package com.alpsbte.pantograph.selection;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.alpsbte.pantograph.protocol.Message;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The preview while a point is dragged: what the map shows before the server has moved it. */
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
}
