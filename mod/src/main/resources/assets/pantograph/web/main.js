// The map in the browser: shows what the mod reports about the game, and sends back what is done on the map.
import {ApiError, get, post} from './api.js';
import {MapView} from './view.js';
import {TileStore} from './tiles.js';
import {CommandPanel} from './panel.js';
import {patternOf} from './commandtext.js';

const POLL_MILLIS = 100;
const RECONNECT_MILLIS = 1000;
const FAILURE_MILLIS = 6000;
const SCROLL_ZOOM_STEP = 0.5;
const KEY_ZOOM_STEP = 1;
/** Drawn sizes in CSS pixels: the in-game map's at GUI scale 2. */
const ARROW_SIZE = 40;
const HOVER_RADIUS = 9;
const LINE_WIDTH = 2;
const SCALE_BAR_MAX = 160;
const EDGE = '#101010';

const $ = id => document.getElementById(id);
const canvas = $('map');
const context = canvas.getContext('2d', {alpha: false});

let info = null;
let state = {players: []};
/** null while the game answers, else the text saying what's wrong. */
let problem = null;
let layer = null;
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

const ratio = () => window.devicePixelRatio || 1;
const text = key => info?.texts[key] ?? '';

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
const panel = new CommandPanel($('panel'), text, act);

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
	const fallback = info.layers.find(other => other.id === layer.fallback);
	const shown = tiles.draw(context, view, layer, fallback);

	drawSelection();
	drawPlayers();
	if (player) {
		drawPlayer(player);
	}
	if (menuTarget) {
		drawPin(menuTarget);
	}
	updateScale();
	const credits = [layer, fallback].filter(other => shown.has(other) || other === layer && shown.size === 0);
	$('credits').textContent = credits.map(other => other.attribution).filter(Boolean).join(' | ');
	$('center').setAttribute('aria-pressed', follow);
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

function drawPlayers() {
	const scale = ratio();
	context.font = `${12 * scale}px system-ui, sans-serif`;
	context.textAlign = 'center';
	context.textBaseline = 'top';
	for (const player of state.players) {
		const [x, y] = view.toScreen(player);
		square(x, y, 5 * scale, 2 * scale, '#4a90e2', EDGE);
		const width = context.measureText(player.name).width + 6 * scale;
		context.fillStyle = 'rgba(0, 0, 0, .63)';
		context.fillRect(x - width / 2, y + 9 * scale, width, 17 * scale);
		context.fillStyle = '#ffffff';
		context.fillText(player.name, x, y + 11 * scale);
	}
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
		context.stroke(path);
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
	$('scale-label').textContent = meters >= 1000 ? `${meters / 1000} km` : `${meters} m`;
}

// The game's state

