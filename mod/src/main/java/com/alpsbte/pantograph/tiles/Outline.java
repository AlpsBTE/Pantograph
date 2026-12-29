package com.alpsbte.pantograph.tiles;

import com.alpsbte.pantograph.projection.GeoPos;
import com.google.gson.reflect.TypeToken;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/** The outline of a country, or of several: closed lines, one inside another being a hole. Thread-safe. */
public final class Outline {

	private static final int MAX_REMEMBERED = 4096;

	/** Makes a pixel of a tile see-through. */
	@FunctionalInterface
	public interface Eraser {
		void erase(int x, int y);
	}

	/**
	 * @param lines each line's x and y in turn, as Web Mercator from 0 to 1 across the world: tiles are squares in it
	 * @param boxes the rectangle around each line: {least x, least y, greatest x, greatest y}
	 * @param box   the rectangle around all of them
	 */
	private record Shape(double[][] lines, double[][] boxes, Path2D path, Rectangle2D box, GeoBounds bounds) {

		static Shape of(double[][][] points) {
			double[][] lines = new double[points.length][];
			double[][] boxes = new double[points.length][];
			Path2D.Double path = new Path2D.Double(Path2D.WIND_EVEN_ODD);
			for (int i = 0; i < points.length; i++) {
				double[] line = new double[points[i].length * 2];
				double[] box = {1, 1, 0, 0};
				for (int j = 0; j < points[i].length; j++) {
					line[2 * j] = Mercator.x(points[i][j][0]);
					line[2 * j + 1] = Mercator.y(points[i][j][1]);
					if (j == 0) {
						path.moveTo(line[0], line[1]);
					} else {
						path.lineTo(line[2 * j], line[2 * j + 1]);
					}
				}
				for (int j = 0; j < line.length; j++) {
					box[j % 2] = Math.min(box[j % 2], line[j]);
					box[2 + j % 2] = Math.max(box[2 + j % 2], line[j]);
				}
				path.closePath();
				lines[i] = line;
				boxes[i] = box;
			}
			Rectangle2D box = path.getBounds2D();
			return new Shape(lines, boxes, path, box, new GeoBounds(Mercator.latitudeOf(box.getMaxY()), Mercator.longitudeOf(box.getMinX()),
					Mercator.latitudeOf(box.getMinY()), Mercator.longitudeOf(box.getMaxX())));
		}
	}

	private final CompletableFuture<Shape> shape;
	/** The map asks for every tile on screen in every frame. */
	private final Map<TileKey, Boolean> touched = new ConcurrentHashMap<>();

	/** @param lines per line its points, as {longitude, latitude} in degrees; the last one connects to the first */
	Outline(double[][][] lines) {
		this(CompletableFuture.completedFuture(Shape.of(lines)));
	}

	private Outline(CompletableFuture<Shape> shape) {
		this.shape = shape;
	}

	/** One of the mod's own outlines, read in the background: only the first use waits for it. */
	static Outline load(String name) {
		return new Outline(CompletableFuture.supplyAsync(() ->
				Shape.of(Assets.read("outline/" + name + ".json", TypeToken.get(double[][][].class)))));
	}

	private Shape shape() {
		return this.shape.join();
	}

	/** The rectangle around it. */
	public GeoBounds bounds() {
		return this.shape().bounds();
	}

	public boolean contains(GeoPos pos) {
		return this.shape().path().contains(Mercator.x(pos.lon()), Mercator.y(pos.lat()));
	}

	/** Whether any of the tile is inside. */
	public boolean touches(TileKey key) {
		double size = 1.0 / TileKey.tilesPerSide(key.z());
		if (!this.shape().box().intersects(key.x() * size, key.y() * size, size, size)) {
			return false;
		}
		Boolean known = this.touched.get(key);
		if (known == null) {
			known = this.shape().path().intersects(key.x() * size, key.y() * size, size, size);
			if (this.touched.size() >= MAX_REMEMBERED) {
				this.touched.clear();
			}
			this.touched.put(key, known);
		}
		return known;
	}

	/** Whether any of an area is inside. */
	public boolean touches(GeoBounds area) {
		double x = Mercator.x(area.minLon());
		double y = Mercator.y(area.maxLat());
		return this.shape().path().intersects(x, y, Mercator.x(area.maxLon()) - x, Mercator.y(area.minLat()) - y);
	}

