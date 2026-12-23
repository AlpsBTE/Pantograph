// The bridge's port, and whether Minecraft with Pantograph can be reached on it. Also the toolbar popup.
const { ext, message, request } = globalThis.pantograph;
const DEFAULT_PORT = 47480;

for (const element of document.querySelectorAll('[data-i18n]')) {
  element.textContent = message(element.dataset.i18n);
}

const portInput = document.getElementById('port');
const status = document.getElementById('status');

function show(text, kind) {
  status.textContent = text;
  status.className = kind ?? '';
}

async function check() {
  show(message('optionsChecking'));
  const response = await request({ type: 'status' });
  if (response.error) {
    show(response.error, 'error');
    return;
  }
  const { version, inWorld } = response.result;
  show(message(inWorld ? 'optionsInWorld' : 'optionsNotInWorld', version), 'ok');
}

portInput.addEventListener('change', async () => {
  const port = Number(portInput.value);
  if (!Number.isInteger(port) || port < 1024 || port > 65535) {
    return;
  }
  await ext.storage.local.set({ port });
  check();
});
document.getElementById('check').addEventListener('click', check);

ext.storage.local.get({ port: DEFAULT_PORT }).then(({ port }) => {
  portInput.value = port;
  check();
});
