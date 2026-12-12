import assert from 'node:assert/strict';
import test from 'node:test';

const store = new Map();
globalThis.localStorage = {
  getItem: (k) => (store.has(k) ? store.get(k) : null),
  setItem: (k, v) => { store.set(k, String(v)); },
  removeItem: (k) => { store.delete(k); },
  clear: () => { store.clear(); },
  key: (i) => Array.from(store.keys())[i] ?? null,
  get length() { return store.size; },
};

const {
  checkAndUpgradeCacheVersion,
  clearI18nCaches,
  readStoredLanguages,
  readStoredMessages,
  readStoredNamespaces,
  writeStoredLanguages,
  writeStoredMessages,
  writeStoredNamespaces,
} = await import('./i18nCache.ts');

test('i18nCache persists messages, loaded namespaces, and languages and clears on upgrade', () => {
  store.clear();
  store.set('sp.i18n.version', '1');
  store.set('sp.i18n.messages.zh-CN', JSON.stringify({old: 'value'}));
  checkAndUpgradeCacheVersion();
  assert.equal(readStoredMessages('zh-CN'), undefined);
  assert.equal(store.get('sp.i18n.version'), '2');

  writeStoredMessages('zh-CN', {'menu.home': '首页'});
  writeStoredNamespaces('zh-CN', ['menu', 'common', 'menu']);
  writeStoredLanguages([{code: 'zh-CN', name: '中文'}]);

  assert.deepEqual(readStoredMessages('zh-CN'), {'menu.home': '首页'});
  assert.deepEqual(readStoredNamespaces('zh-CN'), ['common', 'menu']);
  assert.deepEqual(readStoredLanguages(), [{code: 'zh-CN', name: '中文'}]);

  clearI18nCaches();
  assert.equal(readStoredMessages('zh-CN'), undefined);
  assert.deepEqual(readStoredNamespaces('zh-CN'), []);
  assert.equal(readStoredLanguages(), undefined);
});
