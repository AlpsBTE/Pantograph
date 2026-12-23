// Shared by the content scripts (menu.js, streetview.js, geoadmin.js, llv.js): messages, requests to the mod through
// the background script, the map actions, and the toast at the bottom of the page.
globalThis.pantograph = (() => {
  const ext = globalThis.browser ?? globalThis.chrome;

  const TOAST_MILLIS = 4000;
  const ERROR_TOAST_MILLIS = 6000;

  const message = (key, ...args) => ext.i18n.getMessage(key, args.map(String));

  /** Asks the background script; answers {result} or {error, unreachable}, never rejects. */
  function request(payload) {
    const orphaned = { error: message('failed', 'reload the page') };
    try {
      // Fails when the extension was updated or reloaded: this page's script is orphaned.
      return ext.runtime.sendMessage(payload).then((response) => response ?? orphaned, () => orphaned);
    } catch (e) {
      return Promise.resolve(orphaned);
    }
  }

  /** The Pantograph icon, as an image for our elements on the maps' pages. */
  function icon(className = '') {
    const image = document.createElement('img');
    image.className = className;
    // The 16 px pixel-art logo, 8x upscaled: scaled down by whole numbers (with pixelated rendering) it stays crisp.
    image.src = ext.runtime.getURL('icons/128.png');
    image.alt = '';
    return image;
  }

  /** Keeps the page's map from taking presses on our element as presses on the map (or drags of Street View). */
  function isolatePointer(element, extraTypes = []) {
    for (const type of ['mousedown', 'mouseup', 'pointerdown', 'pointerup', ...extraTypes]) {
      element.addEventListener(type, (event) => event.stopPropagation());
    }
  }

  let toastElement = null;
  let toastTimer = 0;

  /** A short message at the bottom of the page, like Google's own snackbars. */
  function toast(text, error) {
    if (!text) {
      return;
    }
    if (!toastElement) {
      toastElement = document.createElement('div');
      toastElement.className = 'pantograph-toast';
      toastElement.setAttribute('role', 'status');
      toastElement.append(icon(), document.createElement('span'));
      document.body.append(toastElement);
    }
    toastElement.lastElementChild.textContent = text;
    toastElement.classList.toggle('pantograph-toast-error', Boolean(error));
    toastElement.classList.add('pantograph-toast-visible');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => toastElement.classList.remove('pantograph-toast-visible'), error ? ERROR_TOAST_MILLIS : TOAST_MILLIS);
  }

  /** The map's actions this extension knows, in the order they are shown. */
  const ACTIONS = [
    { id: 'teleport', label: 'actionTeleport' },
    { id: 'pos1', label: 'actionPos1' },
    { id: 'pos2', label: 'actionPos2' },
  ];

  /** A spot from decimal degrees as numbers or text ("47.1" or "47,1"), or null if it isn't one. */
  function spot(lat, lon) {
    const latitude = Number(String(lat).trim().replace(',', '.'));
    const longitude = Number(String(lon).trim().replace(',', '.'));
    if (!Number.isFinite(latitude) || !Number.isFinite(longitude) || Math.abs(latitude) > 90 || Math.abs(longitude) > 180) {
      return null;
    }
    return { lat: latitude, lon: longitude, key: `${latitude.toFixed(7)},${longitude.toFixed(7)}` };
  }

  /** Asks the mod which actions can be used at a spot, and calls apply(id, enabled, reason) for each. */
  function loadActionStates(at, apply) {
    return request({ type: 'actions', lat: at.lat, lon: at.lon }).then((response) => {
      for (const action of ACTIONS) {
        if (response.error) {
          apply(action.id, false, response.error);
          continue;
        }
        const state = response.result.actions?.find((candidate) => candidate.id === action.id);
        apply(action.id, Boolean(state?.enabled), state?.enabled ? null : (state?.reason ?? message('outdatedMod')));
      }
    });
  }

  /** Runs an action in Minecraft and shows the outcome. */
  function runAction(id, at) {
    return request({ type: 'run', action: id, lat: at.lat, lon: at.lon }).then((response) => {
      if (response.error) {
        toast(response.error, true);
      } else {
        toast(response.result.message, !response.result.ok);
      }
    });
  }

  /**
   * A row with the actions, for the coordinates popups of the GIS sites (geoadmin.js, llv.js). close() closes the
   * popup once an action runs.
   */
  function actionPanel(at, close) {
    const panel = document.createElement('div');
    panel.className = 'pantograph-panel';
    panel.dataset.pantographSpot = at.key;

    const heading = document.createElement('span');
    heading.className = 'pantograph-panel-heading';
    heading.append(icon(), document.createTextNode(message('panelHeading')));
    panel.append(heading);

    // The buttons stay on one line; if the popup is too narrow for them and the heading, the heading goes above.
    const group = document.createElement('span');
    group.className = 'pantograph-panel-buttons';
    panel.append(group);

    const buttons = new Map();
    for (const action of ACTIONS) {
      const button = document.createElement('button');
      button.type = 'button';
      button.className = 'pantograph-panel-button';
      button.textContent = message(action.label);
      button.title = message('actionTooltip');
      button.addEventListener('click', (event) => {
        event.preventDefault();
        event.stopPropagation();
        if (button.getAttribute('aria-disabled') === 'true') {
          toast(button.title, true);
          return;
        }
        close();
        runAction(action.id, at);
      });
      buttons.set(action.id, button);
      group.append(button);
    }
    isolatePointer(panel, ['dblclick', 'contextmenu']);

    loadActionStates(at, (id, enabled, reason) => {
      const button = buttons.get(id);
      button.setAttribute('aria-disabled', String(!enabled));
      button.title = enabled ? message('actionTooltip') : reason;
    });
    return panel;
  }

  /** Calls scan() now and, once per batch, whenever the page changes. */
  function watch(scan) {
    let scheduled = false;
    new MutationObserver(() => {
      if (!scheduled) {
        scheduled = true;
        queueMicrotask(() => {
          scheduled = false;
          scan();
        });
      }
    }).observe(document.body, { childList: true, subtree: true, characterData: true, attributeFilter: ['href'] });
    scan();
  }

  return {
    ext, message, request, toast, icon, isolatePointer, ACTIONS, spot, loadActionStates, runAction, actionPanel, watch,
  };
})();
