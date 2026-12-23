// Adds Pantograph's actions to Google Maps' right-click menu, right below its first entry (the coordinates of the
// clicked spot), and runs them in Minecraft through the background script.
//
// Google's markup is generated and its class names change, so only stable parts are relied on: the menu is an
// element with role="menu", its entries have role="menuitem…", and the coordinates entry reads "lat, lon". Our
// entries are copies of that entry, so they look like Google's own in every theme and language.
(() => {
  const { message, toast, icon, isolatePointer, ACTIONS, loadActionStates, runAction } = globalThis.pantograph;

  const MARK = 'data-pantograph-action';
  const COORDINATES = /^\s*(-?\d{1,2}(?:\.\d+)?)\s*,\s*(-?\d{1,3}(?:\.\d+)?)\s*$/;

  /** The coordinates entry of a menu and its position, or null. */
  function coordinatesEntry(menu) {
    for (const entry of menu.querySelectorAll('[role^="menuitem"]')) {
      if (entry.hasAttribute(MARK)) {
        continue;
      }
      const match = COORDINATES.exec(entry.textContent);
      if (match) {
        const lat = Number(match[1]);
        const lon = Number(match[2]);
        if (Math.abs(lat) <= 90 && Math.abs(lon) <= 180) {
          return { entry, lat, lon, text: entry.textContent.trim() };
        }
      }
      // Only the first entries are looked at: the coordinates come first.
      return null;
    }
    return null;
  }

  function scan() {
    for (const menu of document.querySelectorAll('[role="menu"]')) {
      const found = coordinatesEntry(menu);
      const ours = menu.querySelectorAll(`[${MARK}]`);
      if (!found) {
        ours.forEach((entry) => entry.remove());
        continue;
      }
      // Google may reuse the menu for the next right-click: ours must be for the spot it shows now.
      if (ours.length === ACTIONS.length && ours[0].dataset.pantographSpot === found.text
          && ours[0].previousElementSibling === found.entry) {
        continue;
      }
      ours.forEach((entry) => entry.remove());
      addEntries(menu, found);
    }
  }

  function addEntries(menu, spot) {
    const entries = ACTIONS.map((action) => makeEntry(menu, spot, action));
    spot.entry.after(...entries);
    keepOnScreen(menu);
    loadActionStates(spot, (id, enabled, reason) => {
      setEnabled(entries.find((entry) => entry.getAttribute(MARK) === id), enabled, reason);
    });
  }

  /** A copy of the coordinates entry with our label, without Google's handlers and tracking attributes. */
  function makeEntry(menu, spot, action) {
    const entry = spot.entry.cloneNode(true);
    for (const attribute of ['jsaction', 'jslog', 'ved', 'vet', 'data-index', 'id', 'aria-checked']) {
      entry.removeAttribute(attribute);
    }
    entry.querySelectorAll('[jsaction],[jslog],[ved],[vet],[id]').forEach((element) => {
      ['jsaction', 'jslog', 'ved', 'vet', 'id'].forEach((attribute) => element.removeAttribute(attribute));
    });
    entry.setAttribute('role', 'menuitem');
    entry.setAttribute(MARK, action.id);
    entry.dataset.pantographSpot = spot.text;
    entry.classList.add('pantograph-entry');

    // The innermost element holds the text; give it ours and the icon.
    let label = entry;
    while (label.firstElementChild) {
      label = label.firstElementChild;
      // Each wrapper fills the entry, so the icon sits at its right edge.
      label.classList.add('pantograph-fill');
    }
    label.textContent = message(action.label);
    label.classList.add('pantograph-label');
    label.append(icon('pantograph-icon'));
    entry.title = message('actionTooltip');

    const activate = (event) => {
      event.preventDefault();
      event.stopPropagation();
      run(menu, entry, spot, action);
    };
    entry.addEventListener('click', activate, true);
    entry.addEventListener('keydown', (event) => {
      if (event.key === 'Enter' || event.key === ' ') {
        activate(event);
      }
    }, true);
    isolatePointer(entry);
    return entry;
  }

  /** A disabled entry has its reason as title. */
  function setEnabled(entry, enabled, reason) {
    entry.setAttribute('aria-disabled', String(!enabled));
    entry.title = enabled ? message('actionTooltip') : reason;
  }

  function run(menu, entry, spot, action) {
    closeMenu(menu);
    if (entry.getAttribute('aria-disabled') === 'true') {
      toast(entry.title, true);
      return;
    }
    runAction(action.id, spot);
  }

  /** Closes Google's menu as Escape does. */
  function closeMenu(menu) {
    menu.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', code: 'Escape', keyCode: 27, which: 27, bubbles: true }));
  }

  /** Google placed the menu for its own height: move it up if our entries push it off the bottom. */
  function keepOnScreen(menu) {
    const overflow = menu.getBoundingClientRect().bottom - window.innerHeight + 8;
    const top = parseFloat(menu.style.top);
    if (overflow > 0 && !Number.isNaN(top)) {
      menu.style.top = `${Math.max(0, top - overflow)}px`;
    }
  }

  // The menu is created or filled when the map is right-clicked. The page changes all the time while the map moves,
  // so changes are only watched for a moment after a right-click; looked at once per batch.
  const WATCH_MILLIS = 3000;
  let scheduled = false;
  let unwatchTimer = 0;
  const observer = new MutationObserver(() => {
    if (!scheduled) {
      scheduled = true;
      queueMicrotask(() => {
        scheduled = false;
        scan();
      });
    }
  });
  addEventListener('contextmenu', () => {
    observer.observe(document.body, { childList: true, subtree: true, characterData: true });
    clearTimeout(unwatchTimer);
    unwatchTimer = setTimeout(() => observer.disconnect(), WATCH_MILLIS);
  }, true);
  scan();
})();
