// The map in the browser: shows what the mod reports about the game, and sends back what is done on the map.
import {ApiError, get, image, post} from './api.js';
import {MapView} from './view.js';
import {TileStore} from './tiles.js';
import {CommandPanel} from './panel.js';
import {patternOf} from './commandtext.js';
import {el, setTip} from './dom.js';
import {setMapTip} from './tooltip.js';
import {Layers} from './layers.js';
import {Settings} from './sidebar.js';
import {BlockGeometry, JourneyMapRegions, drawGrid} from './overlays.js';
import {drawText, layoutText, onTextLoaded, setFontRevision, textElements} from './text.js';

const POLL_MILLIS = 100;
const RECONNECT_MILLIS = 1000;
const HEAD_RETRY_MILLIS = 2000;
const FAILURE_MILLIS = 6000;
const SCROLL_ZOOM_STEP = 0.5;
const KEY_ZOOM_STEP = 1;
/** Drawn sizes in CSS pixels: the in-game map's at GUI scale 2. */
const ARROW_SIZE = 40;
const HOVER_RADIUS = 9;
const LINE_WIDTH = 2;
const GUI_SCALE = 2;
const SCALE_BAR_MAX = 160;
// If the credits need more lines, the sources' short ones are shown.
const MAX_CREDIT_LINES = 4;
const NOTICE_GAP = 16;
const EDGE = '#101010';
const EDGE_ALPHA = 0.69;
const MAC = navigator.platform.startsWith('Mac');
const CTRL = MAC ? 'Cmd' : 'Ctrl';

const $ = id => document.getElementById(id);
const canvas = $('map');
const context = canvas.getContext('2d', {alpha: false});

let info = null;
let state = {players: []};
/** null while the game answers, else the text saying what's wrong. */
let problem = null;
let view = null;
let follow = true;
/** The player's position on screen eases between the game's reports: {from, to, at}. */
let motion = null;
let mouse = null;
let hovered = null;
/** What the pressed mouse button does: {pan: true} or {marker}, with where it started. */
let press = null;
/** The selection to show while a point is dragged, and until the game's own has caught up. */
let preview = null;
let menuTarget = null;
/** Why the last thing done here failed: {text, until}. The game doesn't know of it, so it has no notice for it. */
let failure = null;
/** The notice on the page: made again only when it changes. */
let shownNotice = null;
let creditsMeasured = '';

const ratio = () => window.devicePixelRatio || 1;
const text = key => info?.texts[key] ?? '';

/** Writing the same text again would still count as a change to the page. */
function setText(element, value) {
	if (element.textContent !== value) {
		element.textContent = value;
	}
}

// Drawing: only when something changed.

let drawQueued = false;
function redraw() {
	if (!drawQueued) {
		drawQueued = true;
		requestAnimationFrame(() => {
			drawQueued = false;
			draw();
		});
	}
}

const tiles = new TileStore(redraw);
// There is only room for one panel.
const panel = new CommandPanel($('panel'), text, act, () => layers.close());
const layers = new Layers($('layers'), $('layer-panel'), text, act, redraw, () => panel.close());
const settings = new Settings($('settings'), act);
const journeyMap = new JourneyMapRegions(redraw);
onTextLoaded(() => {
	shownNotice = null;
	updateNotice();
	redraw();
});

function draw() {
	if (!view) {
		return;
	}
	const width = Math.round(canvas.clientWidth * ratio());
	const height = Math.round(canvas.clientHeight * ratio());
	if (canvas.width !== width || canvas.height !== height) {
		canvas.width = width;
		canvas.height = height;
	}
	view.width = width;
	view.height = height;
	const player = playerNow();
	if (follow && player) {
		view.setCenter(player);
	}

	context.fillStyle = '#ddd8d0';
	context.fillRect(0, 0, width, height);
	const shown = tiles.draw(context, view, layers.visible);
	layers.look(view, player);

	const geometry = state.blocks && new BlockGeometry(view, state.blocks);
	if (geometry && state.journeyMap) {
		journeyMap.draw(context, view, geometry, state.journeyMap.opacity);
	}
	if (geometry && state.grid) {
		drawGrid(context, geometry, state.grid);
	}
	drawSelection();
	drawPlayers();
	if (player) {
		drawPlayer(player);
	}
	if (menuTarget) {
		drawPin(menuTarget);
	}
	updateScale();
	showCredits(shown);
	$('center').setAttribute('aria-pressed', follow);
}

