import {useEffect} from 'react';
import type {ClientActionItem, OpenCopilotEventDetail, RegisteredPageAiContext} from './types';

export const SP_OPEN_AI_COPILOT_EVENT = 'sp-open-ai-copilot';
export const SP_AI_PAGE_CONTEXT_EVENT = 'sp-ai-page-context-changed';
export const SP_AI_CLIENT_ACTION_EVENT = 'sp-ai-client-action';

declare global {
  interface Window {
    __spAiPageContext?: RegisteredPageAiContext | null;
  }
}

export function getActivePageAiContext(): RegisteredPageAiContext | null {
  if (typeof window === 'undefined') return null;
  return window.__spAiPageContext ?? null;
}

export function setActivePageAiContext(ctx: RegisteredPageAiContext | null) {
  if (typeof window === 'undefined') return;
  window.__spAiPageContext = ctx;
  window.dispatchEvent(new CustomEvent<RegisteredPageAiContext | null>(SP_AI_PAGE_CONTEXT_EVENT, {detail: ctx}));
}

export function subscribePageAiContext(listener: (ctx: RegisteredPageAiContext | null) => void): () => void {
  if (typeof window === 'undefined') return () => {};
  const handler = (event: Event) => {
    listener((event as CustomEvent<RegisteredPageAiContext | null>).detail ?? null);
  };
  window.addEventListener(SP_AI_PAGE_CONTEXT_EVENT, handler);
  return () => window.removeEventListener(SP_AI_PAGE_CONTEXT_EVENT, handler);
}

/** Cross-MFE hook for APP, DNA, and business pages to advertise their live page context to Global Copilot. */
export function useRegisterPageAiContext(ctx: RegisteredPageAiContext | null, active = true) {
  const serialized = ctx && active ? JSON.stringify(ctx) : '';
  useEffect(() => {
    if (!active || !ctx) {
      return;
    }
    setActivePageAiContext(ctx);
    return () => {
      const current = getActivePageAiContext();
      if (current && current.route === ctx.route && current.domain === ctx.domain) {
        setActivePageAiContext(null);
      }
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [active, serialized]);
}

/** Opens the Host Global AI Copilot Drawer from any MFE, Portal widget, or command palette. */
export function openGlobalAiCopilot(detail?: OpenCopilotEventDetail) {
  if (typeof window === 'undefined') return;
  window.dispatchEvent(new CustomEvent<OpenCopilotEventDetail>(SP_OPEN_AI_COPILOT_EVENT, {detail: detail ?? {}}));
}

/** Dispatches a safe client-side action (e.g. fill DNA SQL editor or navigate to an APP form). */
export function dispatchAiClientAction(action: ClientActionItem) {
  if (typeof window === 'undefined') return;
  window.dispatchEvent(new CustomEvent<ClientActionItem>(SP_AI_CLIENT_ACTION_EVENT, {detail: action}));
}

/** Subscribes to client-side actions targeting the active page (such as INSERT_DNA_SQL). */
export function useAiClientActionHandler(
  actionType: string,
  handler: (payload: Record<string, unknown>, action: ClientActionItem) => void,
  active = true,
) {
  useEffect(() => {
    if (!active || typeof window === 'undefined') return;
    const listener = (event: Event) => {
      const detail = (event as CustomEvent<ClientActionItem>).detail;
      if (detail && detail.actionType === actionType) {
        handler(detail.payload ?? {}, detail);
      }
    };
    window.addEventListener(SP_AI_CLIENT_ACTION_EVENT, listener);
    return () => window.removeEventListener(SP_AI_CLIENT_ACTION_EVENT, listener);
  }, [actionType, active, handler]);
}
