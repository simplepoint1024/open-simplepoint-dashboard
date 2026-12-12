import {useCallback, useEffect, useRef, useState} from 'react';
import {useQueryClient} from '@tanstack/react-query';
import {fetchUserInfo, type UserInfo} from '@/fetches/user';
import {isSessionExiting} from '@simplepoint/shared/api/sessionLifecycle';
import {evaluateSessionWatch, type SessionTimingPolicy} from './sessionKeepAliveModel';

export type SessionExpiryWarning = {
  reason: 'idle' | 'absolute';
  remainingSeconds: number;
};

const ACTIVITY_EVENTS = ['pointerdown', 'keydown', 'touchstart', 'hashchange'] as const;
const ACTIVITY_THROTTLE_MS = 5_000;
const WATCH_TICK_MS = 30_000;

function extractPolicy(userInfo: UserInfo | undefined): SessionTimingPolicy {
  if (!userInfo || typeof userInfo !== 'object') return {};
  return {
    idleTimeoutSeconds: typeof userInfo.sessionIdleTimeoutSeconds === 'number'
      ? userInfo.sessionIdleTimeoutSeconds : undefined,
    absoluteExpiresAt: typeof userInfo.sessionAbsoluteExpiresAt === 'string'
      ? userInfo.sessionAbsoluteExpiresAt : undefined,
    persistent: userInfo.sessionPersistent === true,
  };
}

/**
 * Slides the server session forward only when the user is actively interacting, and surfaces a
 * gentle pre-expiry warning so unsaved work is protected before logout/re-login.
 */
export function useSessionKeepAlive(enabled: boolean, userInfo: UserInfo | undefined) {
  const queryClient = useQueryClient();
  const [warning, setWarning] = useState<SessionExpiryWarning | null>(null);
  const [extending, setExtending] = useState(false);
  const lastActivityRef = useRef(Date.now());
  const lastTouchRef = useRef(Date.now());
  const inFlightRef = useRef(false);
  const policyRef = useRef<SessionTimingPolicy>({});
  policyRef.current = extractPolicy(userInfo);

  useEffect(() => {
    if (userInfo) {
      lastTouchRef.current = Date.now();
    }
  }, [userInfo]);

  const touchSession = useCallback(async () => {
    if (inFlightRef.current || isSessionExiting()) return false;
    inFlightRef.current = true;
    try {
      const fresh = await fetchUserInfo();
      const now = Date.now();
      lastTouchRef.current = now;
      lastActivityRef.current = now;
      queryClient.setQueryData(['userinfo'], fresh);
      setWarning(null);
      return true;
    } catch {
      return false;
    } finally {
      inFlightRef.current = false;
    }
  }, [queryClient]);

  const extendNow = useCallback(async () => {
    setExtending(true);
    try {
      await touchSession();
    } finally {
      setExtending(false);
    }
  }, [touchSession]);

  const dismissWarning = useCallback(() => {
    setWarning(null);
  }, []);

  useEffect(() => {
    if (!enabled) {
      setWarning(null);
      return;
    }
    const now = Date.now();
    lastActivityRef.current = now;
    lastTouchRef.current = now;

    const recordActivity = () => {
      const ts = Date.now();
      if (ts - lastActivityRef.current >= ACTIVITY_THROTTLE_MS) {
        lastActivityRef.current = ts;
      }
    };

    const tick = () => {
      if (isSessionExiting()) return;
      const decision = evaluateSessionWatch({
        now: Date.now(),
        lastActivityAt: lastActivityRef.current,
        lastServerTouchAt: lastTouchRef.current,
        policy: policyRef.current,
      });
      if (decision.kind === 'touch') {
        void touchSession();
      } else if (decision.kind === 'warn') {
        setWarning({reason: decision.reason, remainingSeconds: decision.remainingSeconds});
      } else {
        setWarning(prev => (prev ? null : prev));
      }
    };

    const onVisibilityChange = () => {
      if (document.visibilityState === 'visible') {
        recordActivity();
        tick();
      }
    };

    for (const event of ACTIVITY_EVENTS) {
      window.addEventListener(event, recordActivity, {passive: true});
    }
    document.addEventListener('visibilitychange', onVisibilityChange);
    const timer = window.setInterval(tick, WATCH_TICK_MS);

    return () => {
      for (const event of ACTIVITY_EVENTS) {
        window.removeEventListener(event, recordActivity);
      }
      document.removeEventListener('visibilitychange', onVisibilityChange);
      window.clearInterval(timer);
    };
  }, [enabled, touchSession]);

  return {warning, extending, extendNow, dismissWarning};
}