function showCredits(shown) {
	const credits = of => [...new Set(shown.map(of).filter(Boolean))].join(' | ');
	const full = credits(source => source.attribution);
	const measured = `${canvas.clientWidth} ${full}`;
	if (measured === creditsMeasured) {
		return;
	}
	creditsMeasured = measured;
	const element = $('credits');
	element.textContent = full;
	const style = getComputedStyle(element);
	if (element.clientHeight - parseFloat(style.paddingTop) - parseFloat(style.paddingBottom) > MAX_CREDIT_LINES * parseFloat(style.lineHeight)) {
		element.textContent = credits(source => source.shortAttribution);
	}
}

function playerNow() {
	if (!motion) {
		return null;
	}
	const {from, to, at} = motion;
	const t = Math.min(1, (performance.now() - at) / POLL_MILLIS);
	if (t < 1) {
		redraw();
	}
	const mix = (a, b) => a + (b - a) * t;
	const turn = ((to.heading - from.heading) % 360 + 540) % 360 - 180;
	return {lat: mix(from.lat, to.lat), lon: mix(from.lon, to.lon),
		heading: Number.isFinite(turn) ? from.heading + turn * t : to.heading};
}

function movePlayer(to) {
	if (!to) {
		motion = null;
		return;
	}
	const from = playerNow();
	// Far away: teleported, so no gliding there.
	const near = from && Math.abs(from.lat - to.lat) < 0.002 && Math.abs(from.lon - to.lon) < 0.002;
	const still = from && from.lat === to.lat && from.lon === to.lon && from.heading === to.heading;
	motion = {from: near ? from : to, to, at: still ? -Infinity : performance.now()};
}

function images(...names) {
	return names.map(name => {
		const image = new Image();
		image.onload = redraw;
		image.src = `icon/${name}.png`;
		return image;
	});
}
const [arrow, dot] = images('player_arrow', 'player_dot');

function drawPlayer(player) {
	const [x, y] = view.toScreen(player);
	const known = Number.isFinite(player.heading);
	const size = ARROW_SIZE * ratio();
	context.save();
	context.translate(x, y);
	if (known) {
		context.rotate(player.heading * Math.PI / 180);
	}
	context.drawImage(known ? arrow : dot, -size / 2, -size / 2, size, size);
	context.restore();
}

/** Players' heads by id: {skin, bitmap, retry: whether to ask again}. */
const heads = new Map();

/** The player's head, asked for when it is new or has changed; until then the last one, or null. */
function headOf({id, skin}) {
	const head = heads.get(id);
	if (!head || head.skin !== skin || head.retry) {
		const next = {skin, bitmap: head?.bitmap ?? null, retry: false};
		heads.set(id, next);
		image(`heads/${id}`).then(createImageBitmap).then(bitmap => {
			next.bitmap = bitmap;
			redraw();
		}).catch(error => {
			console.debug(`Head of ${id}: ${error.message}`);
			setTimeout(() => {
				next.retry = true;
				redraw();
			}, HEAD_RETRY_MILLIS);
		});
	}
	return heads.get(id).bitmap;
}

/** A head's side in canvas pixels: whole pixels per skin pixel. The game's sizes are in GUI pixels. */
const headSide = () => Math.max(1, Math.round((state.headSize ?? 12) * GUI_SCALE * ratio() / 8)) * 8;

