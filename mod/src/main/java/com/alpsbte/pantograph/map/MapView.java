package com.alpsbte.pantograph.map;

import com.alpsbte.pantograph.projection.GeoPos;

/**
 * Viewport over a Web Mercator (EPSG:3857) map, as used by XYZ tile servers. Pure math, no
 * Minecraft classes. Screen coordinates are pixels relative to the viewport's top left corner.
 *
 * <p>The center is kept in normalized Mercator coordinates (0..1 across the world, independent of
 * zoom). Longitude wraps around; latitude is clamped to the Mercator limit.
 */
public final class MapView {

	public static final int TILE_SIZE = 256;
	public static final double MAX_LATITUDE = 85.0511287798066;

	private double centerX = 0.5;
	private double centerY = 0.5;
	private double zoom;
	private final double minZoom;
	private final double maxZoom;
	private double width;
	private double height;

	public MapView(double zoom, double minZoom, double maxZoom) {
		this.minZoom = minZoom;
		this.maxZoom = maxZoom;
		this.zoom = clamp(zoom, minZoom, maxZoom);
	}

	public void setViewport(double width, double height) {
		this.width = width;
		this.height = height;
	}

	public double width() {
		return this.width;
	}

	public double height() {
		return this.height;
	}

	public double zoom() {
		return this.zoom;
	}

	public double minZoom() {
		return this.minZoom;
	}

	public double maxZoom() {
		return this.maxZoom;
	}

	public GeoPos center() {
		return new GeoPos(latitudeOf(this.centerY), longitudeOf(this.centerX));
	}

	public void setCenter(GeoPos pos) {
		this.centerX = wrap(mercatorX(pos.lon()));
		this.centerY = mercatorY(pos.lat());
	}

	public void setZoom(double zoom) {
		this.zoom = clamp(zoom, this.minZoom, this.maxZoom);
	}

	/** Size of the whole world in pixels at the current zoom. */
	public double worldSize() {
		return TILE_SIZE * Math.pow(2, this.zoom);
	}

	/** Moves the map content by the given number of pixels (drag direction). */
	public void pan(double dx, double dy) {
		double world = this.worldSize();
		this.centerX = wrap(this.centerX - dx / world);
		this.centerY = clamp(this.centerY - dy / world, 0, 1);
	}

	/** Zooms by {@code delta} levels, keeping the point under the screen position in place. */
	public void zoomAround(double screenX, double screenY, double delta) {
		double before = this.worldSize();
		double newZoom = clamp(this.zoom + delta, this.minZoom, this.maxZoom);
		if (newZoom == this.zoom) {
			return;
		}
		// Normalized coordinates of the anchor stay the same before and after.
		double ax = this.centerX + (screenX - this.width / 2) / before;
		double ay = this.centerY + (screenY - this.height / 2) / before;
		this.zoom = newZoom;
		double after = this.worldSize();
		this.centerX = wrap(ax - (screenX - this.width / 2) / after);
		this.centerY = clamp(ay - (screenY - this.height / 2) / after, 0, 1);
	}

	/** Screen position of a geographic position: {x, y}. Takes the shorter way around the antimeridian. */
	public double[] toScreen(GeoPos pos) {
		double world = this.worldSize();
		double dx = mercatorX(pos.lon()) - this.centerX;
		dx -= Math.rint(dx);
		double dy = mercatorY(pos.lat()) - this.centerY;
		return new double[] {this.width / 2 + dx * world, this.height / 2 + dy * world};
	}

	/** Geographic position under a screen position. */
	public GeoPos fromScreen(double screenX, double screenY) {
		double world = this.worldSize();
		double x = wrap(this.centerX + (screenX - this.width / 2) / world);
		double y = clamp(this.centerY + (screenY - this.height / 2) / world, 0, 1);
		return new GeoPos(latitudeOf(y), longitudeOf(x));
	}

	/** The integer tile zoom to draw at the current zoom, given the deepest zoom the tile server has. */
	public int tileZoom(int sourceMaxZoom) {
		return (int) clamp(Math.round(this.zoom), 0, sourceMaxZoom);
	}

	/**
	 * Which tiles of zoom {@code tileZoom} cover the viewport, and where they go on screen.
	 *
	 * @param tileZoom  zoom level of the tiles
	 * @param firstX    column of the leftmost tile (may be negative or ≥ tiles per side; wrap it)
	 * @param firstY    row of the topmost tile (may be outside 0..tiles per side; skip those)
	 * @param columns   number of columns
	 * @param rows      number of rows
	 * @param originX   screen x of the top left corner of tile (firstX, firstY)
	 * @param originY   screen y of that corner
	 * @param tileSize  on-screen size of one tile in pixels
	 */
	public record TileLayout(int tileZoom, int firstX, int firstY, int columns, int rows, double originX, double originY, double tileSize) {

		public int tilesPerSide() {
			return 1 << this.tileZoom;
		}
	}

	public TileLayout layout(int tileZoom) {
		double tileSize = TILE_SIZE * Math.pow(2, this.zoom - tileZoom);
		int perSide = 1 << tileZoom;
		// Position of the viewport's top left corner in tile units.
		double left = this.centerX * perSide - (this.width / 2) / tileSize;
		double top = this.centerY * perSide - (this.height / 2) / tileSize;
		int firstX = (int) Math.floor(left);
		int firstY = (int) Math.floor(top);
		int lastX = (int) Math.floor(left + this.width / tileSize);
		int lastY = (int) Math.floor(top + this.height / tileSize);
		double originX = (firstX - left) * tileSize;
		double originY = (firstY - top) * tileSize;
		return new TileLayout(tileZoom, firstX, firstY, lastX - firstX + 1, lastY - firstY + 1, originX, originY, tileSize);
	}

	/** Metres per screen pixel at the center of the view. */
	public double metersPerPixel() {
		double lat = Math.toRadians(latitudeOf(this.centerY));
		return Math.cos(lat) * 2 * Math.PI * 6378137 / this.worldSize();
	}

	/** Web Mercator x of a longitude: 0..1 across the world. */
	public static double mercatorX(double lon) {
		return (lon + 180) / 360;
	}

	/** Web Mercator y of a latitude: 0 at the top (north) to 1, clamped to the map's latitudes. */
	public static double mercatorY(double lat) {
		double phi = Math.toRadians(clamp(lat, -MAX_LATITUDE, MAX_LATITUDE));
		return (1 - Math.log(Math.tan(phi) + 1 / Math.cos(phi)) / Math.PI) / 2;
	}

	static double longitudeOf(double x) {
		return x * 360 - 180;
	}

	static double latitudeOf(double y) {
		return Math.toDegrees(Math.atan(Math.sinh(Math.PI * (1 - 2 * y))));
	}

	private static double wrap(double x) {
		return x - Math.floor(x);
	}

	private static double clamp(double v, double min, double max) {
		return v < min ? min : Math.min(v, max);
	}
}
