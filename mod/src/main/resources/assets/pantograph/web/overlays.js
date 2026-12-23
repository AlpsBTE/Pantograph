// What is drawn along Minecraft's axes: ports of the mod's GridGeometry, GridOverlay and JourneyMapOverlay.
import {get, image} from './api.js';

const CHUNK = 16;
/** Fewest pixels between two grid lines; denser grids aren't drawn. Thick lines need more room. */
const MIN_SPACING = 5;
const MIN_SPACING_PER_LINE_WIDTH = 3;
const BLOCK_LINE_ALPHA = 0.45;
const REGION = 512;
const MIN_IMAGE = 16;
const MIN_REGION_PIXELS = 2;
const REGIONS_MILLIS = 4000;
const RETRY_MILLIS = 1000;
/** Pixels of region images kept, 4 bytes each. */
const MAX_PIXELS = 32 << 20;

/** The transform from blocks (from a chunk corner near the middle) to canvas pixels; fitted by the game, see WebMap.blocksAround. */
export class BlockGeometry {
	constructor(view, {x, z, origin, alongX, alongZ}) {
		this.originX = x;
		this.originZ = z;
		[this.x0, this.y0] = view.toScreen(origin);
		const [xx, xy] = view.toScreen(alongX);
		const [zx, zy] = view.toScreen(alongZ);
		this.exX = (xx - this.x0) / CHUNK;
		this.exY = (xy - this.y0) / CHUNK;
		this.ezX = (zx - this.x0) / CHUNK;
		this.ezY = (zy - this.y0) / CHUNK;
		this.pixelsPerBlock = Math.hypot(this.exX, this.exY);
		// The blocks on screen: the inverse transform of its corners.
		const det = this.exX * this.ezY - this.ezX * this.exY;
		const corners = [[0, 0], [view.width, 0], [0, view.height], [view.width, view.height]].map(([sx, sy]) => {
			sx -= this.x0;
			sy -= this.y0;
			return [(sx * this.ezY - sy * this.ezX) / det, (sy * this.exX - sx * this.exY) / det];
		});
		[this.minX, this.minZ] = [0, 1].map(axis => Math.min(...corners.map(corner => corner[axis])));
		[this.maxX, this.maxZ] = [0, 1].map(axis => Math.max(...corners.map(corner => corner[axis])));
	}
}

export function drawGrid(context, geometry, {blocks, contrast, color, opacity, lineWidth}) {
	const {pixelsPerBlock: perBlock} = geometry;
	const spacing = Math.max(MIN_SPACING, MIN_SPACING_PER_LINE_WIDTH * (contrast ? lineWidth + 2 : lineWidth));
	const blockLines = blocks && perBlock >= spacing;
	if (perBlock * CHUNK < spacing) {
		return;
	}
	const chunkPath = new Path2D();
	const blockPath = new Path2D();
	const step = blockLines ? 1 : CHUNK;
	const [fromX, toX, fromZ, toZ] = [geometry.minX - 1, geometry.maxX + 1, geometry.minZ - 1, geometry.maxZ + 1];
	const line = (path, x1, z1, x2, z2) => {
		path.moveTo(geometry.x0 + x1 * geometry.exX + z1 * geometry.ezX, geometry.y0 + x1 * geometry.exY + z1 * geometry.ezY);
		path.lineTo(geometry.x0 + x2 * geometry.exX + z2 * geometry.ezX, geometry.y0 + x2 * geometry.exY + z2 * geometry.ezY);
	};
	// The origin is a chunk corner, so chunk lines are at multiples of 16 from it.
	for (let x = Math.floor(fromX / step) * step; x <= toX; x += step) {
		line(x % CHUNK === 0 ? chunkPath : blockPath, x, fromZ, x, toZ);
	}
	for (let z = Math.floor(fromZ / step) * step; z <= toZ; z += step) {
		line(z % CHUNK === 0 ? chunkPath : blockPath, fromX, z, toX, z);
	}
	context.save();
	const stroke = (style, width) => {
		context.strokeStyle = style;
		context.lineWidth = width;
		context.globalAlpha = opacity * BLOCK_LINE_ALPHA;
		context.stroke(blockPath);
		context.globalAlpha = opacity;
		context.stroke(chunkPath);
	};
	if (contrast) {
		stroke('#000000', lineWidth + 2); // dark edges, the light line on top
	}
	stroke(color, lineWidth);
	context.restore();
}

/** JourneyMap's regions around the view: which there are, asked for every few seconds, and their images. */
export class JourneyMapRegions {
	regions = [];
	folder = null;
	/** By region and size: {bitmap, written, frame}. */
	images = new Map();
	/** Of all images. */
	pixels = 0;
	frame = 0;
	layer = document.createElement('canvas');

	/** @param onLoaded called when there is something new to draw */
	constructor(onLoaded) {
		this.onLoaded = onLoaded;
	}

	clear() {
		this.images.forEach(({bitmap}) => bitmap?.close());
		this.images.clear();
		this.pixels = 0;
		this.regions = [];
		this.folder = null;
		this.askedAt = 0;
	}