function drawPlayers() {
	const u = GUI_SCALE * ratio();
	const side = headSide();
	context.font = `${8 * u}px Minecraft, system-ui, sans-serif`;
	for (const player of state.players) {
		const [x, y] = view.toScreen(player);
		const left = Math.round(x - side / 2);
		const top = Math.round(y - side / 2);
		context.fillStyle = 'rgba(0, 0, 0, .75)';
		context.fillRect(left - 1, top - 1, side + 2, side + 2);
		const head = headOf(player);
		if (head) {
			context.imageSmoothingEnabled = false;
			context.drawImage(head, left, top, side, side);
			context.imageSmoothingEnabled = true;
		}
		if (player.name) {
			const name = layoutText(context, player.name, u);
			const textX = Math.round(x - name.width / 2);
			const textY = Math.round(state.namesAbove ? top - 11 * u : top + side + 2 * u);
			context.fillStyle = 'rgba(0, 0, 0, .56)';
			context.fillRect(textX - 2 * u, textY - u, name.width + 3 * u, 10 * u);
			drawText(context, name, textX, textY, u);
		}
	}
}

function playerAt(x, y) {
	return state.players.findLast(player => {
		const [px, py] = view.toScreen(player);
		return Math.max(Math.abs(px - x), Math.abs(py - y)) <= headSide() / 2;
	}) ?? null;
}

function square(x, y, half, border, fill, edge) {
	x = Math.round(x);
	y = Math.round(y);
	context.fillStyle = edge;
	context.fillRect(x - half - border, y - half - border, 2 * (half + border), 2 * (half + border));
	context.fillStyle = fill;
	context.fillRect(x - half, y - half, 2 * half, 2 * half);
}

const shownSelection = () => preview?.selection ?? state.selection;

function drawSelection() {
	const selection = shownSelection();
	if (!selection) {
		return;
	}
	const scale = ratio();
	context.save();
	context.globalAlpha = selection.otherWorld ? 0.55 : 1;
	if (selection.outline.length >= 2) {
		const path = new Path2D();
		selection.outline.forEach(pos => path.lineTo(...view.toScreen(pos)));
		if (selection.closed) {
			path.closePath();
			if (selection.fill) {
				context.save();
				context.globalAlpha *= 0.22;
				context.fillStyle = selection.color;
				context.fill(path, 'evenodd');
				context.restore();
			}
		}
		context.lineJoin = 'miter';
		context.strokeStyle = EDGE;
		context.lineWidth = (LINE_WIDTH + 2) * scale;
		context.save();
		context.globalAlpha *= EDGE_ALPHA;
		context.stroke(path);
		context.restore();
		context.strokeStyle = selection.color;
		context.lineWidth = LINE_WIDTH * scale;
		context.stroke(path);
	}
	// pos1 on top.
	for (const marker of [...selection.markers].sort((a, b) => a.primary - b.primary)) {
		square(...view.toScreen(marker), (marker.primary ? 6 : 4) * scale, 2 * scale, marker.primary ? selection.color : '#ffffff', EDGE);
	}
	context.restore();
}

function drawPin(target) {
	const [x, y] = view.toScreen(target).map(Math.round);
	const u = Math.round(2 * ratio());
	context.fillStyle = '#000000';
	context.fillRect(x - 5 * u, y - u, 11 * u, 3 * u);
	context.fillRect(x - u, y - 5 * u, 3 * u, 11 * u);
	context.fillStyle = '#ffffff';
	context.fillRect(x - 4 * u, y, 9 * u, u);
	context.fillRect(x, y - 4 * u, u, 9 * u);
}

/** A bar of a round length: 1, 2 or 5 × 10ⁿ m. */
function updateScale() {
	const perPixel = view.metersPerPixel() * ratio();
	const max = perPixel * SCALE_BAR_MAX;
	let meters = 10 ** Math.floor(Math.log10(max));
	meters *= meters * 5 <= max ? 5 : meters * 2 <= max ? 2 : 1;
	$('scale-bar').style.width = `${Math.round(meters / perPixel)}px`;
	setText($('scale-label'), meters >= 1000 ? `${meters / 1000} km` : `${meters} m`);
}

// The game's state

