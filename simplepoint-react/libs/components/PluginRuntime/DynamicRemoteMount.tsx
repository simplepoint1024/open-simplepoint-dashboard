import {
  PLUGINS_CHANGED_EVENT,
  PluginRemoteError,
  clearPluginRemoteModuleCache,
  getPluginRemoteRuntimeGeneration,
  getRemoteCircuitState,
  loadDynamicPluginRemote,
  normalizeRemoteSpec,
  resetRemoteCircuit,
  type RemoteCircuitState,
} from '@simplepoint/shared/plugins/dynamicRemoteRuntime';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {Alert, Card, Space, Spin, Typography} from 'antd';
import React, {
  Component,
  Suspense,
  useCallback,
  useEffect,
  useMemo,
  useState,
  type ComponentType,
  type ReactNode,
} from 'react';
import StatusTag from '../StatusTag';
import TableActions from '../Table/Actions';

export interface DynamicRemoteMountProps {
  /** Module Federation coordinate (e.g. `acmeCrm/Widget` or `mf://acmeCrm/Widget`). */
  remoteSpec: string;
  /** Optional logical plugin identifier for active-state enforcement. */
  pluginId?: string;
  /** Optional display title used in loading/error chrome. */
  title?: string;
  /** Props forwarded to the loaded remote component. */
  componentProps?: Record<string, unknown>;
  /** Optional read-only fallback snapshot rendered when the plugin is uninstalled or fails to load. */
  fallback?: ReactNode;
  /** Optional load timeout in milliseconds (defaults to 10,000ms). */
  timeoutMs?: number;
}

interface RemoteComponentModule {
  default?: ComponentType<Record<string, unknown>>;
}

const MAX_LAZY_REMOTE_CACHE = 200;
const lazyRemoteCache = new Map<string, React.LazyExoticComponent<ComponentType<Record<string, unknown>>>>();

function clearLazyRemoteCache(remoteName?: string) {
  if (!remoteName) {
    lazyRemoteCache.clear();
    return;
  }
  const prefix = `${remoteName}/`;
  for (const key of lazyRemoteCache.keys()) {
    if (key.startsWith(prefix)) {
      lazyRemoteCache.delete(key);
    }
  }
}

function getLazyRemoteComponent(
  runtimeGeneration: string,
  normalizedSpec: string,
  remoteName: string,
  pluginId: string | undefined,
  timeoutMs: number | undefined,
  attempt: number,
): React.LazyExoticComponent<ComponentType<Record<string, unknown>>> {
  const key = `${runtimeGeneration}::${normalizedSpec}::${pluginId ?? ''}::${timeoutMs ?? ''}::${attempt}`;
  const cached = lazyRemoteCache.get(key);
  if (cached) return cached;

  const lazyComp = React.lazy(async () => {
    const mod = await loadDynamicPluginRemote<RemoteComponentModule>(normalizedSpec, {
      timeoutMs,
      pluginId,
    });
    const Resolved = (mod && typeof mod === 'object' && 'default' in mod ? mod.default : mod) as
      | ComponentType<Record<string, unknown>>
      | undefined;
    if (typeof Resolved !== 'function' && !(Resolved && typeof Resolved === 'object')) {
      throw new PluginRemoteError(
        'EMPTY_MODULE',
        remoteName || 'unknown',
        `Remote component "${normalizedSpec}" does not expose a default React component`,
      );
    }
    return {default: Resolved};
  });

  if (lazyRemoteCache.size >= MAX_LAZY_REMOTE_CACHE) {
    const oldest = lazyRemoteCache.keys().next().value as string | undefined;
    if (oldest) lazyRemoteCache.delete(oldest);
  }
  lazyRemoteCache.set(key, lazyComp);
  return lazyComp;
}

interface BoundaryProps {
  remoteName: string;
  title?: string;
  fallback?: ReactNode;
  onRetry: () => void;
  t: (key: string, fallback?: string, vars?: Record<string, string | number>) => string;
  children: ReactNode;
}