async function poll() {
	let wait = POLL_MILLIS;
	try {
		if (!info || problem === text('web.disconnected')) {
			start(await get('map/info'));
		}
		const asked = performance.now();
		state = await get('map/state');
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
	setAvailable($('undo'), text('commands.undo'), state.undo);
	setAvailable($('redo'), text('commands.redo'), state.redo);
	setAvailable($('selection-type'), text('map.selection_type'), state.selectionType);
	setAvailable($('selection-clear'), `${text('map.selection_clear')} (C)`, state.selectionType);
	setAvailable($('selection-remove-point'), `${text('map.selection_remove_point')} (Backspace)`, state.removePoint);
	panel.update(state);
	updateHover();
	redraw();
	setTimeout(poll, wait);
}

function updateNotice() {
	if (failure && failure.until < Date.now()) {
		failure = null;
	}
	const notice = problem ? {text: problem, error: true} : failure ? {text: failure.text, error: true} : state.notice ?? (state.unavailable && {text: state.unavailable});
	$('notice').hidden = !notice;
	if (notice) {
		$('notice').textContent = notice.text;
		$('notice').classList.toggle('error', Boolean(notice.error));
	}
}

/** Shows a button as usable, or says why it isn't. */
function setAvailable(button, name, availability) {
	const enabled = Boolean(availability?.enabled);
	button.setAttribute('aria-disabled', !enabled);
	button.title = availability?.reason ? `${name}\n${availability.reason}` : name;
}

/** With the layers and texts, on the first connection and after each reconnection. */
function start(newInfo) {
	info = newInfo;
	document.title = `${text('map.title')} - Pantograph`;
	$('layers-title').textContent = text('sidebar.layer');
	for (const [id, key] of [['zoom-in', 'map.zoom_in'], ['zoom-out', 'map.zoom_out'], ['center', 'map.center'], ['commands', 'commands.panel'], ['sidebar-toggle', 'sidebar.layer']]) {
		$(id).title = text(key);
	}
	const zoom = view?.zoom ?? (Number(localStorage.getItem('zoom')) || info.defaultZoom);
	const old = view;
	view = new MapView(zoom, 2, info.maxZoom);
	if (old) {
		view.centerX = old.centerX;
		view.centerY = old.centerY;
	}
	tiles.clear();
	// The page has its own layer: another screen may want another map.
	const wanted = localStorage.getItem('layer') ?? info.layer;
	layer = info.layers.find(other => other.id === wanted) ?? info.layers[0];
	showLayers();
}

function showLayers() {
	$('layers').replaceChildren(...info.layers.map(other => {
		const button = document.createElement('button');
		button.className = 'layer';
		button.setAttribute('role', 'radio');
		button.setAttribute('aria-checked', other === layer);
		button.append(other.name);
		if (other.description) {
			const description = document.createElement('small');
			description.textContent = other.description;
			button.append(description);
		}
		button.onclick = () => {
			layer = other;
			localStorage.setItem('layer', layer.id);
			showLayers();
			redraw();
		};
		return button;
	}));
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
	hovered = view && mouse && !press && $('menu').hidden ? markerAt(...mouse) : null;
	const movable = hovered && shownSelection().movable;
	canvas.style.cursor = press ? 'grabbing' : movable ? 'move' : 'default';
	$('tooltip').hidden = !hovered;
	if (hovered) {
		$('tooltip').textContent = hovered.tooltip;
		$('tooltip').style.left = `${mouse[0] / ratio() + 16}px`;
		$('tooltip').style.top = `${mouse[1] / ratio() + 12}px`;
	}
}

canvas.addEventListener('pointerdown', event => {
	closeMenu();
	if (event.button !== 0 || !view) {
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
	let actions, commands;
	try {
		[{actions}, {commands}] = await Promise.all([get(`actions?lat=${target.lat}&lon=${target.lon}`), get('map/commands')]);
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
	if (commands.length > 0) {
		const title = menuTitle(text('commands.menu.header'));
		title.classList.add('later');
		entries.push(title, ...commands.map(command => {
			const entry = menuEntry(command.name, command, () => run(command.command));
			entry.title = command.reason ? `${command.command}\n${command.reason}` : command.command;
			if (panel.blocks.list.length > 0) {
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

function menuTitle(label) {
	const title = document.createElement('div');
	title.className = 'title';
	title.textContent = label;
	return title;
}

function menuEntry(label, availability, action) {
	const button = document.createElement('button');
	button.setAttribute('role', 'menuitem');
	button.setAttribute('aria-disabled', !availability.enabled);
	button.textContent = label;
	button.title = availability.reason ?? '';
	button.onclick = () => {
		if (availability.enabled) {
			closeMenu();
			action();
		}
	};
	return button;
}

$('menu').addEventListener('contextmenu', event => event.preventDefault());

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
	$('sidebar').hidden = !$('sidebar').hidden;
};

document.addEventListener('keydown', event => {
	const ctrl = event.ctrlKey || event.metaKey;
	if (event.key === 'Escape') {
		if (press || !$('menu').hidden) {
			cancelPress();
			closeMenu();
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
poll();
