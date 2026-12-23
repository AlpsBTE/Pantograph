// Reading WorldEdit commands and patterns as text: a port of the mod's CommandText, and CommandLibrary's searching.

/** Where the pattern element at the cursor starts: after the last comma, weight (50%), negation (!) or space. */
export function elementStart(text, cursor) {
	return Math.max(...[',', '%', '!', ' '].map(separator => cursor > 0 ? text.lastIndexOf(separator, cursor - 1) : -1)) + 1;
}

/** Where the word at the cursor starts. */
export const wordStart = (text, cursor) => cursor > 0 ? text.lastIndexOf(' ', cursor - 1) + 1 : 0;

/** Where the element or word starting at `start` ends. */
export function elementEnd(text, start, wordOnly) {
	const length = text.slice(start).search(wordOnly ? / / : /[ ,%]/);
	return length < 0 ? text.length : start + length;
}

/** The block a pattern starts with, without weight, states and "minecraft:"; null if it doesn't start with one. */
export function firstBlock(pattern) {
	const id = (pattern ?? '').trim().split(',')[0].replace(/^\d+(\.\d+)?%/, '').replace(/^\*/, '').split(/[[{]/)[0]
		.toLowerCase().replace(/^minecraft:/, '');
	return /^[a-z0-9_.-]+(:[a-z0-9_.\-/]+)?$/.test(id) ? id : null;
}

/** The pattern of a command: its last argument that isn't a flag (-h) or a number; null if there is none. */
export function patternOf(command) {
	return command.trim().split(/\s+/).slice(1).findLast(word => !/^-?\d+(\.\d+)?$/.test(word) && !/^-\p{L}/u.test(word)) ?? null;
}

export const abbreviate = (text, max) => text.length <= max ? text : text.slice(0, max - 1) + '…';

/** Whether a saved item's name or text contains every word of the search. */
export function matches(item, search) {
	const haystack = `${item.name} ${item.text}`.toLowerCase();
	return search.toLowerCase().split(/\s+/).every(word => haystack.includes(word));
}

export const displayName = item => item.name.trim() || item.text;

export const favoritesFirst = items => [...items.filter(item => item.favorite), ...items.filter(item => !item.favorite)];

/** Whether a command is nothing yet: empty, or just the slashes. */
export const isBlankCommand = text => ['', '//'].includes(text.trim());
