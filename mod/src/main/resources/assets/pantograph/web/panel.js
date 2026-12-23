// The WorldEdit panel: a port of the mod's CommandPanel. Run puts a command together from an operation and a pattern;
// Commands and Patterns hold the saved ones, which are the game's own.
import {get, image, post} from './api.js';
import {el, setTip} from './dom.js';
import {abbreviate, displayName, elementEnd, elementStart, favoritesFirst, firstBlock, isBlankCommand, matches, patternOf, wordStart}
	from './commandtext.js';

const DELETE_CONFIRM_MILLIS = 3000;
const TABS = ['run', 'commands', 'patterns'];

/** The mod's 7×7 glyphs, '#' = pixel, by rows. */
const GLYPHS = {
	star: '...#... ..###.. ####### .#####. ..###.. .##.##. ##...##',
	run: '.#..... .##.... .###... .####.. .###... .##.... .#.....',
	edit: '.....## ....### ...###. ..###.. .###... ###.... ##.....',
	delete: '#.....# .#...#. ..#.#.. ...#... ..#.#.. .#...#. #.....#',
	plus: '...#... ...#... ...#... ####### ...#... ...#... ...#...',
	back: '...#... ..#.... .#..... ####### .#..... ..#.... ...#...'
};

const SVG = 'http://www.w3.org/2000/svg';

/** A glyph in the text's colour. */
function glyph(name) {
	const svg = document.createElementNS(SVG, 'svg');
	svg.setAttribute('viewBox', '0 0 7 7');
	svg.setAttribute('class', 'glyph');
	const path = document.createElementNS(SVG, 'path');
	path.setAttribute('d', GLYPHS[name].split(' ').flatMap((row, y) => [...row].map((pixel, x) => pixel === '#' ? `M${x} ${y}h1v1h-1z` : '')).join(''));
	svg.append(path);
	return svg;
}

/** The game's blocks and their icons, asked for once. */
class Blocks {
	list = [];
	places = new Map();

	async load() {
		const {size, blocks} = await get('map/blocks');
		this.size = size;
		this.list = blocks.map(([id]) => id);
		this.places = new Map(blocks.map(([id, x, y]) => [id, x === undefined ? null : [x, y]]));
		if (blocks.some(block => block.length > 1)) {
			document.documentElement.style.setProperty('--block-icons', `url(${URL.createObjectURL(await image('icons.png'))})`);
		}
	}

	/** Those starting with the query first. */
	matching(query) {
		const wanted = query.toLowerCase().trim().replace(/^minecraft:/, '');
		return [...this.list.filter(id => id.startsWith(wanted)), ...this.list.filter(id => !id.startsWith(wanted) && id.includes(wanted))];
	}

	isBlock(text) {
		return this.places.has(text.toLowerCase().replace(/^minecraft:/, ''));
	}

	/** The icon of the block a pattern starts with; a bare colour is that wool, as WorldEdit takes it. */
	icon(pattern) {
		const id = firstBlock(pattern);
		const place = this.places.get(id) ?? this.places.get(`${id}_wool`);
		const icon = el('span', {className: 'block-icon'});
		if (place) {
			icon.style.backgroundImage = 'var(--block-icons)';
			icon.style.backgroundPosition = `-${place[0]}px -${place[1]}px`;
		}
		return icon;
	}
}

/** Makes a request that runs once at a time; asked for meanwhile, it runs again afterwards, for what is there by then. */
function latest(what, request) {
	let running = false;
	let wanted = false;
	return async () => {
		wanted = true;
		if (running) {
			return;
		}
		running = true;
		while (wanted) {
			wanted = false;
			try {
				await request();
			} catch (error) {
				console.warn(`${what}: ${error.message}`);
			}
		}
		running = false;
	};
}

