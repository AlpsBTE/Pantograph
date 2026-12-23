package com.alpsbte.pantograph.selection;

import com.alpsbte.pantograph.location.ProjectionContext;
import com.alpsbte.pantograph.projection.BteProjection;
import com.alpsbte.pantograph.projection.GeoPos;
import com.alpsbte.pantograph.protocol.Message;
import net.buildtheearth.terracore.geo.projection.OutOfProjectionBoundsException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The player's WorldEdit selection, as the server plugin last sent it, placed on the earth. Render thread only.
 */
public final class WorldEditSelection {

	/**
	 * A position of the selection: pos1 or a pos2.
	 *
	 * @param index the point's index in the selection's points
	 */
	public record Marker(int index, Message.SelectionPoint point, GeoPos pos) {}

	/**
	 * A point being moved: dragged on the map, then waiting for the server. Shown at its new block meanwhile.
	 *
	 * @param from the point as the server last sent it
	 */
	public record Move(int index, Message.SelectionPoint from, int toX, int toZ) {

		public boolean moved() {
			return this.toX != this.from.x() || this.toZ != this.from.z();
		}
	}

	/**
	 * The selection ready to draw.
	 *
	 * @param outline the outline's corners in lat/lon; empty if there is nothing to outline
	 * @param closed  whether the outline is an area (else a line)
	 */
	public record Placed(Message.Selection selection, List<GeoPos> outline, boolean closed, List<Marker> markers) {

		/** Whether it's in another world than the player (a linked world above or below). */
		public boolean inOtherWorld() {
			String world = ProjectionContext.world();
			return world != null && !world.equals(this.selection.world());
		}
	}

	private static final long PENDING_MOVE_MILLIS = 15_000;

	private static Message.Selection current = Message.Selection.NONE;
	private static Move move = null;
	/** When the server was asked to make the move; 0 while it's still being dragged. */
	private static long moveSentAt = 0;
	private static Placed placed = null;
	private static BteProjection placedWith = null;

	private WorldEditSelection() {}

	/** A new selection from the server. Ends a move waiting for it; a selection changed under a drag cancels the drag. */
	public static void update(Message.Selection selection) {
		current = selection;
		move = null;
		placed = null;
	}

	/** Starts dragging a point. */
	public static void startDrag(Marker marker) {
		move = new Move(marker.index(), marker.point(), marker.point().x(), marker.point().z());
		moveSentAt = 0;
		placed = null;
	}

	/**
	 * Drags the point to a block (shown there; nothing is sent yet).
	 *
	 * @return false if there's no drag anymore (e.g. the selection changed meanwhile)
	 */
	public static boolean dragTo(int toX, int toZ) {
		if (!dragging()) {
			return false;
		}
		if (move.index() >= current.points().size() || !current.points().get(move.index()).equals(move.from())) {
			cancelMove();
			return false;
		}
		if (toX != move.toX() || toZ != move.toZ()) {
			move = new Move(move.index(), move.from(), toX, toZ);
			placed = null;
		}
		return true;
	}

	/** Whether a point is being dragged. */
	public static boolean dragging() {
		return move != null && moveSentAt == 0;
	}

	/** The point being dragged, or null. */
	public static Move drag() {
		return dragging() ? move : null;
	}

	/** The drag ended and was sent: keep showing the point there until the server answers. */
	public static void moveSent() {
		if (move != null) {
			moveSentAt = System.currentTimeMillis();
		}
	}

	/** Back to the selection as the server sent it (a cancelled drag, or the server refused the move). */
	public static void cancelMove() {
		if (move != null) {
			move = null;
			placed = null;
		}
	}

	public static void clear() {
		update(Message.Selection.NONE);
	}

	public static Message.Selection current() {
		return current;
	}

	/** The selection on the earth, or null if there is none. Recomputed only when it or the projection changes. */
	public static Placed placed() {
		if (current.empty() || !ProjectionContext.available()) {
			return null;
		}
		if (move != null && moveSentAt != 0 && System.currentTimeMillis() - moveSentAt > PENDING_MOVE_MILLIS) {
			cancelMove(); // no answer
		}
		BteProjection projection = ProjectionContext.projection();
		if (placed == null || !Objects.equals(placedWith, projection)) {
			placed = place(move == null ? current : moved(current, move), projection);
			placedWith = projection;
		}
		return placed;
	}

	/** The selection with one point moved, as the server will most likely make it (without the new height). */
	static Message.Selection moved(Message.Selection selection, Move move) {
		List<Message.SelectionPoint> points = new ArrayList<>(selection.points());
		Message.SelectionPoint from = move.from();
		points.set(move.index(), new Message.SelectionPoint(from.primary(), move.toX(), from.y(), move.toZ()));
		double dx = move.toX() - from.x();
		double dz = move.toZ() - from.z();
		boolean round = selection.shape() == Message.Shape.ELLIPSOID || selection.shape() == Message.Shape.CYLINDER;
		// Round shapes move as a whole with their centre.
		return new Message.Selection(selection.world(), selection.shape(), selection.minY(), selection.maxY(), points,
				round ? selection.centerX() + dx : selection.centerX(), round ? selection.centerZ() + dz : selection.centerZ(),
				selection.radiusX(), selection.radiusZ());
	}

	private static Placed place(Message.Selection selection, BteProjection projection) {
		SelectionGeometry.Outline outline = SelectionGeometry.outline(selection);
		List<GeoPos> geo = new ArrayList<>(outline.points().size());
		for (double[] xz : outline.points()) {
			GeoPos pos = toGeo(projection, xz[0], xz[1]);
			if (pos != null) {
				geo.add(pos);
			}
		}
		List<Marker> markers = new ArrayList<>(selection.points().size());
		// For a box without its own outline, the points are only its corners.
		if (selection.shape() != Message.Shape.BOX) {
			for (int i = 0; i < selection.points().size(); i++) {
				Message.SelectionPoint point = selection.points().get(i);
				GeoPos pos = toGeo(projection, point.x() + 0.5, point.z() + 0.5);
				if (pos != null) {
					markers.add(new Marker(i, point, pos));
				}
			}
		}
		return new Placed(selection, List.copyOf(geo), outline.closed() && geo.size() >= 3, List.copyOf(markers));
	}

	private static GeoPos toGeo(BteProjection projection, double x, double z) {
		try {
			return projection.toGeo(x, z);
		} catch (OutOfProjectionBoundsException e) {
			return null;
		}
	}
}
