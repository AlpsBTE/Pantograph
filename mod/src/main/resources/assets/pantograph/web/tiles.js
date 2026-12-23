// Loading and drawing tiles: a port of the mod's TileTextures and TileRenderer, with the same rules for missing tiles.
import {tile as fetchTile} from './api.js';
import {latitudeOf} from './view.js';

/** Requests at once. Browsers open six connections per server; the rest stay free for the game's state. */
const MAX_REQUESTS = 4;
const MAX_LOADED = 512;
const RETRY_MILLIS = 15_000;
const MAX_FALLBACK_LEVELS = 6;
/** Smallest channel of a "no data" white (TileDownloader.NO_DATA_WHITE_MIN). */
const NO_DATA_WHITE_MIN = 245;

const ancestor = (key, levels) => ({z: key.z - levels, x: key.x >> levels, y: key.y >> levels});

/** A layer's tiles. States: loading (also while queued), loaded, notFound (none this deep), missing. */
class Tiles {
	slots = new Map();

	constructor(layer, store) {
		this.layer = layer;
		this.store = store;
	}

	covers(key) {
		if (!this.layer.bounds) {
			return true;
		}
		const [minLat, minLon, maxLat, maxLon] = this.layer.bounds;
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
	layers = new Map();
	/** Tells this page's requests from another's. */
	page = crypto.randomUUID();
	requests = 0;

	/** @param onLoaded called when there is something new to draw */
	constructor(onLoaded) {
		this.onLoaded = onLoaded;
	}

	of(layer) {
		if (!this.layers.has(layer.id)) {
			this.layers.set(layer.id, new Tiles(layer, this));
		}
		return this.layers.get(layer.id);
	}

	/** Forgets everything, e.g. when the layers may have changed. */
	clear() {
		this.running.forEach(slot => slot.abort.abort());
		this.layers.forEach(tiles => tiles.slots.forEach(slot => tiles.forget(slot)));
		this.layers.clear();
		this.queue = [];
	}

	/**
	 * Draws a layer. Where it has no imagery, its fallback shows; where the server has no tile this deep, the nearest one
	 * further up stands in, scaled up.
	 *
	 * @return the layers that put something on screen
	 */
	draw(context, view, layer, fallback) {
		this.frame++;
		const tiles = this.of(layer);
		const under = fallback && this.of(fallback);
		const shown = new Set();
		for (const place of view.tiles(layer.maxZoom)) {
			const {key} = place;
			const own = tiles.covers(key) ? tiles.get(key) : null;
			const standIn = own?.state === 'notFound' ? this.#standIn(tiles, key) : null;
			if (under) {
				const needed = standIn ? standIn.transparent : !own || own.state !== 'loading' && own.state !== 'loaded' || own.transparent;
				if ((needed || own.state === 'loading') && this.#drawBest(context, under, key, needed, place)) {
					shown.add(fallback);
				}
			}
			if (own?.state === 'loaded') {
				blit(context, own, key, place);
				shown.add(layer);
			} else if (standIn) {
				blit(context, standIn, key, place);
				shown.add(layer);
			} else if (own?.state === 'loading' && this.#drawBest(context, tiles, key, false, place)) {
				shown.add(layer);
			}
		}
		this.#dropUnwanted();
		this.#evict();
		this.#pump();
		return shown;
	}

	/** The tile, or the part of a loaded one further up; past the layer's deepest zoom, of its deepest tile. */
	#drawBest(context, tiles, key, request, place) {
		const first = Math.max(0, key.z - tiles.layer.maxZoom);
		for (let levels = first; levels <= Math.min(key.z, first + MAX_FALLBACK_LEVELS); levels++) {
			const source = ancestor(key, levels);
			const slot = request && levels === first ? tiles.get(source) : tiles.peek(source);
			if (slot?.state === 'loaded') {
				blit(context, slot, key, place);
				return true;
			}
		}
		return false;
	}

	#standIn(tiles, key) {
		for (let levels = 1; levels <= Math.min(key.z, MAX_FALLBACK_LEVELS); levels++) {
			const slot = tiles.get(ancestor(key, levels));
			if (slot.state === 'loaded') {
				return slot;
			}
			if (slot.state !== 'notFound') {
				return null;
			}
		}
		return null;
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
		const slots = [...this.layers.values()].flatMap(tiles => [...tiles.slots.values()]).filter(slot => slot.state === 'loaded');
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
		const {layer} = slot.tiles;
		try {
			const {status, blob} = await fetchTile(layer.id, slot.key, {page: this.page, number: slot.number, wanted}, slot.abort.signal);
			if (blob) {
				await decode(slot, blob, layer);
			} else {
				slot.state = status === 404 ? 'notFound' : 'missing';
				slot.retryAt = status === 404 || status === 422 ? 0 : Date.now() + RETRY_MILLIS;
			}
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

/** Reads the image and what is see-through in it, as TileDownloader does. */
async function decode(slot, blob, layer) {
	let image = await createImageBitmap(blob);
	const {width, height} = image;
	// JPEGs have no transparency of their own.
	if (blob.type === 'image/png' || layer.whiteIsNoData || layer.whiteTileIsMissing) {
		const canvas = new OffscreenCanvas(width, height);
		const context = canvas.getContext('2d', {willReadFrequently: true});
		context.drawImage(image, 0, 0);
		const pixels = context.getImageData(0, 0, width, height);
		const {data} = pixels;
		let white = 0;
		let transparent = false;
		for (let i = 0; i < data.length; i += 4) {
			if (data[i + 3] < 255) {
				transparent = true;
			} else if (Math.min(data[i], data[i + 1], data[i + 2]) >= NO_DATA_WHITE_MIN) {
				white++;
				if (layer.whiteIsNoData) {
					data[i + 3] = 0;
				}
			}
		}
		if (layer.whiteTileIsMissing && white === width * height) {
			image.close();
			slot.state = 'missing';
			return;
		}
		slot.transparent = transparent || layer.whiteIsNoData && white > 0;
		if (layer.whiteIsNoData && white > 0) {
			context.putImageData(pixels, 0, 0);
			image.close();
			image = canvas.transferToImageBitmap();
		}
	}
	slot.image = image;
	slot.state = 'loaded';
}

/** Draws a tile, or the part of a tile further up that covers `key`, at its place. */
function blit(context, slot, key, place) {
	const levels = key.z - slot.key.z;
	const part = slot.image.width / 2 ** levels;
	context.drawImage(slot.image, (key.x - slot.key.x * 2 ** levels) * part, (key.y - slot.key.y * 2 ** levels) * part, part, part,
		place.x, place.y, place.width, place.height);
}
