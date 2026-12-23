// Adds Pantograph's actions to geoland.at's right-click menu on the map (Austria), right below its title, and runs them
// in Minecraft through the background script.
//
// The site is WebGIS (E.S.T.). Its map menu is an element with the classes "webgis-contextmenu icons" (its tools'
// menus add "webgis-tool-contextmenu"), which it empties and fills again at each right-click, and hides on any click
// in it. It lists map services and doesn't show the spot, so geoland-page.js, in the page's context, says where the
// right-click was. Our entries use the site's classes, so they look like its own.
(() => {
  const { ext, message, toast, ACTIONS, spot, loadActionStates, runAction, watch } = globalThis.pantograph;

  /** The menu opens as the button is released: a spot older than this is from an earlier right-click. */
  const SPOT_MILLIS = 5000;

  /** The spot last right-clicked, until the menu has opened for it. */
  let pending = null;

  document.addEventListener('pantograph-geoland-spot', (event) => {
    try {
      const detail = JSON.parse(event.detail);
      const at = spot(detail?.lat, detail?.lon);
      pending = at && { at, time: Date.now() };
    } catch (e) {
      pending = null;
    }
  });

  function scan() {
    for (const menu of document.querySelectorAll('.webgis-contextmenu:not(.webgis-tool-contextmenu)')) {
      const list = menu.querySelector(':scope > ul');
      const title = list?.querySelector(':scope > .webgis-menu-item-title');
      // Ours are already there unless the site has refilled the menu for a new right-click.
      if (!title || list.querySelector(':scope > .pantograph-menu-item')) {
        continue;
      }
      if (!pending || Date.now() - pending.time > SPOT_MILLIS) {
        continue;
      }
      const { at } = pending;
      pending = null;
      addEntries(title, at);
    }
  }

  function addEntries(title, at) {
    // A heading as the site's own ("Karten Dienste"), then the actions.
    const heading = document.createElement('li');
    heading.className = 'webgis-toolbox-tool-item pantograph-menu-item pantograph-menu-heading';
    const text = document.createElement('i');
    text.textContent = `${message('panelHeading')} · ${at.lat.toFixed(6)}, ${at.lon.toFixed(6)}`;
    heading.append(text);
    heading.addEventListener('click', (event) => event.stopPropagation());

    const entries = new Map();
    for (const action of ACTIONS) {
      const entry = document.createElement('li');
      entry.className = 'webgis-toolbox-tool-item pantograph-menu-item pantograph-menu-action';
      entry.setAttribute('role', 'menuitem');
      entry.tabIndex = 0;
      entry.textContent = message(action.label);
      entry.title = message('actionTooltip');
      entry.style.backgroundImage = `url("${ext.runtime.getURL('icons/128.png')}")`;
      // The click goes on to the menu, which hides itself.
      const activate = () => {
        if (entry.getAttribute('aria-disabled') === 'true') {
          toast(entry.title, true);
        } else {
          runAction(action.id, at);
        }
      };
      entry.addEventListener('click', activate);
      entry.addEventListener('keydown', (event) => {
        if (event.key === 'Enter' || event.key === ' ') {
          event.preventDefault();
          entry.click();
        }
      });
      entries.set(action.id, entry);
    }
    title.after(heading, ...entries.values());

    loadActionStates(at, (id, enabled, reason) => {
      const entry = entries.get(id);
      entry.setAttribute('aria-disabled', String(!enabled));
      entry.title = enabled ? message('actionTooltip') : reason;
    });
  }

  watch(scan);
})();