interface BoundaryState {
  error: Error | null;
}

function RemoteDegradedView({
  remoteName,
  title,
  error,
  circuit,
  fallback,
  onRetry,
  t,
}: {
  remoteName: string;
  title?: string;
  error: Error | null;
  circuit: RemoteCircuitState;
  fallback?: ReactNode;
  onRetry: () => void;
  t: (key: string, fallback?: string, vars?: Record<string, string | number>) => string;
}) {
  const [nowMs] = useState(() => Date.now());
  const isCircuitOpen =
    circuit.status === 'OPEN' || (error instanceof PluginRemoteError && error.code === 'CIRCUIT_OPEN');
  const isInactive = error instanceof PluginRemoteError && error.code === 'PLUGIN_INACTIVE';
  const isTimeout = error instanceof PluginRemoteError && error.code === 'TIMEOUT';

  const remainingSeconds =
    isCircuitOpen && circuit.cooldownUntil ? Math.max(1, Math.ceil((circuit.cooldownUntil - nowMs) / 1000)) : null;

  const heading = isCircuitOpen
    ? t('plugin.remote.circuitOpen', '远程插件已触发熔断保护')
    : isInactive
      ? fallback
        ? t('plugin.remote.inactiveSnapshot', '扩展插件已停用或卸载，当前展示只读快照')
        : t('plugin.remote.inactive', '扩展插件未启用或已卸载')
      : isTimeout
        ? t('plugin.remote.timeout', '远程插件组件加载超时')
        : t('plugin.remote.loadFailed', '远程插件组件加载失败');

  const detail = isCircuitOpen
    ? remainingSeconds !== null
      ? t(
          'plugin.remote.circuitOpenDetail',
          '模块「{remote}」连续失败 {count} 次，已熔断暂停加载（约 {seconds} 秒后自动恢复），可点击重试立即恢复探测。',
          {remote: remoteName, count: circuit.consecutiveFailures || 3, seconds: remainingSeconds},
        )
      : t('plugin.remote.circuitOpenGeneric', '模块「{remote}」连续加载失败，已进入熔断保护状态，可点击重试恢复。', {
          remote: remoteName,
        })
    : isInactive
      ? t(
          'plugin.remote.inactiveDetail',
          '远程模块「{remote}」当前不在工作空间激活清单中，不影响平台其他功能正常使用。',
          {remote: remoteName},
        )
      : error?.message || t('plugin.remote.genericDetail', '远程扩展暂时不可用，不影响宿主页面其他功能。');

  const banner = (
    <Alert
      type={isInactive ? 'info' : 'warning'}
      showIcon
      title={
        <Space wrap size={6}>
          <span>{heading}</span>
          {isCircuitOpen && <StatusTag label={t('plugin.remote.circuitStatusOpen', '熔断中 (OPEN)')} tone="warning" />}
        </Space>
      }
      description={
        <Typography.Text type="secondary" style={{fontSize: 12}}>
          {detail}
        </Typography.Text>
      }
      action={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'retryRemote',
              sort: 0,
              size: 'small',
              icon: 'ReloadOutlined',
              text: t('action.retry', '重试'),
              onClick: onRetry,
            },
          ]}
        />
      }
    />
  );

  if (fallback !== undefined && fallback !== null) {
    return (
      <Space orientation="vertical" size={8} style={{width: '100%'}} className="sp-dynamic-remote-degraded">
        {banner}
        <div className="sp-dynamic-remote-fallback">{fallback}</div>
      </Space>
    );
  }

  if (title) {
    return (
      <Card size="small" title={title} style={{height: '100%'}}>
        {banner}
      </Card>
    );
  }

  return banner;
}

class DynamicRemoteErrorBoundary extends Component<BoundaryProps, BoundaryState> {
  override state: BoundaryState = {error: null};

