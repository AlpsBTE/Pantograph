// Where the map looks: a port of the mod's MapView. Works in canvas pixels, so tiles stay sharp on scaled screens.
export const TILE_SIZE = 256;
const MAX_LATITUDE = 85.0511287798066;

const clamp = (v, min, max) => Math.min(Math.max(v, min), max);
const wrap = x => x - Math.floor(x);
export const mercatorX = lon => (lon + 180) / 360;
export const mercatorY = lat => {
	const phi = clamp(lat, -MAX_LATITUDE, MAX_LATITUDE) * Math.PI / 180;
	return (1 - Math.log(Math.tan(phi) + 1 / Math.cos(phi)) / Math.PI) / 2;
};
export const latitudeOf = y => Math.atan(Math.sinh(Math.PI * (1 - 2 * y))) * 180 / Math.PI;

export class MapView {
	centerX = 0.5;
	centerY = 0.5;
	width = 0;
	height = 0;

	constructor(zoom, minZoom, maxZoom) {
		this.minZoom = minZoom;
		this.maxZoom = maxZoom;
		this.zoom = clamp(zoom, minZoom, maxZoom);
	}

	get worldSize() {
		return TILE_SIZE * 2 ** this.zoom;
	}

	setCenter(pos) {
		this.centerX = wrap(mercatorX(pos.lon));
		this.centerY = mercatorY(pos.lat);
	}

	/** Moves the map content by this many pixels. */
	pan(dx, dy) {
		this.centerX = wrap(this.centerX - dx / this.worldSize);
		this.centerY = clamp(this.centerY - dy / this.worldSize, 0, 1);
	}

	/** Zooms by delta levels; the spot at x, y stays in place. */
	zoomAround(x, y, delta) {
		const before = this.worldSize;
		this.zoom = clamp(this.zoom + delta, this.minZoom, this.maxZoom);
		const after = this.worldSize;
		this.centerX = wrap(this.centerX + (x - this.width / 2) * (1 / before - 1 / after));
		this.centerY = clamp(this.centerY + (y - this.height / 2) * (1 / before - 1 / after), 0, 1);
	}

	/** Takes the shorter way around the antimeridian. */
	toScreen(pos) {
		let dx = mercatorX(pos.lon) - this.centerX;
		dx -= Math.round(dx);
		return [this.width / 2 + dx * this.worldSize, this.height / 2 + (mercatorY(pos.lat) - this.centerY) * this.worldSize];
	}

	fromScreen(x, y) {
		const mx = wrap(this.centerX + (x - this.width / 2) / this.worldSize);
		const my = clamp(this.centerY + (y - this.height / 2) / this.worldSize, 0, 1);
		return {lat: latitudeOf(my), lon: mx * 360 - 180};
	}

	/** The centre, and the area that is on screen: {lat, lon, south, west, north, east}. */
	place() {
		const {lat: north, lon: west} = this.fromScreen(0, 0);
		const {lat: south, lon: east} = this.fromScreen(this.width, this.height);
		// All around, or across the 180th meridian.
		const around = this.width >= this.worldSize || west >= east;
		return {...this.fromScreen(this.width / 2, this.height / 2), south, west: around ? -180 : west, north, east: around ? 180 : east};
	}

	/** The tiles in view, at the zoom that fits best: their keys and where they go. */
	tiles(sourceMaxZoom) {
		const z = clamp(Math.round(this.zoom), 0, sourceMaxZoom);
		const size = TILE_SIZE * 2 ** (this.zoom - z);
		const perSide = 2 ** z;
		const left = this.centerX * perSide - this.width / 2 / size;
		const top = this.centerY * perSide - this.height / 2 / size;
		const tiles = [];
		for (let row = Math.max(0, Math.floor(top)); row <= Math.min(perSide - 1, Math.floor(top + this.height / size)); row++) {
			for (let col = Math.floor(left); col <= Math.floor(left + this.width / size); col++) {
				const x = Math.round((col - left) * size);
				const y = Math.round((row - top) * size);
				// To the next tile's rounded edge, so there are no seams.
				tiles.push({key: {z, x: ((col % perSide) + perSide) % perSide, y: row}, x, y,
					width: Math.round((col + 1 - left) * size) - x, height: Math.round((row + 1 - top) * size) - y});
			}
		}
		return tiles;
	}

	metersPerPixel() {
		return Math.cos(latitudeOf(this.centerY) * Math.PI / 180) * 2 * Math.PI * 6378137 / this.worldSize;
	}
}
