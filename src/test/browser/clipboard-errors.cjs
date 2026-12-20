const {test} = require('node:test');
const assert = require('node:assert/strict');
const {readFileSync} = require('node:fs');
const {resolve} = require('node:path');
const {runInNewContext} = require('node:vm');

test('clipboard permission fallback retains original error in browser log', async () => {
  const failure = new Error('clipboard permission denied by browser');
  const logged = [];
  const buttons = [{}, {}];
  const canvas = {focus() {}, addEventListener() {}};
  const status = {};
  let Viewer;
  runInNewContext(readFileSync(resolve(__dirname, '../../main/resources/META-INF/frontend/vaadmin-rdp-viewer.js'), 'utf8'), {
    HTMLElement: class {
      attachShadow() {
        return {querySelector: selector => selector === 'canvas' ? canvas : status, querySelectorAll: () => buttons};
      }
    },
    customElements: {define(_name, constructor) {Viewer = constructor;}},
    navigator: {clipboard: {readText: async () => {throw failure;}, writeText: async () => {throw failure;}}},
    console: {error(message, error) {logged.push([message, error]);}},
    setTimeout,
    clearTimeout
  });

  const viewer = new Viewer();
  viewer.$server = {offerText() {}};
  await buttons[0].onclick();
  assert.equal(status.textContent, '浏览器未允许写入剪贴板');
  await buttons[1].onclick();
  assert.equal(status.textContent, '浏览器未允许读取剪贴板，可在桌面中按 Ctrl+V');

  viewer.keyboard({code: 'KeyV', ctrlKey: true, metaKey: false, repeat: false, preventDefault() {}}, true);
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(status.textContent, '浏览器未允许粘贴，请检查剪贴板权限');

  const copy = viewer.copySelection();
  viewer.setRemoteText('remote text');
  await copy;
  assert.equal(status.textContent, '远端文本已就绪，请点「复制远端文本」');
  assert.equal(logged.length, 4);
  assert.ok(logged.every(([, error]) => error === failure));
});

test('synchronous clipboard denial keeps remote text available for manual retry', async () => {
  const failure = new Error('sensitive permission diagnostic');
  const logged = [];
  const buttons = [{}, {}];
  const canvas = {focus() {}, addEventListener() {}};
  const status = {};
  let Viewer;
  runInNewContext(readFileSync(resolve(__dirname, '../../main/resources/META-INF/frontend/vaadmin-rdp-viewer.js'), 'utf8'), {
    HTMLElement: class {
      attachShadow() {
        return {querySelector: selector => selector === 'canvas' ? canvas : status, querySelectorAll: () => buttons};
      }
    },
    customElements: {define(_name, constructor) {Viewer = constructor;}},
    navigator: {clipboard: {write() {throw failure;}}},
    ClipboardItem: class {},
    Blob,
    console: {error(message, error) {logged.push([message, error]);}},
    setTimeout,
    clearTimeout
  });
  const viewer = new Viewer();
  const copy = viewer.copySelection();
  viewer.setRemoteText('remote selection');
  await copy;
  assert.equal(status.textContent, '远端文本已就绪，请点「复制远端文本」');
  assert.equal(buttons[0].disabled, false);
  assert.equal(logged[0][1], failure);
});

test('clipboard reads completing after disconnect never write to the replacement session', async () => {
  const buttons = [{}, {}];
  const canvas = {focus() {}, addEventListener() {}};
  const status = {};
  let resolveRead;
  let Viewer;
  const offered = [];
  runInNewContext(readFileSync(resolve(__dirname, '../../main/resources/META-INF/frontend/vaadmin-rdp-viewer.js'), 'utf8'), {
    HTMLElement: class {
      attachShadow() {
        return {querySelector: selector => selector === 'canvas' ? canvas : status, querySelectorAll: () => buttons};
      }
    },
    customElements: {define(_name, constructor) {Viewer = constructor;}},
    navigator: {clipboard: {readText: () => new Promise(resolve => {resolveRead = resolve;})}},
    console,
    setTimeout,
    clearTimeout
  });
  const viewer = new Viewer();
  viewer.$server = {offerText(text) {offered.push(text);}, pasteShortcut() {}};
  const read = buttons[1].onclick();
  viewer.closeDesktop();
  resolveRead('previous desktop content');
  await read;
  assert.deepEqual(offered, []);
  assert.equal(status.textContent, '已断开');

  viewer.keyboard({code: 'KeyV', ctrlKey: true, metaKey: false, repeat: false, preventDefault() {}}, true);
  viewer.closeDesktop();
  resolveRead('previous keyboard paste');
  await new Promise(resolve => setImmediate(resolve));
  assert.deepEqual(offered, []);
  assert.equal(status.textContent, '已断开');
});