export class CommandPanel {
	/** What the game offers: operations, saved commands and patterns. Null until it has answered. */
	data = null;
	state = {};
	blocks = new Blocks();
	tab = 'run';
	operation = 0;
	thickness = 0;
	searches = {commands: '', patterns: ''};
	/** The item being edited: {kind, item (null: new), favorite, returnTo}. */
	editor = null;
	/** The server's last completions, and the line they are for. */
	completions = {line: '', list: []};
	highlighted = -1;
	/** The last answer whether the editor's command can be run: {command, reason (null: it can)}. */
	checked = null;
	/** The item whose delete was clicked once. */
	armed = null;

	/**
	 * @param element where to show it
	 * @param text    looks up one of the game's texts
	 * @param act     sends something to the game and shows if it fails
	 */
	constructor(element, text, act) {
		this.element = element;
		this.text = (key, value) => text(`commands.${key}`).replace('%s', () => value);
		this.act = act;
		this.pattern = this.#field();
		this.mask = this.#field();
		this.search = this.#field();
		this.name = this.#field();
		this.content = this.#field();
		this.completing = this.pattern;
		this.list = el('div', {className: 'list'});
		this.preview = el('span', {className: 'preview'});
		this.footer = el('div', {className: 'footer'});
		element.addEventListener('keydown', event => this.#keyPressed(event));
	}

	get isOpen() {
		return !this.element.hidden;
	}

	toggle() {
		if (this.isOpen) {
			this.close();
		} else {
			this.open(this.tab);
		}
	}

	open(tab) {
		this.element.hidden = false;
		this.#switchTab(tab);
		this.#loadBlocks();
	}

	/** Without them the rest still works; asked for again the next time. */
	#loadBlocks() {
		if (this.blocks.list.length === 0 && !this.loadingBlocks) {
			this.loadingBlocks = true;
			this.blocks.load().catch(error => console.warn(`Blocks: ${error.message}`)).finally(() => {
				this.loadingBlocks = false;
				this.#showList();
			});
		}
	}

	close() {
		this.editor = null;
		this.element.hidden = true;
	}

	/** Esc: out of the editor, then out of the panel. */
	back() {
		if (this.editor) {
			this.#closeEditor();
		} else {
			this.close();
		}
	}

	/** With each report from the game. */
	update(state) {
		const shapeChanged = state.shape !== this.state.shape;
		this.state = state;
		if (state.panel && state.panel !== this.data?.revision) {
			this.#load();
		} else if (shapeChanged && this.isOpen) {
			this.#showFooter();
			this.#showHint();
		}
	}