async function poll() {
	let wait = POLL_MILLIS;
	try {
		if (!info || problem === text('web.disconnected')) {
			start(await get('map/info'));
		}
		const asked = performance.now();
		const {lat, lon} = view.width ? view.fromScreen(view.width / 2, view.height / 2) : {};
		state = await get(lat === undefined ? 'map/state' : `map/state?lat=${lat}&lon=${lon}`);
		if (state.info !== info.revision) {
			start(await get('map/info')); // the config was reloaded, or the language changed
		}
		setFontRevision(state.fonts);
		problem = null;
		movePlayer(state.player);
		if (preview?.doneAt && preview.doneAt < asked) {
			preview = null;
		}
	} catch (error) {
		// An answer, but not in time: the game is loading, say.
		const busy = error instanceof ApiError;
		problem = text(busy ? 'web.busy' : 'web.disconnected') || 'No connection to Minecraft';
		if (!busy) {
			state = {players: []};
			motion = null;
			preview = null;
		}
		wait = RECONNECT_MILLIS;
	}
	updateNotice();
	setAvailable($('undo'), text('commands.undo'), state.undo, `${CTRL}+Z`);
	setAvailable($('redo'), text('commands.redo'), state.redo, `${CTRL}+Shift+Z`);
	setAvailable($('selection-type'), text('map.selection_type'), state.selectionType);
	setAvailable($('selection-clear'), text('map.selection_clear'), state.selectionType, 'C');
	setAvailable($('selection-remove-point'), text('map.selection_remove_point'), state.removePoint, 'Backspace');
	panel.update(state);
	settings.update(state.settings);
	layers.update(state);
	if (!state.journeyMap && journeyMap.folder) {
		journeyMap.clear();
	}
	updateHover();
	redraw();
	setTimeout(poll, wait);
}

function updateNotice() {
	if (failure && failure.until < Date.now()) {
		failure = null;
	}
	const own = problem ?? failure?.text;
	const notice = own ? {runs: [[own, null]], error: true} : state.notice ?? (state.unavailable && {runs: [[state.unavailable, null]]});
	const element = $('notice');
	// The text stays while it fades out.
	element.classList.toggle('gone', !notice);
	if (notice) {
		const content = JSON.stringify(notice);
		if (content !== shownNotice) {
			shownNotice = content;
			element.replaceChildren(...textElements(notice.runs, notice.error ? '#ff8080' : '#ffffff'));
		}
		element.classList.toggle('error', Boolean(notice.error));
		placeNotice(element);
	}
}

/** Between the buttons of the top row; if it doesn't fit there, below them (and an open panel). */
function placeNotice(element) {
	const left = $('redo').getBoundingClientRect().right + NOTICE_GAP;
	const right = $('sidebar-toggle').getBoundingClientRect().left - NOTICE_GAP;
	const width = element.offsetWidth;
	const fits = width <= right - left;
	const x = (innerWidth - width) / 2;
	element.style.left = `${Math.round(fits ? Math.max(left, Math.min(x, right - width)) : Math.max(0, x))}px`;
	const under = panel.isOpen ? $('panel') : layers.isOpen ? $('layer-panel') : $('toolbar');
	element.style.top = fits ? '' : `${under.getBoundingClientRect().bottom + NOTICE_GAP / 2}px`;
}

/** Shows a button as usable, or says why it isn't. */
function setAvailable(button, name, availability, key) {
	const enabled = Boolean(availability?.enabled);
	button.setAttribute('aria-disabled', !enabled);
	setTip(button, availability?.reason ? `${name}\n${availability.reason}` : name, key);
}

/** With the layers and texts: on the first connection, after each reconnection, and when they changed. */
function start(newInfo) {
	info = newInfo;
	document.title = `${text('map.title')} - Pantograph`;
	for (const [id, key, shortcut] of [['zoom-in', 'map.zoom_in', '+'], ['zoom-out', 'map.zoom_out', '-'], ['center', 'map.center'], ['commands', 'commands.panel'], ['sidebar-toggle', 'map.sidebar']]) {
		setTip($(id), text(key), shortcut);
	}
	const zoom = view?.zoom ?? (Number(localStorage.getItem('zoom')) || info.defaultZoom);
	const old = view;
	view = new MapView(zoom, 2, info.maxZoom);
	if (old) {
		view.centerX = old.centerX;
		view.centerY = old.centerY;
		view.width = old.width;
		view.height = old.height;
	}
	tiles.clear();
	settings.revision = null;
	layers.start(info);
}

