// Loading and drawing tiles: a port of the mod's TileTextures and TileRenderer, with the same rules for missing tiles.
import {tile as fetchTile} from './api.js';
import {latitudeOf} from './view.js';

/** Requests at once. Browsers open six connections per server; the rest stay free for the game's state. */
const MAX_REQUESTS = 4;
const MAX_LOADED = 512;
const RETRY_MILLIS = 15_000;
/** Tile levels to go up looking for a lower-resolution stand-in for a missing tile. */
const MAX_STAND_IN_LEVELS = 6;
/** Smallest channel of a "no data" white (TileDownloader.NO_DATA_WHITE_MIN). */
const NO_DATA_WHITE_MIN = 245;
/** Fewer white pixels than this part of a tile aren't "no data" (TileDownloader.NO_DATA_MIN_PART). */
const NO_DATA_MIN_PART = 0.01;

const ancestor = (key, levels) => ({z: key.z - levels, x: key.x >> levels, y: key.y >> levels});

/** A source's tiles. States: loading (also while queued), loaded, notFound (none this deep), missing. */
class Tiles {
	slots = new Map();

	constructor(source, store) {
		this.source = source;
		this.store = store;
	}

	covers(key) {
		if (key.z < this.source.minZoom || key.z > this.source.lastZoom) {
			return false;
		}
		if (!this.source.bounds) {
			return true;
		}
		const [minLat, minLon, maxLat, maxLon] = this.source.bounds;
		const n = 2 ** key.z;
		return minLat < latitudeOf(key.y / n) && latitudeOf((key.y + 1) / n) < maxLat
			&& minLon < (key.x + 1) / n * 360 - 180 && key.x / n * 360 - 180 < maxLon;
	}

	/** The tile's slot, without asking for it. */
	peek(key) {
		const slot = this.slots.get(`${key.z}/${key.x}/${key.y}`);
		if (slot) {
			slot.frame = this.store.frame;
		}
		return slot;
	}

	/** The tile's slot; asks for the tile if it isn't there. */
	get(key) {
		let slot = this.peek(key);
		if (!slot || (slot.retryAt && Date.now() > slot.retryAt)) {
			slot = {state: 'loading', frame: this.store.frame, key, tiles: this};
			this.slots.set(`${key.z}/${key.x}/${key.y}`, slot);
			this.store.queue.push(slot);
		}
		return slot;
	}

	forget(slot) {
		slot.image?.close();
		this.slots.delete(`${slot.key.z}/${slot.key.x}/${slot.key.y}`);
	}
}

export class TileStore {
	frame = 0;
	queue = [];
	running = new Set();
	sources = new Map();
	/** Tells this page's requests from another's. */
	page = crypto.randomUUID();
	requests = 0;

	/** @param onLoaded called when there is something new to draw */
	constructor(onLoaded) {
		this.onLoaded = onLoaded;
	}

	of(source) {
		if (!this.sources.has(source.id)) {
			this.sources.set(source.id, new Tiles(source, this));
		}
		return this.sources.get(source.id);
	}

	/** Forgets everything, e.g. when the layers may have changed. */
	clear() {
		this.running.forEach(slot => slot.abort.abort());
		this.sources.forEach(tiles => tiles.slots.forEach(slot => tiles.forget(slot)));
		this.sources.clear();
		this.queue = [];
	}

	/**
	 * Draws the layers, given topmost first. Where one has no imagery, the ones below it show; their tiles are only asked
	 * for there, not where they are covered or while the tile above is still loading. A layer's own sources don't wait for each other.
	 *
	 * @return the sources to credit: those that put something on screen, or the topmost there while nothing is loaded yet
	 */
	draw(context, view, layers) {
		const sources = layers.flatMap(layer => layer.sources);
		this.frame++;
		const shown = new Set();
		const onScreen = new Set();
		// One grid for all of them; those that don't go as deep are scaled up in it.
		for (const place of sources.length > 0 ? view.tiles(Math.max(...sources.map(source => source.maxZoom))) : []) {
			// Down to the first one that covers what is below it, then drawn from there up.
			const pieces = [];
			let request = true;
			let covered = false;
			for (const layer of layers) {
				let anyLoading = false;
				for (const source of layer.sources) {
					const tiles = this.of(source);
					if (covered || !tiles.covers(place.key)) {
						continue;
					}
					onScreen.add(source);
					const {slot, loading} = this.#piece(tiles, place.key, request);
					if (slot) {
						pieces.push([source, slot]);
						covered = !slot.transparent;
					}
					anyLoading ||= loading;
				}
				request &&= !anyLoading;
			}
			for (const [source, slot] of pieces.reverse()) {
				blit(context, slot, place.key, place);
				shown.add(source);
			}
		}
		this.#dropUnwanted();
		this.#evict();
		this.#pump();
		return shown.size > 0 ? sources.filter(source => shown.has(source)) : sources.filter(source => onScreen.has(source)).slice(0, 1);
	}

