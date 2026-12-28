// The sidebar's settings: the game's own, as its sidebar describes them. Changing one here changes it there too.
import {get, post} from './api.js';
import {el} from './dom.js';

const expandedIds = () => new Set(JSON.parse(localStorage.getItem('expanded') ?? '["layer"]'));

/** A section that opens and closes by its title; the browser remembers which are open. At first only the layers. */
export function section(id, title, ...content) {
	const body = el('div', {className: 'section', hidden: !expandedIds().has(id)}, ...content);
	const header = el('button', {className: 'section-title'}, title);
	const show = () => header.setAttribute('aria-expanded', !body.hidden);
	header.onclick = () => {
		body.hidden = !body.hidden;
		const ids = expandedIds();
		if (body.hidden) {
			ids.delete(id);
		} else {
			ids.add(id);
		}
		localStorage.setItem('expanded', JSON.stringify([...ids]));
		show();
	};
	show();
	return [header, body];
}

export class Settings {
	revision = null;

	/** @param act sends something to the game and shows if it fails */
	constructor(element, act) {
		this.element = element;
		this.act = act;
	}

	/** With each report from the game: asks for the settings if they changed. */
	async update(revision) {
		if (revision === undefined || revision === this.revision || this.loading) {
			return;
		}
		this.loading = true;
		try {
			this.#show(await get('map/settings'));
		} catch (error) {
			console.warn(`Settings: ${error.message}`); // the next report asks again
		}
		this.loading = false;
	}

	#show({sections, revision}) {
		this.revision = revision;
		// The same button is focused afterwards, so it can be pressed again from the keyboard.
		const buttons = () => [...this.element.querySelectorAll('button')];
		const focused = buttons().indexOf(document.activeElement);
		this.element.replaceChildren(...sections.flatMap(({id, title, rows}) =>
			section(id, title, ...rows.map((row, i) => row && this.#row(row, async change => {
				const answer = await this.act('map/settings/change', {section: id, row: i, change});
				if (answer?.ok) {
					this.#show(answer);
				}
			})))));
		buttons()[focused]?.focus();
	}

	#row({type, label, value}, change) {
		if (type === 'info') {
			return el('div', {className: 'info'}, value);
		}
		if (type === 'toggle') {
			const row = el('button', {className: 'setting', onclick: () => change(value ? 0 : 1)}, label, el('span', {className: 'check'}));
			row.setAttribute('role', 'checkbox');
			row.setAttribute('aria-checked', value);
			return row;
		}
		const button = (text, name, step) => {
			const element = el('button', {className: 'step', onclick: () => change(step)}, text);
			element.setAttribute('aria-label', `${label} ${name}`);
			return element;
		};
		let control;
		if (type === 'corners') {
			control = el('span', {className: 'corners'}, ...['↖', '↗', '↙', '↘'].map((name, i) => {
				const corner = button('', name, i);
				corner.className = 'corner';
				corner.setAttribute('aria-pressed', i === value);
				return corner;
			}));
		} else {
			const choice = type === 'choice';
			control = el('span', {className: choice ? 'choice' : 'number'}, button(choice ? '<' : '-', '-', -1), el('span', {}, value),
				button(choice ? '>' : '+', '+', 1));
		}
		return el('div', {className: 'setting'}, label, control);
	}
}