/** Runs something in the game. How it went is shown by the game's own notice, which comes with the state; or why it couldn't. */
async function act(path, body) {
	failure = null;
	let answer = null;
	let reason = null;
	try {
		answer = await post(path, body);
		reason = answer.ok ? null : answer.message;
	} catch (error) {
		console.warn(`${path}: ${error.message}`);
		reason = error.status === 409 ? text('web.changed') : error instanceof ApiError ? error.message : text('web.disconnected');
	}
	if (reason) {
		failure = {text: reason, until: Date.now() + FAILURE_MILLIS};
		updateNotice();
	}
	return answer;
}

function run(command) {
	return act('map/commands/run', {command});
}

// Mouse

const position = event => [event.clientX * ratio(), event.clientY * ratio()];

function markerAt(x, y) {
	const radius = HOVER_RADIUS * ratio();
	return (shownSelection()?.markers ?? []).filter(marker => {
		const [mx, my] = view.toScreen(marker);
		return Math.abs(mx - x) <= radius && Math.abs(my - y) <= radius;
	}).sort((a, b) => b.primary - a.primary)[0] ?? null;
}

function updateHover() {
	const over = view && mouse && !press && $('menu').hidden;
	const player = over ? playerAt(...mouse) : null;
	hovered = over && !player ? markerAt(...mouse) : null;
	const movable = hovered && shownSelection().movable;
	canvas.style.cursor = press ? 'grabbing' : movable ? 'move' : 'default';
	setMapTip((player ?? hovered)?.tooltip ?? null);
}

canvas.addEventListener('pointerdown', event => {
	// Ctrl+click on a Mac is a right-click: it opens the menu.
	if (event.button !== 0 || !view || MAC && event.ctrlKey) {
		return;
	}
	canvas.setPointerCapture(event.pointerId);
	const at = position(event);
	const marker = shownSelection()?.movable && !preview ? markerAt(...at) : null;
	press = {marker, at, moved: false};
	mouse = at;
	updateHover();
});

canvas.addEventListener('pointermove', event => {
	const at = position(event);
	mouse = at;
	if (press?.marker) {
		if (press.moved || Math.hypot(at[0] - press.at[0], at[1] - press.at[1]) > 3 * ratio()) {
			press.moved = true;
			dragMarker(press, view.fromScreen(...at));
		}
	} else if (press) {
		const [dx, dy] = [at[0] - press.at[0], at[1] - press.at[1]];
		if (press.moved || Math.hypot(dx, dy) > 2 * ratio()) {
			press.moved = true;
			press.at = at;
			follow = false;
			view.pan(dx, dy);
			redraw();
		}
	}
	updateHover();
});

canvas.addEventListener('pointerup', event => {
	if (event.button !== 0 || !press) {
		return;
	}
	const released = press;
	press = null;
	if (released.marker && released.moved) {
		dropMarker(released, view.fromScreen(...position(event)));
	}
	updateHover();
});

canvas.addEventListener('pointercancel', cancelPress);
canvas.addEventListener('pointerleave', () => {
	mouse = null;
	updateHover();
});

function cancelPress() {
	if (press?.marker) {
		preview = null;
		redraw();
	}
	press = null;
	updateHover();
}

const moveOf = (marker, target) => ({index: marker.index, x: marker.x, z: marker.z, lat: target.lat, lon: target.lon});

/**
 * Shows the selection with the point at the mouse. The game works out how that looks (on whole blocks, in its projection);
 * one request at a time, always for the latest spot.
 */
