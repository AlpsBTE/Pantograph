// The layers on this page's map, topmost first, and the menu that adds more: the mod's LayerSection and LayerPanel.
import {get} from './api.js';
import {el} from './dom.js';
import {glyph, star} from './glyphs.js';
import {section} from './sidebar.js';
import {loadTile} from './tiles.js';
import {mercatorX, mercatorY, TILE_SIZE} from './view.js';

const STORED = 'layers';
const DRAG_THRESHOLD = 3;
/** How often the lists follow the map as it is dragged (Surroundings in the mod). */
const STEP_MILLIS = 100;
/** How much of a tile is in a picture, in its pixels, and on how many it is drawn (LayerPainter in the mod). */
const PICTURE_PIXELS = 96;
const PICTURE_SIZE = 64;
const MAX_LEVELS_UP = 3;
const MAX_PICTURES = 100;
const RETRY_MILLIS = 15_000;

/** In lower case and without accents, as LayerGroups in the mod does it. */
const simplify = text => text.normalize('NFD').replace(/\p{M}+/gu, '').toLowerCase();

export class Layers {
	/** The layers there are by their ids, their categories, what those of a country are found by, and the layers on the map: [{layer, visible}]. */
	all = new Map();
	categories = [];
	places = {};
	stack = [];
	/** The ids of the favourites, which are the game's own. */
	favorites = [];
	/** The row held with the mouse: {index, from, height, moved, to}. */
	drag = null;
	highlighted = -1;
	/** The id of the only category listed, or null for all. */
	category = null;
	/** What the game says about where the player is and what is on screen: {groups, covering, showing}; see WebMap.layersNear in the mod. */
	near = {groups: [], covering: {}, showing: null};
	/** The place that was asked for, and the one the pictures are of. */
	asked = null;
	place = null;
	/** Countries of the folded groups that were opened. */
	unfolded = new Set();
	/** The pictures' tiles by source and tile: promises of an image, or of null. */
	pictures = new Map();

