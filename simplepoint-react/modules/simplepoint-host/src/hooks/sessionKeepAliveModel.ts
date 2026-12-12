export type SessionTimingPolicy = {
  idleTimeoutSeconds?: number;
  absoluteExpiresAt?: string;
  persistent?: boolean;
};

export type SessionWatchState = {
  now: number;
  lastActivityAt: number;
  lastServerTouchAt: number;
  policy: SessionTimingPolicy;
};

export type SessionWatchAction =
  | {kind: 'none'}
  | {kind: 'touch'}
  | {kind: 'warn'; reason: 'idle' | 'absolute'; remainingSeconds: number};

const MIN_IDLE_SECONDS = 300;
const IDLE_WARN_WINDOW_MS = 2 * 60 * 1000;
const ABSOLUTE_WARN_WINDOW_MS = 3 * 60 * 1000;
const MAX_ACTIVE_TOUCH_INTERVAL_MS = 15 * 60 * 1000;
const MIN_ACTIVE_TOUCH_INTERVAL_MS = 2 * 60 * 1000;

/**
 * Pure decision function for activity-driven session renewal and pre-expiry warning.
 * Never extends a genuinely idle session without real user interaction.
 */
export function evaluateSessionWatch(state: SessionWatchState): SessionWatchAction {
  const {now, lastActivityAt, lastServerTouchAt, policy} = state;
  const idleSeconds = typeof policy.idleTimeoutSeconds === 'number' && Number.isFinite(policy.idleTimeoutSeconds)
    ? Math.max(MIN_IDLE_SECONDS, policy.idleTimeoutSeconds)
    : undefined;
  const idleMs = idleSeconds !== undefined ? idleSeconds * 1000 : undefined;
  const absMs = policy.absoluteExpiresAt ? Date.parse(policy.absoluteExpiresAt) : Number.NaN;
  const absRemainingMs = Number.isFinite(absMs) ? absMs - now : undefined;

  if (absRemainingMs !== undefined && absRemainingMs > 0 && absRemainingMs <= ABSOLUTE_WARN_WINDOW_MS) {
    return {kind: 'warn', reason: 'absolute', remainingSeconds: Math.max(1, Math.ceil(absRemainingMs / 1000))};
  }

  if (idleMs !== undefined) {
    const elapsedSinceTouch = Math.max(0, now - lastServerTouchAt);
    const activeSinceTouch = lastActivityAt > lastServerTouchAt;
    const touchIntervalMs = Math.min(
      MAX_ACTIVE_TOUCH_INTERVAL_MS,
      Math.max(MIN_ACTIVE_TOUCH_INTERVAL_MS, Math.floor(idleMs / 3)),
    );
    if (activeSinceTouch && elapsedSinceTouch >= touchIntervalMs) {
      return {kind: 'touch'};
    }
    const idleRemainingMs = idleMs - elapsedSinceTouch;
    if (idleRemainingMs > 0 && idleRemainingMs <= IDLE_WARN_WINDOW_MS) {
      return {kind: 'warn', reason: 'idle', remainingSeconds: Math.max(1, Math.ceil(idleRemainingMs / 1000))};
    }
  }

  return {kind: 'none'};
}