	/**
	 * What a source has for a place it covers: its tile, or the deepest one there is if the place is deeper than the source goes. Where
	 * the server has no tile this deep, the nearest one further up stands in, scaled up.
	 *
	 * @return {slot (none if it has nothing yet), loading: whether the source's own tile is still to come}
	 */
	#piece(tiles, key, request) {
		const own = ancestor(key, Math.max(0, key.z - tiles.source.maxZoom));
		if (!request) {
			return {slot: this.#loaded(tiles, own)};
		}
		for (let levels = 0; levels <= Math.min(own.z - tiles.source.minZoom, MAX_STAND_IN_LEVELS); levels++) {
			const slot = tiles.get(ancestor(own, levels));
			if (slot.state === 'loaded') {
				return {slot};
			}
			if (slot.state === 'loading') {
				// The one right above a tile that isn't there usually is; further up, the source more likely has nothing here.
				return levels <= 1 ? {slot: this.#loaded(tiles, own), loading: true} : {};
			}
			if (slot.state !== 'notFound') {
				return {};
			}
		}
		return {};
	}

	/** The tile, or the nearest one further up, that is loaded already. */
	#loaded(tiles, own) {
		for (let levels = 0; levels <= Math.min(own.z, MAX_STAND_IN_LEVELS); levels++) {
			const slot = tiles.peek(ancestor(own, levels));
			if (slot?.state === 'loaded') {
				return slot;
			}
		}
		return undefined;
	}

	/** Tiles that were asked for but have left the screen aren't loaded. */
	#dropUnwanted() {
		this.queue = this.queue.filter(slot => {
			if (slot.frame === this.frame) {
				return true;
			}
			slot.tiles.forget(slot);
			return false;
		});
		for (const slot of this.running) {
			if (slot.frame !== this.frame) {
				slot.abort.abort();
			}
		}
	}

	#evict() {
		const slots = [...this.sources.values()].flatMap(tiles => [...tiles.slots.values()]).filter(slot => slot.state === 'loaded');
		if (slots.length > MAX_LOADED) {
			slots.filter(slot => slot.frame < this.frame).sort((a, b) => a.frame - b.frame)
				.slice(0, slots.length - MAX_LOADED).forEach(slot => slot.tiles.forget(slot));
		}
	}

	#pump() {
		while (this.running.size < MAX_REQUESTS && this.queue.length > 0) {
			this.#load(this.queue.pop());
		}
	}

	async #load(slot) {
		slot.abort = new AbortController();
		slot.number = ++this.requests;
		const wanted = [...this.running].filter(other => !other.abort.signal.aborted).map(other => other.number);
		this.running.add(slot);
		try {
			const {retry, ...loaded} = await loadTile(slot.tiles.source, slot.key, {page: this.page, number: slot.number, wanted}, slot.abort.signal);
			Object.assign(slot, loaded, {retryAt: retry ? Date.now() + RETRY_MILLIS : 0});
		} catch (error) {
			if (slot.abort.signal.aborted) {
				slot.tiles.forget(slot);
			} else {
				slot.state = 'missing';
				slot.retryAt = Date.now() + RETRY_MILLIS;
			}
		}
		this.running.delete(slot);
		this.onLoaded();
		this.#pump();
	}
}

/**
 * Asks the game for a tile.
 *
 * @return {state (loaded, notFound or missing), image, transparent, retry: whether it may be there later}
 */
export async function loadTile(source, key, request = {}, signal = undefined) {
	const {status, blob} = await fetchTile(source.id, key, request, signal);
	return blob ? decode(blob, source) : {state: status === 404 ? 'notFound' : 'missing', retry: status !== 404 && status !== 422};
}

const isNoDataWhite = (data, i) => Math.min(data[i], data[i + 1], data[i + 2]) >= NO_DATA_WHITE_MIN;

/** Reads the image and what is see-through in it, as TileDownloader does. */
async function decode(blob, source) {
	let transparent = false;
	let image = await createImageBitmap(blob);
	const {width, height} = image;
	// JPEGs have no transparency of their own.
	if (blob.type === 'image/png' || source.whiteIsNoData || source.whiteTileIsMissing) {
		const canvas = new OffscreenCanvas(width, height);
		const context = canvas.getContext('2d', {willReadFrequently: true});
		context.drawImage(image, 0, 0);
		const pixels = context.getImageData(0, 0, width, height);
		const {data} = pixels;
		let white = 0;
		for (let i = 0; i < data.length; i += 4) {
			if (data[i + 3] < 255) {
				transparent = true;
			} else if (isNoDataWhite(data, i)) {
				white++;
			}
		}
		if (source.whiteTileIsMissing && white === width * height) {
			image.close();
			return {state: 'missing'};
		}
		if (source.whiteIsNoData && white >= NO_DATA_MIN_PART * width * height) {
			transparent = true;
			for (let i = 0; i < data.length; i += 4) {
				if (isNoDataWhite(data, i)) {
					data[i + 3] = 0;
				}
			}
			context.putImageData(pixels, 0, 0);
			image.close();
			image = canvas.transferToImageBitmap();
		}
	}
	return {state: 'loaded', image, transparent};
}

/** Draws a tile, or the part of a tile further up that covers `key`, at its place. */
function blit(context, slot, key, place) {
	const levels = key.z - slot.key.z;
	const part = slot.image.width / 2 ** levels;
	context.drawImage(slot.image, (key.x - slot.key.x * 2 ** levels) * part, (key.y - slot.key.y * 2 ** levels) * part, part, part,
		place.x, place.y, place.width, place.height);
}