	/** Whether a place is inside, or no further away than a distance in km. */
	public boolean isWithin(GeoPos pos, double km) {
		return this.distance(pos, 2 * km) <= km;
	}

	/**
	 * How far a place is from what is inside, in km; 0 inside. Right for places nearby, and good enough to compare others.
	 *
	 * @param within for more than this, any answer that is more will do
	 */
	public double distance(GeoPos pos, double within) {
		double x = Mercator.x(pos.lon());
		double y = Mercator.y(pos.lat());
		Shape shape = this.shape();
		if (shape.path().contains(x, y)) {
			return 0;
		}
		// The size of a kilometre in the projection depends on the latitude.
		double scale = Mercator.WORLD_METRES / 1000 * Math.cos(Math.toRadians(pos.lat()));
		double limit = within / scale * (within / scale);
		double best = limit;
		// Also around the back of the world.
		for (int turn : new int[] {0, -1, 1}) {
			for (int i = 0; i < shape.lines().length; i++) {
				double[] box = shape.boxes()[i];
				if (square(Math.max(0, Math.max(box[0] - x - turn, x + turn - box[2])))
						+ square(Math.max(0, Math.max(box[1] - y, y - box[3]))) < best) {
					best = Math.min(best, squareDistance(shape.lines()[i], x + turn, y));
				}
			}
		}
		return best < limit ? Math.sqrt(best) * scale : Double.POSITIVE_INFINITY;
	}

	private static double squareDistance(double[] line, double x, double y) {
		double best = Double.POSITIVE_INFINITY;
		double fromX = line[line.length - 2];
		double fromY = line[line.length - 1];
		for (int i = 0; i < line.length; i += 2) {
			best = Math.min(best, Line2D.ptSegDistSq(fromX, fromY, line[i], line[i + 1], x, y));
			fromX = line[i];
			fromY = line[i + 1];
		}
		return best;
	}

	private static double square(double value) {
		return value * value;
	}

	/** Whether all of the tile is inside. */
	public boolean contains(TileKey key) {
		double size = 1.0 / TileKey.tilesPerSide(key.z());
		return this.shape().path().contains(key.x() * size, key.y() * size, size, size);
	}

	/** Erases the pixels of a tile's image that are outside. */
	public void cut(TileKey key, int width, int height, Eraser eraser) {
		if (this.contains(key)) {
			return;
		}
		double size = 1.0 / TileKey.tilesPerSide(key.z());
		List<double[]> edges = this.edgesBetween(key.y() * size, (key.y() + 1) * size);
		for (int row = 0; row < height; row++) {
			// Going along the row, each crossing of a line goes in or out.
			double[] crossings = crossings(edges, (key.y() + (row + 0.5) / height) * size);
			int passed = 0;
			for (int col = 0; col < width; col++) {
				double x = (key.x() + (col + 0.5) / width) * size;
				while (passed < crossings.length && crossings[passed] <= x) {
					passed++;
				}
				if (passed % 2 == 0) {
					eraser.erase(col, row);
				}
			}
		}
	}

	/** The parts of the lines that reach into the strip between two parallels: {from x, from y, to x, to y}. */
	private List<double[]> edgesBetween(double top, double bottom) {
		List<double[]> edges = new ArrayList<>();
		for (double[] line : this.shape().lines()) {
			double lastX = line[line.length - 2];
			double lastY = line[line.length - 1];
			for (int i = 0; i < line.length; i += 2) {
				if (Math.min(lastY, line[i + 1]) <= bottom && Math.max(lastY, line[i + 1]) >= top) {
					edges.add(new double[] {lastX, lastY, line[i], line[i + 1]});
				}
				lastX = line[i];
				lastY = line[i + 1];
			}
		}
		return edges;
	}

	/** Where the edges cross a parallel, from west to east. */
	private static double[] crossings(List<double[]> edges, double y) {
		return edges.stream().filter(edge -> edge[3] <= y != edge[1] <= y)
				.mapToDouble(edge -> edge[0] + (y - edge[1]) / (edge[3] - edge[1]) * (edge[2] - edge[0])).sorted().toArray();
	}
}