	draw(context, view, geometry, opacity) {
		this.frame++;
		const pixels = geometry.pixelsPerBlock * REGION;
		if (pixels < MIN_REGION_PIXELS) {
			return;
		}
		let size = MIN_IMAGE;
		while (size < REGION && size < pixels) {
			size *= 2;
		}
		this.wanted = null;
		this.#findRegions(geometry);
		// On a canvas of its own, so that the regions can overlap a little: no seams between them.
		const layer = this.layer.getContext('2d');
		if (this.layer.width !== view.width || this.layer.height !== view.height) {
			this.layer.width = view.width;
			this.layer.height = view.height;
		} else {
			layer.resetTransform();
			layer.clearRect(0, 0, view.width, view.height);
		}
		let drawn = false;
		for (const [x, z, written, lat, lon, latX, lonX, latZ, lonZ] of this.regions) {
			const [ox, oy] = view.toScreen({lat, lon});
			const [xx, xy] = view.toScreen({lat: latX, lon: lonX});
			const [zx, zy] = view.toScreen({lat: latZ, lon: lonZ});
			const across = [ox, xx, zx, xx + zx - ox];
			const down = [oy, xy, zy, xy + zy - oy];
			if (Math.max(...across) < 0 || Math.min(...across) > view.width || Math.max(...down) < 0 || Math.min(...down) > view.height) {
				continue;
			}
			const distance = Math.hypot((xx + zx) / 2 - view.width / 2, (xy + zy) / 2 - view.height / 2);
			const found = this.#image(x, z, size, written, distance);
			if (!found) {
				continue;
			}
			const {width} = found;
			const overlap = width / pixels / 2;
			layer.setTransform((xx - ox) / width, (xy - oy) / width, (zx - ox) / width, (zy - oy) / width, ox, oy);
			// Blocks bigger than a pixel: sharp; scaled down: smooth.
			layer.imageSmoothingEnabled = pixels < width;
			layer.drawImage(found, -overlap, -overlap, width + 2 * overlap, width + 2 * overlap);
			drawn = true;
		}
		if (drawn) {
			context.save();
			context.globalAlpha = opacity;
			context.drawImage(this.layer, 0, 0);
			context.restore();
		}
		this.#evict();
		this.#load();
	}

	/** Asks for the regions around the view, when it has left the last ones or they may have changed. */
	async #findRegions(geometry) {
		const {originX, originZ, minX, maxX, minZ, maxZ} = geometry;
		const region = blocks => Math.floor(blocks / REGION);
		const around = margin => [region(originX + minX - margin * (maxX - minX)), region(originX + maxX + margin * (maxX - minX)),
			region(originZ + minZ - margin * (maxZ - minZ)), region(originZ + maxZ + margin * (maxZ - minZ))];
		const [fromX, toX, fromZ, toZ] = around(0.25);
		const inside = this.range && fromX >= this.range[0] && toX <= this.range[1] && fromZ >= this.range[2] && toZ <= this.range[3];
		const now = Date.now();
		if (this.asking || now < (this.retryAt ?? 0) || inside && now - this.askedAt < REGIONS_MILLIS) {
			return;
		}
		this.asking = true;
		this.askedAt = now;
		const range = around(0.75);
		try {
			const query = new URLSearchParams({fromX: range[0], toX: range[1], fromZ: range[2], toZ: range[3]});
			const {folder, regions} = await get(`map/journeymap?${query}`);
			if (folder !== this.folder) {
				this.clear(); // another world or map type
				this.folder = folder;
				this.askedAt = now;
			}
			this.regions = regions;
			this.range = range;
			this.onLoaded();
		} catch (error) {
			this.retryAt = now + RETRY_MILLIS;
			console.warn(`JourneyMap: ${error.message}`);
		}
		this.asking = false;
	}

	/** The region's image, or another size of it while it loads; null if there is none yet. */
	#image(x, z, size, written, distance) {
		const key = other => `${x},${z},${other}`;
		const entry = this.images.get(key(size));
		if (entry) {
			entry.frame = this.frame;
		}
		// From the middle outwards.
		if (!(entry?.written >= written) && !(this.wanted?.distance <= distance)) {
			this.wanted = {x, z, size, written, distance, key: key(size)};
		}
		if (entry?.bitmap) {
			return entry.bitmap;
		}
		for (let step = 1; step <= 5; step++) {
			for (const other of [size << step, size >> step]) {
				const standIn = this.images.get(key(other));
				if (standIn?.bitmap) {
					standIn.frame = this.frame;
					return standIn.bitmap;
				}
			}
		}
		return null;
	}

	/** One at a time: the browser has only so many connections, and the game's state must not wait. */
	async #load() {
		const {wanted, folder} = this;
		if (!wanted || !folder || this.loading) {
			return;
		}
		this.loading = true;
		const {x, z, size, written, key} = wanted;
		let bitmap = null;
		try {
			bitmap = await createImageBitmap(await image(`journeymap/${folder}?${new URLSearchParams({x, z, size})}`));
		} catch (error) {
			console.debug(`JourneyMap region ${x},${z}: ${error.message}`); // being written, say: there again when it changes
		}
		if (folder === this.folder) {
			const old = this.images.get(key);
			if (bitmap) {
				old?.bitmap?.close();
			}
			this.pixels += old ? 0 : size ** 2;
			this.images.set(key, {bitmap: bitmap ?? old?.bitmap, size, written, frame: this.frame});
		} else {
			bitmap?.close();
		}
		this.loading = false;
		this.onLoaded();
	}

	#evict() {
		if (this.pixels <= MAX_PIXELS) {
			return;
		}
		let pixels = 0;
		for (const [key, entry] of [...this.images].sort((a, b) => b[1].frame - a[1].frame)) {
			pixels += entry.size ** 2;
			if (pixels > MAX_PIXELS && entry.frame < this.frame) {
				entry.bitmap?.close();
				this.images.delete(key);
				this.pixels -= entry.size ** 2;
			}
		}
	}
}
