// The mod's pixel glyphs (Ui), '#' = pixel, by rows.
import {el} from './dom.js';

const GLYPHS = {
	star: '...#... ..###.. ####### .#####. ..###.. .##.##. ##...##',
	run: '.#..... .##.... .###... .####.. .###... .##.... .#.....',
	edit: '.....## ....### ...###. ..###.. .###... ###.... ##.....',
	delete: '#.....# .#...#. ..#.#.. ...#... ..#.#.. .#...#. #.....#',
	plus: '...#... ...#... ...#... ####### ...#... ...#... ...#...',
	back: '...#... ..#.... .#..... ####### .#..... ..#.... ...#...',
	check: '....... ......# .....## #...##. ##.##.. .###... ..#....',
	eye: '...#####... .##.....##. #...###...# #...###...# #...###...# .##.....##. ...#####...',
	eyeClosed: '........... ........... #.........# .##.....##. ...#####... .#...#...#. ...........',
	grip: '#.# ... #.# ... #.# ... #.#',
	map: '########## #..#.....# #..#.....# #..####### #..#.....# #..#.....# ####.....# #..#.....# #..#.....# ##########',
	orthophoto: '########## #........# #.##.....# #.##..#..# #....###.# #.#.###### ########## ##########',
	satellite: '...####... .###..###. .#.#..#.#. ########## #..#..#..# #..#..#..# ########## .#.#..#.#. .###..###. ...####...',
	other: '....##.... ..######.. ########## ..######.. ....##.... ##......## ..##..##.. ....##....'
};

const SVG = 'http://www.w3.org/2000/svg';
const PIXEL_SIZE = 2;

/** An element per glyph, to copy. */
const DRAWN = Object.fromEntries(Object.entries(GLYPHS).map(([name, pixels]) => {
	const rows = pixels.split(' ');
	const svg = document.createElementNS(SVG, 'svg');
	svg.setAttribute('viewBox', `0 0 ${rows[0].length} ${rows.length}`);
	svg.setAttribute('width', PIXEL_SIZE * rows[0].length);
	svg.setAttribute('height', PIXEL_SIZE * rows.length);
	svg.setAttribute('class', 'glyph');
	const path = document.createElementNS(SVG, 'path');
	path.setAttribute('d', rows.flatMap((row, y) => [...row].map((pixel, x) => pixel === '#' ? `M${x} ${y}h1v1h-1z` : '')).join(''));
	svg.append(path);
	return [name, svg];
}));

/** A glyph in the text's colour. */
export const glyph = name => DRAWN[name].cloneNode(true);

/** The star that makes something a favourite. */
export function star(favorite, title, onclick) {
	return el('button', {className: favorite ? 'star on' : 'star', title, onclick: event => {
		event.stopPropagation(); // not a click on what it is in
		onclick();
	}}, glyph('star'));
}
