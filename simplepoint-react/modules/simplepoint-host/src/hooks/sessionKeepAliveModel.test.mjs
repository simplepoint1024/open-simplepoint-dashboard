import assert from 'node:assert/strict';
import {test} from 'node:test';
import {evaluateSessionWatch} from './sessionKeepAliveModel.ts';

test('never touches server when user is genuinely idle', () => {
  const base = 1_700_000_000_000;
  const action = evaluateSessionWatch({
    now: base + 60 * 60 * 1000, // 1h elapsed
    lastActivityAt: base,
    lastServerTouchAt: base,
    policy: {idleTimeoutSeconds: 7200},
  });
  assert.deepEqual(action, {kind: 'none'});
});

test('silently touches server when user is actively interacting after interval', () => {
  const base = 1_700_000_000_000;
  const action = evaluateSessionWatch({
    now: base + 20 * 60 * 1000,
    lastActivityAt: base + 19 * 60 * 1000,
    lastServerTouchAt: base,
    policy: {idleTimeoutSeconds: 7200},
  });
  assert.deepEqual(action, {kind: 'touch'});
});

test('warns before idle expiry so unsaved edits can be protected', () => {
  const base = 1_700_000_000_000;
  const action = evaluateSessionWatch({
    now: base + 7110 * 1000, // 90s before 7200s expiry
    lastActivityAt: base,
    lastServerTouchAt: base,
    policy: {idleTimeoutSeconds: 7200},
  });
  assert.equal(action.kind, 'warn');
  if (action.kind === 'warn') {
    assert.equal(action.reason, 'idle');
    assert.equal(action.remainingSeconds, 90);
  }
});

test('warns before absolute lifetime expiry even if recently active', () => {
  const base = 1_700_000_000_000;
  const action = evaluateSessionWatch({
    now: base,
    lastActivityAt: base,
    lastServerTouchAt: base,
    policy: {
      idleTimeoutSeconds: 7200,
      absoluteExpiresAt: new Date(base + 120 * 1000).toISOString(),
    },
  });
  assert.equal(action.kind, 'warn');
  if (action.kind === 'warn') {
    assert.equal(action.reason, 'absolute');
    assert.equal(action.remainingSeconds, 120);
  }
});
