import assert from 'node:assert/strict';
import test from 'node:test';
import {APPEARANCE_KEY, DEFAULT_APPEARANCE, initialAppearance, adoptLegacyAppearance} from './appearance.ts';
import {preferenceCacheKey} from './cache.ts';
import {clearStorageKeepingWorkspaceChoices, rememberWorkspace} from './workspace.ts';
import {createPreferenceSession} from './session.ts';

function storage() {
  const entries = new Map();
  return {getItem: key => entries.get(key) ?? null, setItem: (key, value) => entries.set(key, value),
    removeItem: key => entries.delete(key), clear: () => entries.clear()};
}

test('a verified account claims old device settings once, and logout preserves only its visual choices', t => {
  const local = storage(), session = storage();
  for (const [key, value] of Object.entries({localStorage: local, sessionStorage: session})) {
    const previous = Object.getOwnPropertyDescriptor(globalThis, key);
    Object.defineProperty(globalThis, key, {configurable: true, value});
    t.after(() => previous ? Object.defineProperty(globalThis, key, previous) : delete globalThis[key]);
  }
  const aliceKey = preferenceCacheKey('alice', APPEARANCE_KEY);
  local.setItem('sp.theme', 'system');
  local.setItem('sp.globalSize', 'small');
  const expected = {preset: 'classic', mode: 'system', size: 'small'};
  assert.deepEqual(initialAppearance(), expected);
  adoptLegacyAppearance('alice');
  assert.deepEqual(initialAppearance('alice'), expected);
  assert.equal(JSON.parse(local.getItem(aliceKey)).seedIfMissing, true);
  assert.deepEqual(initialAppearance('bob'), DEFAULT_APPEARANCE);

  rememberWorkspace('alice', 'shared-workspace');
  local.setItem(aliceKey, JSON.stringify({version: 1, value: {...expected, preset: 'google', secret: 'private'}, dirty: true}));
  local.setItem('sp.preference.v1.alice.business.draft.appearance.v1', 'private');
  clearStorageKeepingWorkspaceChoices();
  assert.deepEqual(JSON.parse(local.getItem(aliceKey)), {version: 1, value: {...expected, preset: 'google'}, dirty: true});
  assert.equal(local.getItem('sp.preference.v1.alice.business.draft.appearance.v1'), null);
  assert.deepEqual(initialAppearance('bob'), DEFAULT_APPEARANCE);
});

test('migration uploads the old choice only for an empty account, leaving a server preference authoritative', async () => {
  for (const existing of [undefined, {preset: 'google', mode: 'light', size: 'large'}]) {
    const legacy = {...DEFAULT_APPEARANCE, mode: 'dark'}, writes = [], changes = [];
    const owner = createPreferenceSession({initial: legacy, seedIfMissing: true,
      load: async () => existing, save: async next => {writes.push(next);},
      current: () => true, failure: () => {}, change: (value, dirty) => {changes.push([value, dirty]);}});
    await owner.load();
    await new Promise(resolve => setImmediate(resolve));
    assert.deepEqual(changes.at(-1), [existing ?? legacy, false]);
    assert.deepEqual(writes, existing ? [] : [legacy]);
    owner.dispose();
  }
});