async function dragMarker(drag, target) {
	drag.target = target;
	if (drag.asking) {
		return;
	}
	drag.asking = true;
	while (drag.target && press === drag) {
		const next = drag.target;
		drag.target = null;
		try {
			const answer = await post('map/selection/preview', moveOf(drag.marker, next));
			if (press === drag) {
				preview = {selection: answer.selection};
				redraw();
			}
		} catch (error) {
			if (press === drag && error.status === 409) {
				cancelPress(); // the selection changed in the game
			}
		}
	}
	drag.asking = false;
}

async function dropMarker(drag, target) {
	const dropped = preview ?? {};
	preview = dropped;
	await act('map/selection/move', moveOf(drag.marker, target));
	// The game now shows the point at its new block itself, or back where it was: until its next report, keep ours.
	dropped.doneAt = performance.now();
}

function zoomAt(x, y, delta) {
	if (!view) {
		return;
	}
	closeMenu();
	// While following the player, zoom on the player.
	view.zoomAround(follow ? view.width / 2 : x, follow ? view.height / 2 : y, delta);
	localStorage.setItem('zoom', view.zoom);
	redraw();
}

const zoomCentered = delta => view && zoomAt(view.width / 2, view.height / 2, delta);

canvas.addEventListener('wheel', event => {
	event.preventDefault();
	// A wheel notch is about 100 pixels or 3 lines; touchpads send many small steps.
	const notches = event.deltaY / (event.deltaMode === 0 ? 100 : 3);
	zoomAt(...position(event), -Math.max(-2, Math.min(2, notches)) * SCROLL_ZOOM_STEP);
}, {passive: false});

canvas.addEventListener('dblclick', event => zoomAt(...position(event), KEY_ZOOM_STEP));

// Right-click menu

function closeMenu() {
	if (!$('menu').hidden || menuTarget) {
		$('menu').hidden = true;
		menuTarget = null;
		redraw();
	}
}

canvas.addEventListener('contextmenu', async event => {
	event.preventDefault();
	if (!view || press) {
		return;
	}
	const target = view.fromScreen(...position(event));
	menuTarget = target;
	redraw();
	let actions, sites, commands;
	try {
		[{actions, sites}, {commands}] = await Promise.all([get(`actions?lat=${target.lat}&lon=${target.lon}`), get('map/commands')]);
	} catch (error) {
		if (menuTarget === target) {
			closeMenu();
		}
		return;
	}
	if (menuTarget !== target) {
		return; // closed, or opened elsewhere meanwhile
	}
	const entries = [menuTitle(`${target.lat.toFixed(6)}, ${target.lon.toFixed(6)}`)];
	for (const action of actions) {
		entries.push(menuEntry(text(`menu.${action.id}`), action, async () => {
			const result = await act(`actions/${action.id}`, target);
			if (action.id === 'teleport' && result?.ok) {
				follow = true;
			}
		}));
	}
	entries.push(openInEntry(sites));
	if (commands.length > 0) {
		const title = menuTitle(text('commands.menu.header'));
		title.classList.add('later');
		entries.push(title, ...commands.map(command => {
			const entry = menuEntry(command.name, command, () => run(command.command));
			setTip(entry, command.reason ? `${command.command}\n${command.reason}` : command.command);
			if (panel.blocks.list.length > 0) { // else they are still loading
				entry.prepend(panel.blocks.icon(patternOf(command.command)));
			}
			return entry;
		}));
	}
	entries.push(menuEntry(text('commands.menu.all'), {enabled: true}, () => panel.open('commands')));
	showMenu(entries, event.clientX, event.clientY);
});

function showMenu(entries, x, y) {
	const menu = $('menu');
	menu.replaceChildren(...entries);
	menu.hidden = false;
	menu.style.left = `${Math.max(0, Math.min(x, innerWidth - menu.offsetWidth))}px`;
	menu.style.top = `${Math.max(0, Math.min(y, innerHeight - menu.offsetHeight))}px`;
	updateHover();
}

const menuTitle = label => el('div', {className: 'title'}, label);

