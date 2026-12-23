// Adds Pantograph's actions to the popup map.geo.admin.ch (swisstopo) opens on a right-click (or a long press), at the
// top of its Position tab, and runs them in Minecraft through the background script.
//
// The site is the open-source geoadmin web-mapviewer. Its class names are scoped and may change, but its end-to-end
// tests rely on data-cy attributes, so those are what is used: the popup is data-cy="location-popup", the WGS 84
// coordinates in it data-cy="location-popup-wgs84" ("46.948090, 7.447440", latitude first).
(() => {
  const { spot, actionPanel, watch } = globalThis.pantograph;

  const COORDINATES = /^\s*(-?\d{1,2}(?:\.\d+)?)\s*,\s*(-?\d{1,3}(?:\.\d+)?)\s*$/;

  function scan() {
    for (const popup of document.querySelectorAll('[data-cy="location-popup"]')) {
      const value = popup.querySelector('[data-cy="location-popup-wgs84"]');
      const match = value && COORDINATES.exec(value.textContent);
      const at = match && spot(match[1], match[2]);
      const existing = popup.querySelector('.pantograph-panel');
      // The popup stays open on the next right-click, with the new spot's coordinates.
      if (existing && existing.dataset.pantographSpot === at?.key) {
        continue;
      }
      existing?.remove();
      if (!at) {
        continue;
      }
      const panel = actionPanel(at, () => close(popup));
      const coordinates = value.closest('.location-popup-coordinates');
      if (coordinates) {
        // Above the coordinates: the popup's content scrolls, and below them it would be out of sight.
        panel.classList.add('pantograph-panel-above');
        coordinates.before(panel);
      } else {
        (popup.querySelector('.map-popover-content') ?? popup).append(panel);
      }
    }
  }

  /** Closes the popup with its × button, the last of its header's buttons. */
  function close(popup) {
    const buttons = popup.querySelectorAll('[data-cy="map-popover-close-button"]');
    buttons[buttons.length - 1]?.click();
  }

  watch(scan);
})();