  static getDerivedStateFromError(error: unknown): BoundaryState {
    return {
      error: error instanceof Error ? error : new Error(String(error ?? 'Remote component render error')),
    };
  }

  override componentDidCatch(error: unknown) {
    console.warn(`[DynamicRemoteMount] Error in remote "${this.props.remoteName}":`, error);
  }

  override render() {
    if (this.state.error) {
      const circuit = getRemoteCircuitState(this.props.remoteName);
      return (
        <RemoteDegradedView
          remoteName={this.props.remoteName}
          title={this.props.title}
          error={this.state.error}
          circuit={circuit}
          fallback={this.props.fallback}
          onRetry={this.props.onRetry}
          t={this.props.t}
        />
      );
    }
    return this.props.children;
  }
}

/**
 * Isolated mount boundary for Tier 2 dynamic Module Federation remote components.
 * Enforces active-plugin verification, load timeouts, 3-failure circuit breaking,
 * `sp:plugins-changed` hot re-evaluation, and read-only snapshot fallback rendering.
 */
export function DynamicRemoteMount({
  remoteSpec,
  pluginId,
  title,
  componentProps,
  fallback,
  timeoutMs,
}: DynamicRemoteMountProps) {
  const {t} = useI18n();
  const [attempt, setAttempt] = useState(0);
  const {normalizedSpec, remoteName} = useMemo(() => normalizeRemoteSpec(remoteSpec), [remoteSpec]);

  useEffect(() => {
    if (typeof window === 'undefined') return;
    const onPluginsChanged = () => {
      clearLazyRemoteCache();
      setAttempt((prev) => prev + 1);
    };
    window.addEventListener(PLUGINS_CHANGED_EVENT, onPluginsChanged);
    return () => {
      window.removeEventListener(PLUGINS_CHANGED_EVENT, onPluginsChanged);
    };
  }, []);

  const handleRetry = useCallback(() => {
    if (remoteName) {
      resetRemoteCircuit(remoteName);
      clearPluginRemoteModuleCache(remoteName);
      clearLazyRemoteCache(remoteName);
    }
    setAttempt((prev) => prev + 1);
  }, [remoteName]);

  const circuit = getRemoteCircuitState(remoteName || 'unknown');

  if (circuit.status === 'OPEN') {
    return (
      <RemoteDegradedView
        remoteName={remoteName || normalizedSpec}
        title={title}
        error={
          new PluginRemoteError(
            'CIRCUIT_OPEN',
            remoteName || 'unknown',
            circuit.lastError || `Remote "${remoteName}" circuit is OPEN`,
          )
        }
        circuit={circuit}
        fallback={fallback}
        onRetry={handleRetry}
        t={t}
      />
    );
  }

  const runtimeGeneration = getPluginRemoteRuntimeGeneration();
  const remoteComp = getLazyRemoteComponent(
    runtimeGeneration,
    normalizedSpec,
    remoteName || 'unknown',
    pluginId,
    timeoutMs,
    attempt,
  );

  const loadingNode = title ? (
    <Card size="small" title={title} style={{height: '100%'}}>
      <div style={{display: 'flex', alignItems: 'center', justifyContent: 'center', minHeight: 72}}>
        <Spin />
      </div>
    </Card>
  ) : (
    <div style={{display: 'flex', alignItems: 'center', justifyContent: 'center', minHeight: 48}}>
      <Spin size="small" />
    </div>
  );

  return (
    <DynamicRemoteErrorBoundary
      key={`${runtimeGeneration}::${normalizedSpec}::${pluginId ?? ''}::${attempt}`}
      remoteName={remoteName || normalizedSpec}
      title={title}
      fallback={fallback}
      onRetry={handleRetry}
      t={t}
    >
      <Suspense fallback={loadingNode}>{React.createElement(remoteComp, componentProps ?? {})}</Suspense>
    </DynamicRemoteErrorBoundary>
  );
}

export default DynamicRemoteMount;