function menuEntry(label, availability, action) {
	const button = el('button', {title: availability.reason}, label);
	button.setAttribute('role', 'menuitem');
	button.setAttribute('aria-disabled', !availability.enabled);
	button.onclick = () => {
		if (availability.enabled) {
			closeMenu();
			action();
		}
	};
	return button;
}

/** "Open in…" with the map sites beside it, on hover or click. */
function openInEntry(links) {
	const sites = el('div', {className: 'panel submenu'}, ...links.map(({name, url}) => {
		const link = el('a', {href: url, target: '_blank', rel: 'noopener noreferrer', onclick: closeMenu}, name);
		link.setAttribute('role', 'menuitem');
		return link;
	}));
	const entry = el('button', {className: 'opens'}, text('menu.open_in'));
	entry.setAttribute('role', 'menuitem');
	entry.setAttribute('aria-haspopup', 'menu');
	const group = el('div', {className: 'with-submenu'}, entry, sites);
	group.onpointerenter = () => {
		// On the other side if there is no room.
		group.classList.toggle('left', group.getBoundingClientRect().right + sites.offsetWidth > innerWidth);
	};
	return group;
}

$('menu').addEventListener('contextmenu', event => event.preventDefault());

// A click elsewhere closes the menu and does what it would have done anyway; the button that opened it toggles it.
document.addEventListener('pointerdown', event => {
	if (!event.target.closest('#menu, #selection-type')) {
		closeMenu();
	}
}, true);

// Buttons and keys

function onButton(id, action) {
	$(id).onclick = () => {
		if ($(id).getAttribute('aria-disabled') !== 'true') {
			action();
		}
	};
}

onButton('undo', () => run('//undo'));
onButton('redo', () => run('//redo'));
onButton('selection-clear', () => act('map/selection/clear', {}));
onButton('selection-remove-point', () => act('map/selection/remove-point', {}));
onButton('commands', () => panel.toggle());
onButton('selection-type', () => {
	const open = !$('menu').hidden && !menuTarget;
	closeMenu();
	if (!open && panel.data) {
		const {left, bottom} = $('selection-type').getBoundingClientRect();
		showMenu([menuTitle(text('map.selection_type')), ...panel.data.selectionTypes.map(type =>
			menuEntry(type.name, {enabled: true}, () => act('map/selection/type', {type: type.id})))], left, bottom + 4);
	}
});
$('zoom-in').onclick = () => zoomCentered(KEY_ZOOM_STEP);
$('zoom-out').onclick = () => zoomCentered(-KEY_ZOOM_STEP);
$('center').onclick = () => {
	follow = true;
	redraw();
};
$('sidebar-toggle').onclick = () => {
	layers.close();
	$('sidebar').hidden = !$('sidebar').hidden;
	document.body.classList.toggle('sidebar-open', !$('sidebar').hidden);
};

document.addEventListener('keydown', event => {
	const ctrl = event.ctrlKey || event.metaKey;
	if (event.key === 'Escape') {
		if (layers.cancelDrag()) {
			return;
		}
		if (press || !$('menu').hidden) {
			cancelPress();
			closeMenu();
		} else if (layers.isOpen) {
			layers.close();
		} else if (panel.isOpen) {
			panel.back();
		}
	} else if (ctrl && !event.altKey && event.key.toLowerCase() === 'z') {
		event.preventDefault();
		$(event.shiftKey ? 'redo' : 'undo').click();
	} else if (!ctrl && !event.altKey && (event.key === '+' || event.key === '=')) {
		zoomCentered(KEY_ZOOM_STEP);
	} else if (!ctrl && !event.altKey && event.key === '-') {
		zoomCentered(-KEY_ZOOM_STEP);
	} else if (!ctrl && !event.altKey && !event.shiftKey && event.key === 'c') {
		$('selection-clear').click();
	} else if (!ctrl && !event.altKey && !event.shiftKey && event.key === 'Backspace') {
		$('selection-remove-point').click();
	}
});

window.addEventListener('resize', redraw);
document.fonts.load('16px Minecraft').then(redraw, () => {});
poll();
