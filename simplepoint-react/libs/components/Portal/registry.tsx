import {PLUGINS_CHANGED_EVENT} from '@simplepoint/shared/plugins/dynamicRemoteRuntime';
import {Alert, Card, Spin} from 'antd';
import React, {Component, Suspense, useSyncExternalStore, type ComponentType, type ReactNode} from 'react';
import type {PortalWidgetRendererProps} from './types';

export type PortalWidgetRenderer = ComponentType<PortalWidgetRendererProps>;

const widgetRegistry = new Map<string, PortalWidgetRenderer>();
const remoteComponentCache = new Map<string, React.LazyExoticComponent<PortalWidgetRenderer>>();
const remoteCacheListeners = new Set<() => void>();
let remoteCacheGeneration = 0;
let pluginsChangedSubscribed = false;

function notifyRemoteCacheListeners() {
  remoteCacheListeners.forEach((listener) => listener());
}

/** Clears cached lazy wrappers for remote portal widgets so upgraded/uninstalled plugins take effect immediately. */
export function clearPortalRemoteWidgetCache() {
  remoteComponentCache.clear();
  remoteCacheGeneration += 1;
  notifyRemoteCacheListeners();
}

function ensurePluginsChangedSubscription() {
  if (pluginsChangedSubscribed || typeof window === 'undefined') return;
  pluginsChangedSubscribed = true;
  window.addEventListener(PLUGINS_CHANGED_EVENT, () => {
    clearPortalRemoteWidgetCache();
  });
}

function subscribeRemoteCacheGeneration(listener: () => void) {
  ensurePluginsChangedSubscription();
  remoteCacheListeners.add(listener);
  return () => {
    remoteCacheListeners.delete(listener);
  };
}

function getRemoteCacheGeneration() {
  return remoteCacheGeneration;
}

/** Registers a local built-in or host-provided widget renderer by stable widgetType. */
export function registerPortalWidget(widgetType: string, renderer: PortalWidgetRenderer) {
  widgetRegistry.set(widgetType, renderer);
}

/** Resolves a registered local renderer if present. */
export function getPortalWidgetRenderer(widgetType: string): PortalWidgetRenderer | undefined {
  return widgetRegistry.get(widgetType);
}

/** Lists all registered local widgetType keys. */
export function listRegisteredPortalWidgets(): string[] {
  return Array.from(widgetRegistry.keys());
}

/**
 * Isolated per-widget error boundary guaranteeing one failing plugin/remote widget never breaks
 * the rest of the portal page.
 */
export class PortalWidgetErrorBoundary extends Component<
  {title: string; errorMessage: string; children: ReactNode},
  {hasError: boolean}
> {
  override state = {hasError: false};

  static getDerivedStateFromError() {
    return {hasError: true};
  }

  override componentDidCatch(error: unknown) {
    console.warn('[Portal] Widget render error:', error);
  }

  override render() {
    if (this.state.hasError) {
      return (
        <Card size="small" title={this.props.title} style={{height: '100%'}}>
          <Alert type="warning" showIcon title={this.props.errorMessage} />
        </Card>
      );
    }
    return this.props.children;
  }
}

function getRemoteLazyWidget(
  remoteSpec: string,
  loader: (spec: string) => Promise<{default: PortalWidgetRenderer} | null>,
  fallback?: PortalWidgetRenderer,
): React.LazyExoticComponent<PortalWidgetRenderer> {
  const key = `${remoteSpec}::${fallback ? 'with-fallback' : 'strict'}`;
  const cached = remoteComponentCache.get(key);
  if (cached) return cached;

  const lazyComp = React.lazy(async () => {
    try {
      const loaded = await loader(remoteSpec);
      if (loaded?.default) {
        return {default: loaded.default};
      }
      if (fallback) {
        return {default: fallback};
      }
      throw new Error(`Remote portal widget missing default export: ${remoteSpec}`);
    } catch (error) {
      if (fallback) {
        return {default: fallback};
      }
      console.warn(`[Portal] Falling back from remote widget ${remoteSpec}:`, error);
      const ErrorView: PortalWidgetRenderer = ({instance, context}) => (
        <Card size="small" title={instance.title} style={{height: '100%'}}>
          <Alert
            type="warning"
            showIcon
            title={context.t('portal.widget.remoteLoadError', '扩展组件加载失败，不影响其他区块正常使用')}
          />
        </Card>
      );
      return {default: ErrorView};
    }
  });
  remoteComponentCache.set(key, lazyComp);
  return lazyComp;
}

/**
 * Renders any portal widget by resolving:
 * 1. Host-injected slot renderer (e.g. host notifications/overview/quick-apps)
 * 2. Module Federation remote component via host-provided `loadRemoteWidget`
 *    (with graceful fallback to local built-in renderer when remote is unavailable)
 * 3. Built-in local widget registry
 * Wrapped in a per-widget ErrorBoundary and Suspense boundary.
 */
export function PortalWidgetHost(props: PortalWidgetRendererProps) {
  const cacheGeneration = useSyncExternalStore(subscribeRemoteCacheGeneration, getRemoteCacheGeneration, () => 0);
  const {instance, definition, context} = props;
  const hostSlot = context.hostSlots?.[instance.widgetType];
  const localRenderer = getPortalWidgetRenderer(instance.widgetType);
  const remoteSpec = definition?.remoteComponent?.trim() || undefined;

  let content: ReactNode;
  if (hostSlot) {
    content = hostSlot(props);
  } else if (remoteSpec && context.loadRemoteWidget && !context.designMode) {
    const remoteComp = getRemoteLazyWidget(remoteSpec, context.loadRemoteWidget, localRenderer);
    content = (
      <Suspense
        fallback={
          <Card size="small" title={instance.title} style={{height: '100%'}}>
            <Spin />
          </Card>
        }
      >
        {React.createElement(remoteComp, props)}
      </Suspense>
    );
  } else if (localRenderer) {
    content = React.createElement(localRenderer, props);
  } else if (remoteSpec && context.loadRemoteWidget) {
    const remoteComp = getRemoteLazyWidget(remoteSpec, context.loadRemoteWidget);
    content = (
      <Suspense
        fallback={
          <Card size="small" title={instance.title} style={{height: '100%'}}>
            <Spin />
          </Card>
        }
      >
        {React.createElement(remoteComp, props)}
      </Suspense>
    );
  } else {
    content = (
      <Card size="small" title={instance.title} style={{height: '100%'}}>
        <Alert
          type="info"
          showIcon
          title={context.t('portal.widget.remoteLoadError', '扩展组件未注册或加载失败')}
          description={instance.widgetType}
        />
      </Card>
    );
  }

  return (
    <PortalWidgetErrorBoundary
      key={`${instance.instanceId}::${remoteSpec ?? instance.widgetType}::${cacheGeneration}`}
      title={instance.title}
      errorMessage={context.t('portal.widget.remoteLoadError', '扩展组件加载失败，不影响其他区块正常使用')}
    >
      {content}
    </PortalWidgetErrorBoundary>
  );
}
