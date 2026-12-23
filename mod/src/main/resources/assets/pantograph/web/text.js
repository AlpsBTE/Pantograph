// Texts on the map as the game draws them: in the server's fonts, where a character can be a picture (rank tags, say).
import {get, image} from './api.js';
import {el} from './dom.js';

const DEFAULT_FONT = 'minecraft:default';
const RETRY_MILLIS = 2000;
const PRIVATE_USE = /\p{Co}/u;
/** What obfuscated letters change between; all are equally wide. */
const OBFUSCATED = 'ABCDEFGHJKLMNOPQRSUVWXYZ023456789';

/** By id: {pictures: {character: [width, height, ascent, advance]}, spaces: {character: advance}}; null while loading. */
const fonts = new Map();
/** By font and character: {bitmap, tinted: by colour}. */
const pictures = new Map();
let revision = null;
let onLoaded = () => {};

export function onTextLoaded(listener) {
	onLoaded = listener;
}

/** The game's resource packs may have changed: everything is asked for again. */
export function setFontRevision(next) {
	if (next !== revision) {
		revision = next;
		fonts.clear();
		pictures.clear();
	}
}

function fontOf(id) {
	if (!fonts.has(id)) {
		fonts.set(id, null);
		const asked = revision;
		get(`map/font?${new URLSearchParams({font: id})}`).then(font => {
			if (asked === revision) {
				fonts.set(id, font);
				onLoaded();
			}
		}).catch(error => {
			console.debug(`Font ${id}: ${error.message}`);
			setTimeout(() => asked === revision && fonts.delete(id), RETRY_MILLIS);
		});
	}
	return fonts.get(id);
}

/** The character's picture in a colour, which the game multiplies it with; null until it is there. */
function pictureOf(font, character, color) {
	const key = `${font} ${character}`;
	let picture = pictures.get(key);
	if (!picture) {
		picture = {bitmap: null, tinted: new Map()};
		pictures.set(key, picture);
		image(`glyph?${new URLSearchParams({font, character: character.codePointAt(0)})}`).then(createImageBitmap).then(bitmap => {
			picture.bitmap = bitmap;
			onLoaded();
		}).catch(error => {
			console.debug(`Character ${key}: ${error.message}`);
			setTimeout(() => {
				if (pictures.get(key) === picture) {
					pictures.delete(key);
					onLoaded(); // asks again if it is still shown
				}
			}, RETRY_MILLIS);
		});
	}
	const {bitmap, tinted} = picture;
	if (!bitmap || color === '#ffffff') {
		return bitmap;
	}
	if (!tinted.has(color)) {
		const canvas = new OffscreenCanvas(bitmap.width, bitmap.height);
		const context = canvas.getContext('2d');
		context.drawImage(bitmap, 0, 0);
		context.globalCompositeOperation = 'multiply';
		context.fillStyle = color;
		context.fillRect(0, 0, bitmap.width, bitmap.height);
		context.globalCompositeOperation = 'destination-in';
		context.drawImage(bitmap, 0, 0);
		tinted.set(color, canvas);
	}
	return tinted.get(color);
}

/** The text's parts, sizes in font pixels: {letters}, {picture, font, width, height, ascent, advance} or {advance}; with color and style. */
function* partsOf(runs, defaultColor) {
	for (const [text, color, style = {}] of runs) {
		const id = style.font ?? DEFAULT_FONT;
		const font = fontOf(id);
		const look = {color: color ?? defaultColor, style};
		let letters = '';
		for (const character of text) {
			const picture = font?.pictures[character];
			const space = font?.spaces[character];
			if (!picture && space === undefined) {
				if (font || !PRIVATE_USE.test(character)) {
					letters += style.obfuscated && character !== ' ' ? OBFUSCATED[Math.floor(Math.random() * OBFUSCATED.length)] : character;
				}
				if (!style.bold) {
					continue; // else on its own: every bold letter is a pixel wider
				}
			}
			if (letters) {
				yield {...look, letters};
				letters = '';
			}
			if (picture) {
				const [width, height, ascent, advance] = picture;
				yield {...look, picture: character, font: id, width, height, ascent, advance};
			} else if (space !== undefined) {
				yield {...look, advance: space};
			}
		}
		if (letters) {
			yield {...look, letters};
		}
	}
}

/**
 * Where the parts of a text go on a canvas. The context's font must be set, 8 font pixels high.
 *
 * @param runs [[text, colour or null, style]], see WebMap.runs in the mod
 * @param u canvas pixels per font pixel
 * @return {width, parts}
 */
export function layoutText(context, runs, u) {
	const parts = [];
	let x = 0;
	for (const part of partsOf(runs, '#ffffff')) {
		const advance = (part.letters ? context.measureText(part.letters).width : part.advance * u) + (part.style.bold ? u : 0);
		parts.push({...part, x, advance});
		x += advance;
	}
	return {width: x, parts};
}

/** A text as elements of the page, where a font pixel is 2px. Made again once {@link onTextLoaded} says so. */
export function textElements(runs, defaultColor) {
	return [...partsOf(runs, defaultColor)].map(({color, style, letters, picture, font, width, height, ascent, advance}) => {
		const bold = style.bold ? 1 : 0;
		if (picture) {
			const bitmap = pictureOf(font, picture, color);
			const canvas = el('canvas', {className: 'text-picture', width: bitmap?.width ?? 1, height: bitmap?.height ?? 1});
			if (bitmap) {
				canvas.getContext('2d').drawImage(bitmap, 0, 0);
			}
			Object.assign(canvas.style, {width: `${2 * width}px`, height: `${2 * height}px`, verticalAlign: `${2 * (ascent - height)}px`,
				marginTop: `${-2 * height}px`, marginRight: `${2 * (advance + bold - width)}px`}); // no taller line for a tall picture
			return canvas;
		}
		const span = el('span', {textContent: letters ?? ''});
		if (!letters) {
			span.style.marginLeft = `${2 * (advance + bold)}px`;
			return span;
		}
		span.style.color = color;
		span.style.textDecoration = [style.underlined && 'underline', style.strikethrough && 'line-through'].filter(Boolean).join(' ');
		if (style.italic) {
			span.style.fontStyle = 'italic';
			span.style.fontSynthesis = 'style';
		}
		if (bold) {
			span.style.letterSpacing = '2px';
			span.style.textShadow = '2px 0 currentColor';
		}
		return span;
	});
}

/** Draws a text from {@link layoutText} with its top left corner there. */
export function drawText(context, {parts}, left, top, u) {
	const baseline = 7 * u;
	context.save();
	context.imageSmoothingEnabled = false;
	context.textAlign = 'left';
	context.textBaseline = 'alphabetic';
	for (const {x, advance, color, style, letters, picture, font, width, height, ascent} of parts) {
		context.save();
		context.translate(left + x, top);
		context.fillStyle = color;
		if (style.underlined) {
			context.fillRect(0, 8 * u, advance, u);
		}
		if (style.strikethrough) {
			context.fillRect(0, 3.5 * u, advance, u);
		}
		if (style.italic) {
			context.transform(1, 0, -0.25, 1, u, 0);
		}
		const bitmap = picture && pictureOf(font, picture, color);
		for (const offset of style.bold ? [0, u] : [0]) {
			if (letters) {
				context.fillText(letters, offset, baseline);
			} else if (bitmap) {
				context.drawImage(bitmap, offset, baseline - ascent * u, width * u, height * u);
			}
		}
		context.restore();
	}
	context.restore();
}
