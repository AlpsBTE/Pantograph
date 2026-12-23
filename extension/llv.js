// Adds Pantograph's actions to the popup map.geo.llv.li (Liechtenstein) opens on a right-click (or a long press), below
// the coordinates, and runs them in Minecraft through the background script.
//
// The site is GeoMapFish: the popup is an element with the classes "popover gmf-contextualdata", whose
// ".popover-body" Angular fills with a table of coordinates for each right-click. The spot is read from the body's
// Google Street View link ("...&ll=47.1415,9.5215&..."), which has the coordinates at full precision; failing that,
// from the WGS 84 row of the table ("47.14150 / 9.52150", latitude first).
(() => {
  const { spot, actionPanel, watch } = globalThis.pantograph;

  const LINK = /[?&](?:cb)?ll=(-?\d+(?:\.\d+)?),(-?\d+(?:\.\d+)?)/;
  const ROW = /^\s*(-?\d{1,2}[.,]\d+)\s*\/\s*(-?\d{1,3}[.,]\d+)\s*$/;

  function spotIn(body) {
    for (const link of body.querySelectorAll('a[href]')) {
      const match = LINK.exec(link.getAttribute('href'));
      const at = match && spot(match[1], match[2]);
      if (at) {
        return at;
      }
    }
    for (const cell of body.querySelectorAll('td')) {
      const match = ROW.exec(cell.textContent);
      const at = match && spot(match[1], match[2]);
      if (at) {
        return at;
      }
    }
    return null;
  }

  function scan() {
    for (const popover of document.querySelectorAll('.popover.gmf-contextualdata')) {
      const body = popover.querySelector('.popover-body');
      const at = body && spotIn(body);
      // Our row sits beside the body, which Angular refills for the next right-click.
      const existing = popover.querySelector(':scope > .pantograph-panel');
      if (existing && existing.dataset.pantographSpot === at?.key) {
        continue;
      }
      existing?.remove();
      if (!at) {
        continue;
      }
      const panel = actionPanel(at, () => {
        // As GeoMapFish hides it when the map is clicked.
        popover.style.display = 'none';
      });
      panel.classList.add('pantograph-panel-popover');
      body.after(panel);
    }
  }

  watch(scan);
})();
