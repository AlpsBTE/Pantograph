package com.alpsbte.pantograph.selection;

import com.alpsbte.pantograph.protocol.Message;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The outline of a WorldEdit selection seen from above, in Minecraft X/Z (continuous block coordinates: block x
 * spans x to x + 1). Pure math, no Minecraft classes.
 *
 * <p>Straight edges are split into pieces, because the BTE projection bends straight Minecraft lines a little: projected
 * piece by piece, long edges follow the curve.
 */
public final class SelectionGeometry {

	/**
	 * @param points X/Z pairs
	 * @param closed whether the last point connects back to the first (an area), or it's a line
	 */
	public record Outline(List<double[]> points, boolean closed) {

		static final Outline NONE = new Outline(List.of(), false);
	}

	/** Longest piece of an edge, in blocks. */
	static final double MAX_PIECE = 128;
	static final int MAX_PIECES_PER_EDGE = 32;
	static final int ELLIPSE_POINTS = 96;

	private SelectionGeometry() {}

	public static Outline outline(Message.Selection selection) {
		List<Message.SelectionPoint> points = selection.points();
		return switch (selection.shape()) {
			case CUBOID, BOX -> box(points);
			case POLYGON -> polygon(centres(points));
			case CONVEX -> polygon(hull(centres(points)));
			case ELLIPSOID, CYLINDER -> ellipse(selection.centerX(), selection.centerZ(), selection.radiusX(), selection.radiusZ());
			case NONE, UNKNOWN -> Outline.NONE;
		};
	}

	/** The blocks from one corner to the other, both included; a single corner is its own block. */
	private static Outline box(List<Message.SelectionPoint> points) {
		if (points.isEmpty()) {
			return Outline.NONE;
		}
		Message.SelectionPoint a = points.get(0);
		Message.SelectionPoint b = points.size() > 1 ? points.get(1) : a;
		double minX = Math.min(a.x(), b.x());
		double minZ = Math.min(a.z(), b.z());
		double maxX = Math.max(a.x(), b.x()) + 1;
		double maxZ = Math.max(a.z(), b.z()) + 1;
		return new Outline(split(List.of(new double[] {minX, minZ}, new double[] {maxX, minZ}, new double[] {maxX, maxZ},
				new double[] {minX, maxZ}), true), true);
	}

	/** Through the given points in order: an area from 3 points on, a line with 2. */
	private static Outline polygon(List<double[]> points) {
		if (points.size() < 2) {
			return Outline.NONE;
		}
		boolean closed = points.size() >= 3;
		return new Outline(split(points, closed), closed);
	}

	private static Outline ellipse(double centerX, double centerZ, double radiusX, double radiusZ) {
		if (!(radiusX > 0) || !(radiusZ > 0)) {
			return Outline.NONE;
		}
		List<double[]> points = new ArrayList<>(ELLIPSE_POINTS);
		for (int i = 0; i < ELLIPSE_POINTS; i++) {
			double angle = 2 * Math.PI * i / ELLIPSE_POINTS;
			points.add(new double[] {centerX + radiusX * Math.cos(angle), centerZ + radiusZ * Math.sin(angle)});
		}
		return new Outline(points, true);
	}

	private static List<double[]> centres(List<Message.SelectionPoint> points) {
		List<double[]> centres = new ArrayList<>(points.size());
		for (Message.SelectionPoint point : points) {
			centres.add(new double[] {point.x() + 0.5, point.z() + 0.5});
		}
		return centres;
	}

	/** Convex hull (Andrew's monotone chain), counter-clockwise, without duplicate or collinear points. */
	static List<double[]> hull(List<double[]> points) {
		List<double[]> sorted = new ArrayList<>(points);
		sorted.sort(Comparator.<double[]>comparingDouble(p -> p[0]).thenComparingDouble(p -> p[1]));
		if (sorted.size() < 3) {
			return sorted;
		}
		double[][] hull = new double[2 * sorted.size()][];
		int k = 0;
		for (double[] p : sorted) {
			while (k >= 2 && cross(hull[k - 2], hull[k - 1], p) <= 0) {
				k--;
			}
			hull[k++] = p;
		}
		for (int i = sorted.size() - 2, lower = k + 1; i >= 0; i--) {
			double[] p = sorted.get(i);
			while (k >= lower && cross(hull[k - 2], hull[k - 1], p) <= 0) {
				k--;
			}
			hull[k++] = p;
		}
		return new ArrayList<>(java.util.Arrays.asList(hull).subList(0, Math.max(1, k - 1)));
	}

	private static double cross(double[] o, double[] a, double[] b) {
		return (a[0] - o[0]) * (b[1] - o[1]) - (a[1] - o[1]) * (b[0] - o[0]);
	}

	/** The points with long edges split into pieces of at most {@link #MAX_PIECE} blocks. */
	static List<double[]> split(List<double[]> points, boolean closed) {
		List<double[]> result = new ArrayList<>();
		int edges = closed ? points.size() : points.size() - 1;
		for (int i = 0; i < edges; i++) {
			double[] from = points.get(i);
			double[] to = points.get((i + 1) % points.size());
			int pieces = (int) Math.clamp(Math.ceil(Math.hypot(to[0] - from[0], to[1] - from[1]) / MAX_PIECE), 1, MAX_PIECES_PER_EDGE);
			for (int j = 0; j < pieces; j++) {
				double t = (double) j / pieces;
				result.add(new double[] {from[0] + t * (to[0] - from[0]), from[1] + t * (to[1] - from[1])});
			}
		}
		if (!closed) {
			result.add(points.getLast());
		}
		return result;
	}
}
