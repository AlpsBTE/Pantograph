// Making elements.

/** Sets an element's tooltip: a text, and a keyboard shortcut shown in grey after its first line. */
export function setTip(target, text, key = '') {
	if (target.dataset.tip === text && target.dataset.key === key) {
		return; // asked for with every report from the game
	}
	target.dataset.tip = text;
	target.dataset.key = key;
	if (!target.textContent.trim()) {
		target.setAttribute('aria-label', text.split('\n')[0]);
	}
}

/** An element with properties, and children (nothing for null). Its title is a tooltip like the game's. */
export function el(tag, {title, ...properties} = {}, ...children) {
	const element = Object.assign(document.createElement(tag), properties);
	element.append(...children.filter(child => child !== null && child !== undefined));
	if (title) {
		setTip(element, title);
	}
	return element;
}