	/**
	 * @param list     where to show the layers on the map
	 * @param panel    where to show the menu
	 * @param text     looks up one of the game's texts
	 * @param act      sends something to the game and shows if it fails
	 * @param onChange called when other layers are shown, or in another order
	 * @param onOpen   called when the menu opens
	 */
	constructor(list, panel, text, act, onChange, onOpen) {
		this.list = list;
		this.panel = panel;
		this.text = text;
		this.act = act;
		this.onChange = onChange;
		this.onOpen = onOpen;
		this.search = el('input', {type: 'text', spellcheck: false, autocomplete: 'off'});
		this.search.addEventListener('input', () => this.#select(this.category));
		this.categoryList = el('div', {className: 'chips'});
		this.found = el('div', {className: 'list'});
		panel.addEventListener('keydown', event => this.#keyPressed(event));
		// Clicking a layer leaves the search field as it was, as in the game.
		panel.addEventListener('mousedown', event => event.target.closest('button, .item, .fold') && event.preventDefault());
		// What fits is only known once they are shown, in the game's font.
		const shorten = () => [this.list, this.found].forEach(list => this.#shorten(list));
		const resized = new ResizeObserver(shorten);
		[this.list, this.found].forEach(list => resized.observe(list));
		document.fonts.load('16px Minecraft').then(shorten, () => {});
	}

	/** Layers on the map that aren't hidden. */
	get visible() {
		return this.stack.filter(entry => entry.visible).map(entry => entry.layer);
	}

	/** The page has its own layers, as another screen may want another map: the game's, until they are changed here. */
	start({layers, categories, places, stack}) {
		this.all = new Map(layers.map(layer => [layer.id, layer]));
		this.categories = categories;
		this.places = places;
		const stored = JSON.parse(localStorage.getItem(STORED) ?? 'null') ?? stack;
		this.stack = stored.map(({id, visible}) => ({layer: this.all.get(id), visible})).filter(({layer}) => layer);
		this.asked = null; // other layers, or another language
		this.pictures.clear();
		this.#showStack();
		if (this.isOpen) {
			this.#showPanel();
		}
	}

	/** Every time the map is drawn: asks the game what is near the player when they or the map have moved. Without a player, the map's centre stands in. */
	async look(view, player) {
		const place = {...view.place(), ...player && {lat: player.lat, lon: player.lon}};
		if (this.looking || this.asked && Object.keys(place).every(key => place[key] === this.asked[key])) {
			return;
		}
		this.looking = true;
		this.asked = place;
		try {
			const before = this.near;
			this.near = await get(`map/layers/near?${new URLSearchParams(place)}`);
			const changed = part => JSON.stringify(this.near[part]) !== JSON.stringify(before[part]);
			if (place.lat !== this.place?.lat || place.lon !== this.place?.lon || changed('covering')) {
				this.place = place;
				this.#fillAll();
			}
			if (changed('showing')) {
				this.stale = true;
			}
			if (this.stale && !this.drag) {
				this.#showStack();
			}
			if (this.isOpen && changed('groups')) {
				this.#showFound();
			}
		} catch (error) {
			console.warn(`Layers: ${error.message}`);
			this.asked = null;
		}
		setTimeout(() => {
			this.looking = false;
			this.onChange(); // it may have moved on in the meantime
		}, STEP_MILLIS);
	}

	/** With each report from the game. */
	update({favoriteLayers = this.favorites}) {
		if (favoriteLayers.join('\n') !== this.favorites.join('\n')) {
			this.favorites = favoriteLayers;
			this.asked = null; // they are a group of their own
			this.onChange();
			if (this.isOpen) {
				this.#showFound();
			}
		}
	}

	#change(stack) {
		this.stack = stack;
		localStorage.setItem(STORED, JSON.stringify(stack.map(({layer, visible}) => ({id: layer.id, visible}))));
		this.#showStack();
		if (this.isOpen) {
			this.#showFound();
		}
		this.onChange();
	}

	#move(from, to) {
		if (to >= 0 && to < this.stack.length && to !== from) {
			const stack = this.stack.toSpliced(from, 1);
			this.#change(stack.toSpliced(to, 0, this.stack[from]));
		}
	}

	// What a layer is, the same in both lists: LayerPainter in the mod

	/** Its picture, title and details. */
	#about(layer, {title, shortTitle, details}) {
		const name = el('span', {className: 'name'}, el('span', {className: 'title'}, title),
			// Those that don't fit wrap into a second line, which isn't shown.
			details.length > 0 ? el('small', {}, ...details.map(detail => el('span', {}, detail))) : null);
		if (shortTitle !== title) {
			name.firstChild.dataset.short = shortTitle;
		}
		return [this.#picture(layer), name];
	}

	/** Shortens the titles that have a shorter form and don't fit, once they are on the page. */
	#shorten(list) {
		list.querySelectorAll('[data-short]').forEach(title => {
			if (title.scrollWidth > title.clientWidth) {
				title.textContent = title.dataset.short;
			}
		});
	}

