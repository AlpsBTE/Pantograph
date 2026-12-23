// Tooltips that look like the game's: of anything with a data-tip, and of what is under the mouse on the map.
import {el} from './dom.js';

const element = document.getElementById('tooltip');
/** From the mouse, and kept from the window's edges: the text is 12 GUI pixels right of the mouse and 12 above it. */
const OFFSET = 24;
const MARGIN = 12;

let mouse = [0, 0];
/** What the map shows, or null. */
let onMap = null;
let hovered = null;
/** What the tooltip was last filled with, and how big that made it. */
let shown = null;
let size = [0, 0];

/** Shows a tooltip for something on the map: its first line white, the others grey. Null for none. */
export function setMapTip(text) {
	if (text !== onMap) {
		onMap = text;
		update();
	}
}

const line = (text, dim) => el('span', {className: dim ? 'dim' : ''}, text);

function update() {
	const target = hovered?.isConnected ? hovered : null;
	const {tip, key} = target?.dataset ?? {};
	const text = tip || (target ? null : onMap);
	element.hidden = !text;
	if (!text) {
		return;
	}
	// Mostly only the mouse has moved.
	const content = JSON.stringify([text, key, !tip]);
	if (content !== shown) {
		shown = content;
		const [first, ...others] = text.split('\n');
		element.replaceChildren(line(first, false), line(key ? ` (${key})` : '', true), ...others.map(other => line(`\n${other}`, !tip)));
		size = [element.offsetWidth, element.offsetHeight];
	}
	const [width, height] = size;
	let x = mouse[0] + OFFSET - MARGIN;
	if (x + width > innerWidth) {
		x = Math.max(0, mouse[0] - OFFSET + MARGIN - width);
	}
	element.style.left = `${x}px`;
	element.style.top = `${Math.max(0, Math.min(mouse[1] - OFFSET - MARGIN, innerHeight - height))}px`;
}

document.addEventListener('pointermove', event => {
	mouse = [event.clientX, event.clientY];
	hovered = event.target.closest?.('[data-tip]:not([data-tip=""])') ?? null;
	update();
});
document.documentElement.addEventListener('pointerleave', () => {
	hovered = null;
	setMapTip(null);
});
// What is hovered may change or go while the mouse stays: its tooltip too.
new MutationObserver(records => {
	if (hovered && records.some(record => record.target !== element && !element.contains(record.target))) {
		hovered = document.elementFromPoint(...mouse)?.closest('[data-tip]:not([data-tip=""])') ?? null;
		update();
	}
}).observe(document.body, {subtree: true, childList: true, attributes: true, attributeFilter: ['data-tip']});
window.addEventListener('resize', () => shown = null);