	async #load() {
		if (this.loading) {
			return;
		}
		this.loading = true;
		try {
			this.data = await get('map/panel');
			this.#loadBlocks(); // the right-click menu shows them too
			this.checked = null;
			if (this.isOpen) {
				this.#show();
				this.#check();
			}
		} catch (error) {
			console.warn(`Panel: ${error.message}`); // the next report asks again
		}
		this.loading = false;
	}

	#field() {
		const field = el('input', {type: 'text', maxLength: 512, spellcheck: false, autocomplete: 'off'});
		field.addEventListener('focus', () => {
			if ([this.pattern, this.mask, this.content].includes(field) && this.completing !== field) {
				this.completing = field;
				this.#changed();
			}
		});
		field.addEventListener('input', () => {
			if (field === this.search) {
				this.searches[this.tab] = field.value;
			}
			this.#changed();
		});
		// The cursor moved: other completions.
		field.addEventListener('keyup', event => ['ArrowLeft', 'ArrowRight', 'Home', 'End'].includes(event.key) && this.#changed());
		field.addEventListener('click', () => this.#changed());
		return field;
	}

	// The frame: rebuilt when switching tabs, operations or the editor. Typing only changes the list and the footer.

	#switchTab(tab) {
		this.tab = tab;
		this.editor = null;
		this.search.value = this.searches[tab] ?? '';
		if (tab === 'run' && this.completing === this.content) {
			this.completing = this.pattern;
		}
		this.#show();
		if (tab === 'run') {
			this.#runTarget().focus();
		} else {
			this.search.focus();
		}
		this.#changed();
	}

	#show() {
		// Fields keep their text, but moving them around takes their focus.
		const focused = this.element.contains(document.activeElement) ? document.activeElement : null;
		const selection = focused?.tagName === 'INPUT' ? [focused.selectionStart, focused.selectionEnd] : null;
		this.element.setAttribute('aria-label', this.text('panel'));
		const tabs = el('div', {className: 'tabs'}, ...TABS.map(tab => {
			const button = el('button', {onclick: () => this.#switchTab(tab)}, this.text(`tab.${tab}`));
			button.setAttribute('aria-pressed', tab === this.tab);
			return button;
		}), el('button', {className: 'close', title: this.text('close'), onclick: () => this.close()}, glyph('delete')));
		const body = !this.data ? [] : this.editor ? this.#editorBody() : this.tab === 'run' ? this.#runBody() : this.#savedBody();
		this.element.replaceChildren(tabs, ...body);
		// The label column fits the language's widest label.
		const labels = [...this.element.querySelectorAll('.row label')];
		const width = Math.max(0, ...labels.map(label => label.offsetWidth));
		labels.forEach(label => {
			label.style.width = `${width}px`;
		});
		if (selection && this.element.contains(focused)) {
			focused.focus();
			focused.setSelectionRange(...selection);
		}
		this.#showList();
		this.#showFooter();
		this.#showHint();
	}

	#row(label, ...children) {
		return el('div', {className: 'row'}, el('label', {}, this.text(label)), ...children);
	}

	#button(label, onclick, {reason = null, tooltip = '', className = ''} = {}) {
		const button = el('button', {className: `button ${className}`, title: reason ?? tooltip, onclick: () => reason ?? onclick()}, label);
		button.setAttribute('aria-disabled', reason !== null);
		return button;
	}

	#star(favorite, title, onclick) {
		return el('button', {className: favorite ? 'star on' : 'star', title, onclick}, glyph('star'));
	}

	// Run

	get #operation() {
		return this.data.operations[this.operation];
	}

	#runTarget() {
		return this.data && this.#operation.mask && this.completing === this.mask ? this.mask : this.pattern;
	}

	#runBody() {
		const operations = el('div', {className: 'operations'}, el('div', {className: 'dim'}, this.text('command_header')),
			...this.data.operations.map((operation, i) => {
				const button = el('button', {title: operation.reason ? `${operation.tooltip}\n${operation.reason}` : operation.tooltip}, operation.name);
				button.setAttribute('aria-pressed', i === this.operation);
				button.classList.toggle('unavailable', !operation.enabled);
				button.onclick = () => {
					this.operation = i;
					this.#show();
					this.#runTarget().focus();
					this.#changed();
				};
				return button;
			}), this.hint = el('div', {className: 'hint'}));
		this.pattern.placeholder = this.text('pattern_hint');
		this.mask.placeholder = this.text('mask_hint');
		this.saveStar = el('span');
		const fields = [
			this.#operation.mask ? this.#row('replace_label', this.mask) : null,
			this.#row(this.#operation.mask ? 'with_label' : 'pattern_label', this.pattern, this.saveStar),
			this.#operation.thickness ? this.#row('thickness', this.#stepper()) : null
		];
		return [el('div', {className: 'run'}, operations, el('div', {className: 'column'}, ...fields, this.list)), this.footer];
	}

	#stepper() {
		const value = el('span', {}, String(this.thickness));
		const step = by => () => {
			this.thickness = Math.max(0, Math.min(this.data.maxThickness, this.thickness + by));
			value.textContent = this.thickness;
			this.#showFooter();
		};
		return el('div', {className: 'stepper', title: this.text('thickness.tooltip')},
			el('button', {className: 'button', onclick: step(-1)}, '−'), value, el('button', {className: 'button', onclick: step(1)}, '+'));
	}

	/** As WorldEditOperation.command in the mod. */
	#composed() {
		const {command, mask, thickness} = this.#operation;
		return [command, mask && this.mask.value.trim(), this.pattern.value.trim(), thickness && this.thickness > 0 && String(this.thickness)]
			.filter(Boolean).join(' ');
	}

	#runReason() {
		return this.pattern.value.trim() ? this.#operation.reason ?? null : this.text('needs_pattern');
	}

	/** Why the selection may not suit the operation, or null. */
	#shapeHint() {
		const {shape, shapeHint} = this.#operation;
		return shape && !['NONE', 'UNKNOWN', shape, undefined].includes(this.state.shape) ? shapeHint : null;
	}

	#showHint() {
		if (this.data && this.tab === 'run' && !this.editor) {
			this.hint.textContent = this.#shapeHint() ?? '';
		}
	}

	#runComposed() {
		if (this.#runReason() === null) {
			this.act('map/commands/run', {command: this.#composed()});
		}
	}

	#savedPattern() {
		const wanted = this.pattern.value.trim();
		return this.data.patterns.find(pattern => pattern.text.trim() === wanted);
	}

	/** A new command made of the composed one, named after the operation and the pattern. */
	#saveComposed() {
		const pattern = this.#savedPattern()?.name.trim() || abbreviate(this.pattern.value.trim(), 32);
		this.#edit('command', null, {name: `${this.#operation.name} ${pattern}`, text: this.#composed(), favorite: false}, 'run');
	}

	// Commands and Patterns

	#savedBody() {
		const kind = this.tab === 'commands' ? 'command' : 'pattern';
		this.search.placeholder = this.text('search_hint');
		return [el('div', {className: 'row'}, this.search, this.#button(el('span', {}, glyph('plus'), this.text('new')),
			() => this.#edit(kind, null, {name: '', text: kind === 'command' ? '//' : '', favorite: false}, this.tab), {className: 'primary'})), this.list];
	}

	#savedRows() {
		const commands = this.tab === 'commands';
		const kind = commands ? 'command' : 'pattern';
		const search = this.searches[this.tab].trim();
		return this.#grouped(this.data[this.tab].filter(item => matches(item, search)),
			commands ? 'group.favorite_commands' : 'group.favorite_patterns', commands ? 'group.commands' : 'group.patterns', item => {
				const edit = () => this.#edit(kind, item, item, this.tab);
				const use = commands ? this.#action('run', item.reason ?? this.text('action.run'), 'go',
					() => item.enabled && this.act('map/commands/run', {command: item.text}))
					: this.#action('run', this.text('action.use'), 'go', () => {
						this.pattern.value = item.text.trim();
						this.completing = this.pattern;
						this.#switchTab('run');
					});
				use.classList.toggle('unavailable', commands && !item.enabled);
				const armed = this.armed === item;
				return this.#item({title: displayName(item), detail: item.name.trim() ? item.text : '', pattern: commands ? patternOf(item.text) : item.text,
					tooltip: `${item.text}\n${this.text('click_to_edit')}`, kind, item, pick: edit,
					actions: [use, this.#action('edit', this.text('action.edit'), '', edit),
						this.#action('delete', this.text(armed ? 'delete_confirm' : 'action.delete'), armed ? 'danger armed' : 'danger', () => this.#delete(kind, item))]});
			});
	}

	/** The first click arms it, a second one soon after deletes. */
	async #delete(kind, item) {
		if (this.armed !== item) {
			this.armed = item;
			setTimeout(() => {
				if (this.armed === item) {
					this.armed = null;
					this.#show();
				}
			}, DELETE_CONFIRM_MILLIS);
			this.#show();
			return;
		}
		this.armed = null;
		this.#show();
		const answer = await this.act('map/library/delete', {kind, name: item.name, text: item.text});
		// Not if it failed, or another item is being edited by now.
		if (answer?.ok && this.editor?.item === item) {
			this.#closeEditor();
		}
		this.#load();
	}

	async #toggleFavorite(kind, item) {
		await this.act('map/library/favorite', {kind, name: item.name, text: item.text, favorite: !item.favorite});
		this.#load();
	}

	// Editor

	#edit(kind, item, {name, text, favorite}, returnTo) {
		this.editor = {kind, item, favorite, returnTo};
		this.checked = null;
		this.tab = `${kind}s`;
		this.name.value = name;
		this.content.value = text;
		this.completing = this.content;
		this.#show();
		// A new command from Run: name it. Otherwise: change the text.
		const field = !item && !isBlankCommand(text) ? this.name : this.content;
		field.focus();
		field.setSelectionRange(field.value.length, field.value.length);
		this.#changed();
	}

	#closeEditor() {
		this.#switchTab(this.editor.returnTo);
	}

	#editorBody() {
		const {kind, item} = this.editor;
		this.name.placeholder = this.text('name_hint');
		this.content.placeholder = this.text(kind === 'command' ? 'command_hint' : 'pattern_hint');
		const favorite = el('button', {className: 'favorite'});
		const showFavorite = () => {
			favorite.replaceChildren(el('span', {className: this.editor.favorite ? 'star on' : 'star'}, glyph('star')), this.text(`favorite_toggle.${kind}`));
			favorite.setAttribute('aria-pressed', this.editor.favorite);
		};
		favorite.onclick = () => {
			this.editor.favorite = !this.editor.favorite;
			showFavorite();
		};
		showFavorite();
		return [
			el('div', {className: 'row'}, el('button', {className: 'back', title: this.text('back'), onclick: () => this.#closeEditor()}, glyph('back')),
				this.text(`${item ? 'edit' : 'new'}_${kind}`)),
			this.#row('name', this.name),
			this.#row(kind === 'command' ? 'command' : 'pattern_label', this.content),
			el('div', {className: 'row'}, el('label'), favorite),
			this.list, this.footer
		];
	}

	async #save() {
		const {kind, item, favorite} = this.editor;
		const editor = this.editor;
		if (isBlankCommand(this.content.value) || editor.saving) {
			return;
		}
		editor.saving = true; // not twice, on a second Enter
		const old = item ? {oldName: item.name, oldText: item.text} : {};
		const answer = await this.act('map/library/save', {kind, name: this.name.value, text: this.content.value, favorite, ...old});
		editor.saving = false;
		if (answer?.ok && this.editor === editor) {
			this.#closeEditor();
			this.#load();
		}
	}

	#showFooter() {
		if (!this.data || !this.editor && this.tab !== 'run') {
			return;
		}
		if (this.editor) {
			const {kind, item} = this.editor;
			const command = this.content.value.trim();
			const blank = isBlankCommand(command) ? this.text(kind === 'command' ? 'empty' : 'needs_pattern') : null;
			this.footer.replaceChildren(...[
				item && this.#button(this.text('delete'), () => this.#delete(kind, item), this.armed === item
					? {tooltip: this.text('delete_confirm'), className: 'danger armed'} : {className: 'danger'}),
				el('span', {className: 'preview'}),
				kind === 'command' && this.#button(this.text('run'), () => this.act('map/commands/run', {command}),
					{reason: blank ?? this.checked?.reason ?? null, tooltip: this.text('run.tooltip', command)}),
				this.#button(this.text('cancel'), () => this.#closeEditor()),
				this.#button(this.text('save'), () => this.#save(), {reason: blank, className: 'primary'})
			].filter(Boolean));
			return;
		}
		const command = this.#composed();
		const hint = this.#shapeHint();
		const saved = this.#savedPattern();
		const blank = !this.pattern.value.trim();
		this.preview.textContent = command;
		setTip(this.preview, command);
		this.footer.replaceChildren(this.preview,
			this.#button(this.text('save_command'), () => this.#saveComposed(),
				{reason: blank ? this.text('needs_pattern') : null, tooltip: this.text('save_command.tooltip')}),
			this.#button(this.text('run'), () => this.#runComposed(),
				{reason: this.#runReason(), tooltip: [this.text('run.tooltip', command), hint].filter(Boolean).join('\n'), className: 'primary'}));
		const star = this.#star(saved?.favorite, saved ? this.text('saved_pattern', displayName(saved)) : this.text('save_pattern'), () => {
			if (!blank) {
				this.#edit('pattern', saved ?? null, saved ?? {name: '', text: this.pattern.value.trim(), favorite: false}, 'run');
			}
		});
		star.classList.toggle('saved', Boolean(saved));
		star.classList.add('button');
		star.setAttribute('aria-disabled', blank);
		this.saveStar.replaceChildren(star);
	}

	/** Asks the game whether the editor's command can be run. */
	#check = latest('Command', async () => {
		const command = this.content.value.trim();
		if (this.editor?.kind !== 'command' || isBlankCommand(command) || command === this.checked?.command) {
			return;
		}
		const {reason = null} = await get(`map/commands/check?${new URLSearchParams({command})}`);
		const changed = reason !== (this.checked?.reason ?? null);
		this.checked = {command, reason};
		if (changed) {
			this.#showFooter();
		}
	});

	// The list: suggestions for the field being typed in, or the saved items

	/** After typing: other rows, from the top. */
	#changed() {
		if (!this.data || !this.isOpen) {
			return;
		}
		this.highlighted = -1;
		this.#showList();
		this.list.scrollTop = 0;
		this.#showFooter();
		this.#check();
		this.#complete();
	}

	/** The line WorldEdit completes, around the field's text: {prefix, line, cursor}. */
	#line() {
		const field = this.editor ? this.content : this.#runTarget();
		const prefix = this.editor?.kind === 'command' ? '' : field === this.mask ? '//replace ' : '//set ';
		return {field, prefix, line: prefix + field.value, cursor: field.selectionStart ?? field.value.length};
	}

	/** Asks the server for completions. */
	#complete = latest('Completions', async () => {
		if (!this.editor && this.tab !== 'run') {
			return;
		}
		const {prefix, line, cursor} = this.#line();
		const query = new URLSearchParams({line, cursor: prefix.length + cursor});
		this.completions = {line, list: (await get(`map/complete?${query}`)).completions};
		this.#showList();
	});

	/** The last answer, as far as it still fits what has been typed since: so the list doesn't flicker. */
	#fittingCompletions(line, cursor) {
		return this.completions.list.filter(({text, start}) => {
			const typed = line.slice(start, cursor);
			return start <= cursor && line.slice(0, start) === this.completions.line.slice(0, start)
				&& text.toLowerCase().startsWith(typed.toLowerCase()) && text !== typed;
		});
	}

	#showList() {
		if (!this.data || !this.isOpen) {
			return;
		}
		const {scrollTop} = this.list;
		const saved = !this.editor && this.tab !== 'run';
		const rows = saved ? this.#savedRows() : this.#suggestionRows();
		const empty = this.editor ? 'editor_hint' : saved && this.data[this.tab].length === 0 ? `empty.${this.tab}` : 'empty.search';
		this.list.replaceChildren(...rows.length > 0 ? rows : [el('div', {className: 'dim empty'}, this.text(empty))]);
		this.list.scrollTop = scrollTop;
		this.#highlight();
	}

	/**
	 * Saved patterns, which replace the whole pattern; WorldEdit's own completions, which replace what they complete; and the
	 * blocks, which replace the element at the cursor. In a command, patterns and blocks only after its first word.
	 */
	#suggestionRows() {
		const {field, prefix, line, cursor} = this.#line();
		const text = field.value;
		const command = this.editor?.kind === 'command';
		const inPattern = !command || wordStart(text, cursor) > 0;
		const start = elementStart(text, cursor);
		const word = wordStart(text, cursor);
		const rows = [];

		if (inPattern && this.editor?.kind !== 'pattern') {
			const search = command ? text.slice(word, cursor) : text.trim();
			rows.push(...this.#grouped(this.data.patterns.filter(item => matches(item, search) || item.text.trim() === search),
				'group.favorite_patterns', 'group.patterns', item => this.#item({title: displayName(item), detail: item.name.trim() ? item.text : '',
					pattern: item.text, tooltip: item.text, kind: 'pattern', item, selected: !command && item.text.trim() === text.trim(),
					pick: () => this.#insert(field, command ? word : 0, command ? elementEnd(text, word, true) : text.length, item.text.trim())})));
		}

		// Whole words are completed ("50%stone,50%gra" to "50%stone,50%granite"): shown by the element being typed. The plain
		// blocks among them are in the block list below.
		const fromServer = this.#fittingCompletions(line, prefix.length + cursor).map(completion => {
			const before = line.slice(completion.start, prefix.length + start);
			const shown = completion.text.startsWith(before) && completion.text.length > before.length
				? completion.text.slice(before.length) : completion.text;
			return {...completion, shown};
		}).filter(({shown}) => !(inPattern && this.blocks.isBlock(shown)));
		if (fromServer.length > 0) {
			rows.push(this.#header('group.worldedit'), ...fromServer.map(completion => this.#item({title: completion.shown, pattern: completion.shown,
				pick: () => completion.start >= prefix.length && this.#insert(field, completion.start - prefix.length, cursor, completion.text)})));
		}

		if (inPattern) {
			const blocks = this.blocks.matching(text.slice(start, cursor));
			if (blocks.length > 0) {
				rows.push(this.#header('group.blocks'), ...blocks.map(id => this.#item({title: id, pattern: id, selected: !command && id === text.trim(),
					pick: () => this.#insert(field, start, elementEnd(text, start, false), id)})));
			}
		}
		return rows;
	}

	#insert(field, start, end, insert) {
		field.value = field.value.slice(0, start) + insert + field.value.slice(end);
		field.focus();
		field.setSelectionRange(start + insert.length, start + insert.length);
		this.#changed();
	}

	/** Rows of saved items under their headers, the favourites first. */
	#grouped(items, favoritesKey, othersKey, row) {
		const sorted = favoritesFirst(items);
		const others = sorted.findIndex(item => !item.favorite);
		return sorted.flatMap((item, i) => i === others ? [this.#header(othersKey), row(item)] : i === 0 ? [this.#header(favoritesKey), row(item)] : [row(item)]);
	}

	#header(key) {
		return el('div', {className: 'header'}, this.text(key));
	}

	#action(name, title, className, onclick) {
		return el('button', {className: `action ${className}`, title, onclick: event => {
			event.stopPropagation();
			onclick();
		}}, glyph(name));
	}

	#item({title, detail = '', pattern, tooltip = title, kind = null, item = null, selected = false, pick, actions = []}) {
		const star = item && this.#star(item.favorite, this.text(item.favorite ? 'unfavorite' : 'favorite'), event => {
			event.stopPropagation();
			this.#toggleFavorite(kind, item);
		});
		const row = el('div', {className: 'item', title: tooltip, onclick: pick}, star, this.blocks.icon(pattern),
			el('span', {className: 'title'}, title), el('span', {className: 'detail'}, detail), ...actions);
		row.classList.toggle('selected', selected);
		return row;
	}

	// Keys

	#items() {
		return [...this.list.querySelectorAll('.item')];
	}

	#highlight() {
		this.#items().forEach((row, i) => row.classList.toggle('highlighted', i === this.highlighted));
	}

	#keyPressed(event) {
		// Typing isn't for the map.
		event.stopPropagation();
		if (event.key === 'Escape') {
			this.back();
			return;
		}
		if (event.target.tagName !== 'INPUT') {
			return;
		}
		const items = this.#items();
		if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
			event.preventDefault();
			this.highlighted = Math.max(0, Math.min(items.length - 1, this.highlighted + (event.key === 'ArrowDown' ? 1 : -1)));
			this.#highlight();
			items[this.highlighted]?.scrollIntoView({block: 'nearest'});
		} else if (event.key === 'Tab' && !event.shiftKey && items.length > 0) {
			event.preventDefault();
			(items[this.highlighted] ?? items[0]).click();
		} else if (event.key === 'Enter') {
			if (this.editor) {
				this.#save();
			} else if (this.tab === 'run') {
				this.#runComposed();
			} else {
				(items[this.highlighted] ?? items[0])?.click();
			}
		}
	}
}
