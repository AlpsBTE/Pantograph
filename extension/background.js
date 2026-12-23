// Talks to the Pantograph mod's browser bridge (docs/browser-bridge.md) for the content script: content scripts
// can't call 127.0.0.1 themselves, the page's CORS rules apply to them.

const ext = globalThis.browser ?? globalThis.chrome;

const DEFAULT_PORT = 47480;
/** API version this extension speaks, sent with every request. */
const API_VERSION = 1;
/** Setting a corner waits up to 5 s for the server's answer. */
const TIMEOUT_MILLIS = 8000;

class BridgeError extends Error {
  constructor(message, unreachable, status = 0) {
    super(message);
    this.unreachable = unreachable;
    this.status = status;
  }
}

// The port, read from storage once each time the browser starts this script, rather than for every request.
let portRead = null;

function port() {
  portRead ??= ext.storage.local.get({ port: DEFAULT_PORT }).then(({ port }) => port);
  return portRead;
}

ext.storage.onChanged.addListener((changes, area) => {
  if (area === 'local' && changes.port) {
    portRead = Promise.resolve(changes.port.newValue ?? DEFAULT_PORT);
  }
});

async function call(path, init = {}) {
  const bridgePort = await port();
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), TIMEOUT_MILLIS);
  let response;
  try {
    response = await fetch(`http://127.0.0.1:${bridgePort}${path}`, {
      ...init,
      headers: { 'X-Pantograph': String(API_VERSION), ...(init.headers ?? {}) },
      cache: 'no-store',
      credentials: 'omit',
      signal: controller.signal,
    });
  } catch (e) {
    throw new BridgeError(ext.i18n.getMessage('unreachable', [String(bridgePort)]), true);
  } finally {
    clearTimeout(timer);
  }
  const json = await response.json().catch(() => ({}));
  if (response.status === 404) {
    // A mod from before this action (or before the bridge's API version).
    throw new BridgeError(ext.i18n.getMessage('outdatedMod'), false);
  }
  if (!response.ok) {
    throw new BridgeError(json.error ?? `HTTP ${response.status}`, false, response.status);
  }
  return json;
}

// Street View sync (streetview.js): one tab at a time. The tab that turns it on takes it over and the one that had it
// is told; the mod does the same across browsers, refusing the updates of a session it has replaced (409). Kept in
// session storage, as the background script may be stopped between messages.

const NO_SYNC = { tabId: null, session: null };

let syncRead = null;

function currentSync() {
  syncRead ??= ext.storage.session.get({ sync: NO_SYNC }).then(({ sync }) => sync);
  return syncRead;
}

function setSync(sync) {
  syncRead = Promise.resolve(sync);
  return ext.storage.session.set({ sync });
}

const owns = (sync, tabId) => sync.session !== null && sync.tabId === tabId;

/** Stops the sync, here and in the game. */
async function stopSync(sync) {
  await setSync(NO_SYNC);
  await post('/v1/streetview/stop', { session: sync.session });
}

/** The game no longer follows this tab's session: replaced in another browser, or the player left the world. */
async function endedInGame() {
  await setSync(NO_SYNC);
  return { active: false, reason: 'syncEnded' };
}

const post = (path, body) => call(path, {
  method: 'POST',
  headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify(body),
});

const viewBody = (view) => ({ lat: view.lat, lon: view.lon, heading: view.heading, pitch: view.pitch });

async function streetView(message, tabId) {
  const sync = await currentSync();
  const ours = owns(sync, tabId);
  switch (message.type) {
    case 'svStart': {
      const result = await post('/v1/streetview/start', viewBody(message.view));
      if (result.ok) {
        await setSync({ tabId, session: result.session });
        if (sync.tabId !== null && sync.tabId !== tabId) {
          ext.tabs.sendMessage(sync.tabId, { type: 'svStopped', reason: 'syncMovedTab' }).catch(() => {});
        }
      }
      return { ok: result.ok, message: result.message };
    }
    case 'svUpdate': {
      if (!ours) {
        return { active: false, reason: 'syncMovedTab' };
      }
      try {
        const result = await post('/v1/streetview/update', { session: sync.session, ...viewBody(message.view) });
        return { active: true, message: result.message };
      } catch (e) {
        if (e.status === 409) {
          return endedInGame();
        }
        throw e;
      }
    }
    case 'svCheck': {
      if (!ours) {
        return { active: false, reason: 'syncMovedTab' };
      }
      const result = await call(`/v1/streetview?${new URLSearchParams({ session: sync.session })}`);
      return result.active ? { active: true } : endedInGame();
    }
    case 'svStop':
      if (ours) {
        await stopSync(sync);
      }
      return {};
    default:
      throw new BridgeError('Unknown request', false);
  }
}

// A closed tab stops its sync.
ext.tabs.onRemoved.addListener(async (tabId) => {
  const sync = await currentSync();
  if (owns(sync, tabId)) {
    stopSync(sync).catch(() => {});
  }
});

async function handle(message, sender) {
  if (typeof message?.type === 'string' && message.type.startsWith('sv')) {
    if (sender.tab?.id === undefined) {
      throw new BridgeError('Street View sync needs a tab', false);
    }
    return streetView(message, sender.tab.id);
  }
  switch (message?.type) {
    case 'status':
      return call('/v1/status');
    case 'actions': {
      const query = new URLSearchParams({ lat: String(message.lat), lon: String(message.lon) });
      return call(`/v1/actions?${query}`);
    }
    case 'run':
      if (!/^[a-z0-9]+$/.test(message.action)) {
        throw new BridgeError('Unknown action', false);
      }
      return post(`/v1/actions/${message.action}`, { lat: message.lat, lon: message.lon });
    default:
      throw new BridgeError('Unknown request', false);
  }
}

ext.runtime.onMessage.addListener((message, sender, sendResponse) => {
  // Only from this extension's own pages and content scripts.
  if (sender.id !== ext.runtime.id) {
    return false;
  }
  handle(message, sender).then(
    (result) => sendResponse({ result }),
    (e) => sendResponse({ error: e.message, unreachable: Boolean(e.unreachable) }),
  );
  return true;
});