	/** What the layer shows where the player is; an icon until that is loaded, or if it has nothing there. */
	#picture(layer) {
		const picture = el('span', {className: 'picture'}, glyph(layer.category.toLowerCase()));
		picture.setAttribute('aria-hidden', true);
		picture.dataset.layer = layer.id;
		this.#fill(picture);
		return picture;
	}

	/** Again for where the player is now. The menu's are made when it opens. */
	#fillAll() {
		[this.list, ...this.isOpen ? [this.found] : []].forEach(list =>
			list.querySelectorAll('.picture').forEach(picture => this.#fill(picture)));
	}

	/** Draws a picture for where the player is now, from the first source that has one; the one before stays until that is loaded. */
	async #fill(picture) {
		const {place} = this;
		const layer = this.all.get(picture.dataset.layer);
		for (const number of this.near.covering[layer?.id] ?? []) {
			const source = layer.sources[number];
			const found = source && await this.#tile(source, source.pictureZoom, MAX_LEVELS_UP);
			if (place !== this.place) {
				return;
			}
			if (found) {
				const canvas = el('canvas', {width: PICTURE_SIZE, height: PICTURE_SIZE});
				const {image, left, top} = found;
				canvas.getContext('2d').drawImage(image, left, top, PICTURE_PIXELS, PICTURE_PIXELS, 0, 0, PICTURE_SIZE, PICTURE_SIZE);
				// Over the icon, which stays visible where a tile is empty.
				picture.replaceChildren(glyph(layer.category.toLowerCase()), canvas);
				return;
			}
		}
		picture.querySelector('canvas')?.remove();
	}

	/** The tile of the pictures' place, or one further up: {image, left, top: the part around the place}; null if there is none. */
	async #tile(source, z, levels) {
		const x = mercatorX(this.place.lon) * 2 ** z;
		const y = mercatorY(this.place.lat) * 2 ** z;
		const key = {z, x: Math.floor(x), y: Math.floor(y)};
		const id = `${source.id}/${z}/${key.x}/${key.y}`;
		if (!this.pictures.has(id)) {
			if (this.pictures.size >= MAX_PICTURES) {
				this.pictures.clear();
			}
			this.pictures.set(id, loadTile(source, key).catch(() => ({state: 'missing', retry: true})));
			this.pictures.get(id).then(({retry}) => {
				if (retry) {
					setTimeout(() => {
						this.pictures.delete(id);
						this.#fillAll();
					}, RETRY_MILLIS);
				}
			});
		}
		const {state, image} = await this.pictures.get(id);
		if (!image) {
			return state === 'notFound' && levels > 0 && z > source.minZoom ? this.#tile(source, z - 1, levels - 1) : null;
		}
		const start = part => Math.max(0, Math.min(TILE_SIZE - PICTURE_PIXELS, part * TILE_SIZE - PICTURE_PIXELS / 2));
		return {image, left: start(x - key.x), top: start(y - key.y)};
	}

	// The layers on the map

	#showStack() {
		// The same button of the same layer is focused afterwards, so it can be pressed again from the keyboard.
		const focused = this.list.contains(document.activeElement) ? document.activeElement : null;
		const row = focused?.closest('.layer');
		const place = row ? [...row.parentElement.children].indexOf(row) : -1;
		this.drag = null;
		this.stale = false;

		this.add = el('button', {className: 'add', onclick: () => this.toggle()}, glyph('plus'), this.text('layers.add'));
		this.add.setAttribute('aria-expanded', this.isOpen);
		this.rows = this.stack.map((entry, i) => this.#row(entry, i));
		this.list.replaceChildren(...section('layer', this.text('sidebar.layer'), this.add,
			...this.rows.length > 0 ? [el('div', {}, ...this.rows)] : [el('div', {className: 'empty'}, this.text('layers.empty'))]));
		this.#shorten(this.list);

		if (row) {
			const now = this.rows.find(other => other.dataset.id === row.dataset.id) ?? this.rows[Math.min(place, this.rows.length - 1)];
			(now?.querySelector(focused.className === 'remove' ? '.remove' : '.toggle') ?? this.add).focus();
		} else if (focused) {
			(focused.className === 'add' ? this.add : this.list.querySelector('.section-title')).focus();
		}
	}

	#row({layer, visible}, index) {
		const grip = el('span', {className: 'grip', title: this.text('layers.drag')}, glyph('grip'));
		const eye = el('span', {className: 'eye', title: this.text(visible ? 'layers.hide' : 'layers.show')}, glyph(visible ? 'eye' : 'eyeClosed'));
		[grip, eye].forEach(icon => icon.setAttribute('aria-hidden', true));
		const shows = this.near.showing?.includes(layer.id) ?? true;
		const {label} = layer;
		const toggle = el('button', {className: 'toggle', title: [label.title, label.details.join(' · '), shows ? '' : this.text('layers.nothing_here')]
			.filter(Boolean).join('\n')}, grip, eye, ...this.#about(layer, label));
		toggle.setAttribute('role', 'checkbox');
		toggle.setAttribute('aria-checked', visible);
		toggle.setAttribute('aria-keyshortcuts', 'Alt+ArrowUp Alt+ArrowDown');
		let dragged = false;
		toggle.onclick = () => {
			if (!dragged) {
				this.#change(this.stack.with(index, {layer, visible: !visible}));
			}
		};
		toggle.onkeydown = event => {
			if (event.altKey && (event.key === 'ArrowUp' || event.key === 'ArrowDown')) {
				event.preventDefault();
				this.#move(index, index + (event.key === 'ArrowUp' ? -1 : 1));
			}
		};
		toggle.onpointerdown = event => {
			dragged = false;
			if (event.button === 0) {
				toggle.setPointerCapture(event.pointerId);
				this.drag = {index, from: event.clientY, height: row.offsetHeight, moved: false, to: index};
			}
		};
		toggle.onpointermove = event => {
			if (this.drag) {
				this.#dragTo(event.clientY - this.drag.from);
				dragged ||= this.drag.moved;
			}
		};
		toggle.onpointerup = () => {
			const {to = index} = this.drag ?? {};
			this.cancelDrag();
			this.#move(index, to);
		};
		toggle.onpointercancel = () => this.cancelDrag();
		const remove = el('button', {className: 'remove', title: this.text('layers.remove'),
			onclick: () => this.#change(this.stack.toSpliced(index, 1))}, glyph('delete'));
		const row = el('div', {className: visible && shows ? 'layer' : 'layer off'}, toggle, remove);
		row.dataset.id = layer.id;
		return row;
	}

	/** The held row follows the mouse, and the others make room where it would go. */
	#dragTo(distance) {
		const {drag, rows} = this;
		if (!drag.moved && Math.abs(distance) < DRAG_THRESHOLD) {
			return;
		}
		drag.moved = true;
		const {index, height} = drag;
		const offset = Math.max(-index * height, Math.min((rows.length - 1 - index) * height, distance));
		drag.to = index + Math.round(offset / height);
		rows.forEach((row, i) => {
			const shift = i === index ? offset : i > index && i <= drag.to ? -height : i < index && i >= drag.to ? height : 0;
			row.style.transform = shift ? `translateY(${shift}px)` : '';
			row.classList.toggle('dragged', i === index);
		});
	}

	/** @return whether a layer was being dragged */
	cancelDrag() {
		const moved = Boolean(this.drag?.moved);
		this.drag = null;
		this.rows?.forEach(row => {
			row.style.transform = '';
			row.classList.remove('dragged');
		});
		return moved;
	}

	// The menu that adds layers

	get isOpen() {
		return !this.panel.hidden;
	}

	toggle() {
		if (this.isOpen) {
			this.close();
			return;
		}
		this.onOpen();
		this.panel.hidden = false;
		this.add.setAttribute('aria-expanded', true);
		this.search.value = '';
		this.highlighted = -1;
		this.category = null;
		this.unfolded.clear();
		this.#showPanel();
	}

	close() {
		if (this.isOpen) {
			const focused = this.panel.contains(document.activeElement);
			this.panel.hidden = true;
			this.add.setAttribute('aria-expanded', false);
			if (focused) {
				this.add.focus();
			}
		}
	}

	#showPanel() {
		const focused = document.activeElement === this.search;
		this.panel.setAttribute('aria-label', this.text('layers.add'));
		this.search.placeholder = this.text('layers.search_hint');
		this.panel.replaceChildren(el('div', {className: 'top'}, el('div', {className: 'row'}, this.search,
			el('button', {className: 'close', title: this.text('commands.close'), onclick: () => this.close()}, glyph('delete'))), this.categoryList), this.found);
		this.#showFound();
		if (focused) {
			this.search.focus();
		}
	}

	#select(category) {
		this.category = category;
		this.highlighted = -1;
		this.#showFound();
		this.found.scrollTop = 0;
	}

	/** The groups with the layers the search finds: LayerGroups.find in the mod. */
	#matching() {
		const groups = this.near.groups.map(group => ({...group, layers: group.layers.map(id => this.all.get(id)).filter(Boolean)}));
		const words = simplify(this.search.value).split(/\s+/).filter(Boolean);
		if (words.length === 0 && this.category === null) {
			return groups;
		}
		return groups.map(group => ({...group, layers: group.layers.filter(layer => {
			// By the country they are listed under, or else all of their own.
			const about = [layer.search, ...(group.country ? [group.country] : layer.countries).map(country => this.places[country])].join(' ');
			return (this.category === null || layer.category === this.category) && words.every(word => about.includes(word));
		})})).filter(({layers}) => layers.length > 0);
	}

	/** "All", and every category that has layers. */
	#showCategories() {
		const focused = [...this.categoryList.children].indexOf(document.activeElement);
		this.categoryList.replaceChildren(...[{id: null, title: this.text('layers.category.all')}, ...this.categories].map(category => {
			const button = el('button', {onclick: () => this.#select(category.id)}, category.title);
			button.setAttribute('aria-pressed', category.id === this.category);
			return button;
		}));
		this.categoryList.children[focused]?.focus();
	}

	/**
	 * The layers to list, by place, what is here first. Groups further away are folded up, except in a search. Layers on the
	 * map are ticked; a click removes them again.
	 */
	#showFound() {
		this.#showCategories();
		const searching = this.search.value.trim() !== '';
		const rows = this.#matching().flatMap(group => {
			const folds = group.folded && !searching;
			const open = !folds || this.unfolded.has(group.country);
			return [
				this.#groupTitle(group, folds, open),
				...group.layers.length === 0 ? [el('div', {className: 'dim nothing'}, this.text('layers.none_here'))] : [],
				...open ? group.layers.map(layer => this.#foundRow(layer, group.saysPlace)) : []
			];
		});
		const {scrollTop} = this.found;
		this.found.replaceChildren(...rows.length > 0 ? rows : [el('div', {className: 'dim empty'}, this.text('commands.empty.search'))]);
		this.found.scrollTop = scrollTop;
		this.#shorten(this.found);
		this.#highlight();
	}

	#groupTitle({country, title, away, here, layers}, folds, open) {
		const note = el('span', {className: here ? 'note here' : 'note'}, folds ? layers.length : away);
		if (!folds) {
			return el('div', {className: 'group'}, title, note);
		}
		const button = el('div', {className: 'group fold', onclick: () => {
			if (!this.unfolded.delete(country)) {
				this.unfolded.add(country);
			}
			this.#showFound();
		}}, title, note);
		button.setAttribute('role', 'button');
		button.setAttribute('aria-expanded', open);
		return button;
	}

	#foundRow(layer, underPlace) {
		const favorite = this.favorites.includes(layer.id);
		const favoriteStar = star(favorite, this.text(favorite ? 'commands.unfavorite' : 'commands.favorite'),
			() => this.act('map/layers/favorite', {id: layer.id, favorite: !favorite})); // shown with the game's next report
		const added = this.stack.some(entry => entry.layer === layer);
		const label = underPlace ? layer.labelUnderPlace : layer.label;
		return el('div', {className: added ? 'item added' : 'item', title: added ? this.text('layers.remove') : '', onclick: () => {
			this.#change(added ? this.stack.filter(entry => entry.layer !== layer) : [{layer, visible: true}, ...this.stack]);
		}}, ...this.#about(layer, label), favoriteStar, glyph(added ? 'check' : 'plus'));
	}

	/** What the keyboard can pick. */
	#items() {
		return [...this.found.querySelectorAll('.item, .fold')];
	}

	#highlight() {
		this.#items().forEach((row, i) => row.classList.toggle('highlighted', i === this.highlighted));
	}

	#keyPressed(event) {
		// Typing isn't for the map.
		event.stopPropagation();
		if (event.key === 'Escape') {
			this.close();
			return;
		}
		if (event.target !== this.search) {
			return;
		}
		const items = this.#items();
		if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
			event.preventDefault();
			this.highlighted = Math.max(0, Math.min(items.length - 1, this.highlighted + (event.key === 'ArrowDown' ? 1 : -1)));
			this.#highlight();
			items[this.highlighted]?.scrollIntoView({block: 'nearest'});
		} else if (event.key === 'Enter' || event.key === 'Tab' && !event.shiftKey && items.length > 0) {
			event.preventDefault();
			// Without a highlight only to add.
			(items[this.highlighted] ?? items.find(row => row.matches('.item:not(.added)')))?.click();
		}
	}
}
