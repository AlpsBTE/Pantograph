// A button over Google Street View that makes Minecraft follow it: the player is /tpll'd to each panorama, and the
// camera turned as the view is. One Street View at a time: turning it on in one tab turns it off in the tab that had
// it, and in any other browser (the background script and the mod see to that).
//
// Where the view is: the page's URL has the panorama's position, heading and tilt
// (".../@48.2084,16.3727,3a,75y,125.02h,98.13t/data=!3m7!1e1..."), but Google only updates it once a drag has ended. The
// compass turns live, though (an element rotated by minus the heading), so while dragging, the heading comes from it,
// and the pitch from the mouse: Street View turns like a camera, so the drag's vertical distance gives the angle.
(() => {
  const { ext, message, request, toast, icon, isolatePointer } = globalThis.pantograph;

  /** How often the view is looked at; while dragging, each mouse move also sends it. */
  const POLL_MILLIS = 33;
  /** While nothing changes, how often to ask whether this tab still has the sync (another browser may take it). */
  const CHECK_MILLIS = 3000;
  /** Smaller changes aren't sent: degrees of heading and pitch, and degrees of latitude/longitude (about 10 cm). */
  const ANGLE_STEP = 0.2;
  const POSITION_STEP = 1e-6;
  /**
   * Street View's focal length, in CSS pixels, is this times half the view's height over tan(fov / 2), measured
   * against the pitch Google puts in the URL after drags at 30, 60 and 90 degrees fov and in windows of different
   * shapes (1.053 to 1.056). The URL's pitch replaces the estimate once Google writes it.
   */
  const FOCAL_FACTOR = 1.055;

  let button = null;
  let syncing = false;
  let starting = false;
  let compass = null;
  let sent = null;
  let inFlight = false;
  let lastCheck = 0;
  let lastProblem = null;
  /** The drag under way: where it began, the pitch then, and the camera's geometry. */
  let drag = null;
  /** The pitch from the last drag, until the URL has the real one: {pitch, href}. */
  let estimate = null;

  const normalize = (degrees) => ((degrees % 360) + 360) % 360;
  const clampPitch = (degrees) => Math.max(-90, Math.min(90, degrees));
  const toDegrees = (radians) => radians * 180 / Math.PI;
  const angleBetween = (a, b) => {
    const d = Math.abs(normalize(a) - normalize(b));
    return Math.min(d, 360 - d);
  };

  /** The Street View in a Google Maps URL: {lat, lon, heading, pitch}, or null if the page shows none. */
  function parseView(href) {
    const at = /\/@([^/?#]+)/.exec(href)?.[1];
    if (!at) {
      return null;
    }
    // Street View (and photo spheres) is layer "!1e1" in the data part; the 3D globe, with the same
    // "…a,…y,…h,…t" view, is "!1e3".
    if (!/!1e1(?!\d)/.test(href)) {
      return null;
    }
    const parts = at.split(',');
    const lat = Number(parts[0]);
    const lon = Number(parts[1]);
    if (!Number.isFinite(lat) || !Number.isFinite(lon) || Math.abs(lat) > 90 || Math.abs(lon) > 180) {
      return null;
    }
    let heading = 0;
    let tilt = 90;
    let fov = 90;
    for (const part of parts.slice(2)) {
      const match = /^(-?\d+(?:\.\d+)?)([a-z])$/.exec(part);
      if (match?.[2] === 'h') {
        heading = Number(match[1]);
      } else if (match?.[2] === 't') {
        tilt = Number(match[1]);
      } else if (match?.[2] === 'y') {
        fov = Number(match[1]);
      }
    }
    // Tilt: 0 looks straight down, 90 at the horizon, 180 straight up.
    return { lat, lon, heading: normalize(heading), pitch: clampPitch(tilt - 90), fov };
  }

  function rotation(element) {
    const match = /rotate\((-?\d+(?:\.\d+)?)deg\)/.exec(element.style.transform);
    return match ? Number(match[1]) : null;
  }

  /** The compass: the element turned by minus the URL's heading. Not looked for while facing north (others are turned by 0 too). */
  function findCompass(heading) {
    if (compass?.isConnected) {
      return compass;
    }
    compass = null;
    if (angleBetween(heading, 0) < 3) {
      return null;
    }
    for (const element of document.querySelectorAll('[style*="rotate("]')) {
      const degrees = rotation(element);
      if (degrees !== null && angleBetween(-degrees, heading) < 1) {
        compass = element;
        break;
      }
    }
    return compass;
  }

  /** The view shown now: the URL's, with the compass's live heading and the pitch from a drag the URL doesn't have yet. */
  function currentView() {
    const view = parseView(location.href);
    if (!view) {
      return null;
    }
    if (estimate?.href === location.href) {
      view.pitch = estimate.pitch;
    }
    // The compass shows whole degrees: where it agrees with the URL, the URL's heading is the finer one.
    const needle = findCompass(view.heading);
    const degrees = needle ? rotation(needle) : null;
    if (degrees !== null && angleBetween(-degrees, view.heading) > 0.5) {
      view.heading = normalize(-degrees);
    }
    return view;
  }

  function changed(view, before) {
    return !before
        || Math.abs(view.lat - before.lat) > POSITION_STEP || Math.abs(view.lon - before.lon) > POSITION_STEP
        || angleBetween(view.heading, before.heading) > ANGLE_STEP || Math.abs(view.pitch - before.pitch) > ANGLE_STEP;
  }

  let lastHref = null;

  function tick() {
    if (!syncing) {
      // Only whether the page shows a Street View, and only when its URL changed: this runs in every Maps tab.
      if (location.href !== lastHref) {
        lastHref = location.href;
        showButton(parseView(lastHref) !== null);
      }
      return;
    }
    const view = currentView();
    showButton(view !== null);
    if (inFlight) {
      return;
    }
    if (!view) {
      // Back on the map.
      stop();
    } else if (changed(view, sent)) {
      send(view);
    } else if (Date.now() - lastCheck > CHECK_MILLIS) {
      check();
    }
  }

  async function start() {
    const view = currentView();
    if (!view || starting) {
      return;
    }
    starting = true;
    render();
    const response = await request({ type: 'svStart', view });
    starting = false;
    if (response.error || !response.result.ok) {
      render();
      toast(response.error ?? response.result.message, true);
      return;
    }
    syncing = true;
    sent = view;
    lastCheck = Date.now();
    lastProblem = null;
    render();
    toast(response.result.message, false);
  }

  function stop() {
    if (syncing) {
      syncing = false;
      render();
      request({ type: 'svStop' });
    }
  }

  /** Turned off elsewhere: by another tab, another browser or the game. */
  function ended(text, error) {
    if (syncing) {
      syncing = false;
      render();
      toast(text, error);
    }
  }

  async function send(view) {
    inFlight = true;
    sent = view;
    lastCheck = Date.now();
    const response = await request({ type: 'svUpdate', view });
    inFlight = false;
    if (response.error) {
      if (response.unreachable) {
        ended(response.error, true);
      } else {
        problem(response.error);
      }
    } else if (!response.result.active) {
      ended(message(response.result.reason), false);
    } else {
      problem(response.result.message ?? null);
    }
  }

  async function check() {
    inFlight = true;
    lastCheck = Date.now();
    const response = await request({ type: 'svCheck' });
    inFlight = false;
    if (response.error ? response.unreachable : !response.result.active) {
      ended(response.error ?? message(response.result.reason), Boolean(response.error));
    }
  }

  /** Why the game couldn't follow (e.g. outside the server's area): shown once, until it changes. */
  function problem(text) {
    if (text && text !== lastProblem) {
      toast(text, true);
    }
    lastProblem = text;
  }

  function showButton(visible) {
    if (visible && !button) {
      createButton();
    }
    if (button && button.hidden === visible) {
      button.hidden = !visible;
    }
  }

  function createButton() {
    button = document.createElement('button');
    button.type = 'button';
    button.className = 'pantograph-sync';
    button.append(icon(), document.createElement('span'));
    button.addEventListener('click', (event) => {
      event.preventDefault();
      event.stopPropagation();
      if (syncing) {
        stop();
      } else {
        start();
      }
    });
    isolatePointer(button, ['dblclick', 'wheel']);
    document.body.append(button);
    render();
  }

  function render() {
    if (!button) {
      return;
    }
    button.setAttribute('aria-pressed', String(syncing));
    button.disabled = starting;
    button.lastElementChild.textContent = message(syncing ? 'syncOn' : 'syncOff');
    button.title = message(syncing ? 'syncOnTitle' : 'syncOffTitle');
  }

  // Dragging the view: the pitch follows the mouse. Captured on the window, before Street View's own handlers.
  addEventListener('pointerdown', (event) => {
    const view = syncing && event.button === 0 && event.target?.tagName === 'CANVAS' ? currentView() : null;
    if (!view) {
      return;
    }
    const rect = event.target.getBoundingClientRect();
    drag = {
      startY: event.clientY,
      startPitch: view.pitch,
      centerY: rect.top + rect.height / 2,
      focal: FOCAL_FACTOR * (rect.height / 2) / Math.tan(view.fov * Math.PI / 360),
    };
  }, true);
  addEventListener('pointermove', (event) => {
    if (!drag || !(event.buttons & 1)) {
      return;
    }
    // Dragging down turns the view up: the point under the mouse stays under it.
    const angle = (y) => toDegrees(Math.atan((y - drag.centerY) / drag.focal));
    estimate = { pitch: clampPitch(drag.startPitch + angle(event.clientY) - angle(drag.startY)), href: location.href };
    tick();
  }, true);
  for (const type of ['pointerup', 'pointercancel']) {
    addEventListener(type, () => {
      drag = null;
    }, true);
  }

  ext.runtime.onMessage.addListener((note, sender) => {
    if (sender.id === ext.runtime.id && note?.type === 'svStopped') {
      ended(message(note.reason), false);
    }
  });
  // Leaving the page: the game stops following it.
  addEventListener('pagehide', stop);
  setInterval(tick, POLL_MILLIS);
  tick();
})();
