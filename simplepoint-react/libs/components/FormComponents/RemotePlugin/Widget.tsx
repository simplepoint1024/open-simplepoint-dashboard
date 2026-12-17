import type {WidgetProps} from '@rjsf/utils';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {Space, Tag, Typography, theme} from 'antd';
import {useMemo} from 'react';
import DynamicRemoteMount from '../../PluginRuntime/DynamicRemoteMount';
import {
  formatRemotePluginFallbackValue,
  readRemotePluginComponentOptions,
  type RemotePluginFallbackDisplaySpec,
} from './model';

export interface RemotePluginFallbackSnapshotProps {
  value?: unknown;
  spec?: RemotePluginFallbackDisplaySpec | null;
  title?: string;
}

/** Read-only degraded snapshot renderer for Tier 2 remote form components. */
export function RemotePluginFallbackSnapshot({value, spec, title}: RemotePluginFallbackSnapshotProps) {
  const {t} = useI18n();
  const {token} = theme.useToken();
  const snapshot = useMemo(() => formatRemotePluginFallbackValue(value, spec), [value, spec]);

  return (
    <div
      className="sp-remote-plugin-fallback-snapshot"
      style={{
        padding: '8px 12px',
        borderRadius: token.borderRadius,
        border: `1px solid ${token.colorBorderSecondary}`,
        background: token.colorFillAlter,
      }}
    >
      <Space orientation="vertical" size={6} style={{width: '100%'}}>
        <Space wrap size={6}>
          {title && <Typography.Text strong>{title}</Typography.Text>}
          <Tag>{t('plugin.form.readonlySnapshot', '只读快照')}</Tag>
          <Typography.Text>{snapshot.summary}</Typography.Text>
        </Space>
        {snapshot.entries.length > 0 && (
          <Space wrap size={[12, 4]}>
            {snapshot.entries.map((entry) => (
              <Typography.Text key={entry.label} type="secondary" style={{fontSize: 12}}>
                {entry.label}：{entry.value}
              </Typography.Text>
            ))}
          </Space>
        )}
      </Space>
    </div>
  );
}

export type RemotePluginFieldWidgetProps = WidgetProps & {
  /** Optional explicit Module Federation remote coordinate overriding componentProperties. */
  remoteSpec?: string;
  /** Optional explicit plugin identifier overriding componentProperties. */
  pluginId?: string;
  /** Optional display title for loading/fallback chrome. */
  title?: string;
  /** Optional fallback display specification overriding componentProperties. */
  fallbackDisplaySpec?: RemotePluginFallbackDisplaySpec | null;
};

/**
 * Runtime RJSF widget for Tier 2 Module Federation `FORM_COMPONENT` extensions.
 * Mounts the remote field component through `<DynamicRemoteMount>` with automatic read-only
 * `fallbackDisplaySpec` snapshot rendering whenever the remote is unavailable or uninstalled.
 */
export function RemotePluginFieldWidget(props: RemotePluginFieldWidgetProps) {
  const {
    id,
    value,
    disabled,
    readonly,
    required,
    placeholder,
    schema,
    options,
    onChange,
    onBlur,
    onFocus,
    remoteSpec: explicitRemoteSpec,
    pluginId: explicitPluginId,
    title: explicitTitle,
    fallbackDisplaySpec: explicitFallbackSpec,
  } = props;

  const compProps = (options?.componentProperties ?? undefined) as
    | Record<string, {kind?: string; value?: string | null} | undefined>
    | undefined;
  const resolved = useMemo(
    () => readRemotePluginComponentOptions(compProps, options as Record<string, unknown> | undefined),
    [compProps, options],
  );

  const remoteSpec = explicitRemoteSpec?.trim() || resolved.remoteComponent;
  const pluginId = explicitPluginId?.trim() || resolved.pluginId;
  const fallbackSpec = explicitFallbackSpec ?? resolved.fallbackDisplaySpec;
  const title = explicitTitle || (typeof schema?.title === 'string' ? schema.title : undefined);

  const fallbackNode = <RemotePluginFallbackSnapshot value={value} spec={fallbackSpec} title={title} />;

  if (!remoteSpec) {
    return fallbackNode;
  }

  return (
    <DynamicRemoteMount
      remoteSpec={remoteSpec}
      pluginId={pluginId}
      title={title}
      componentProps={{
        id,
        value,
        disabled: Boolean(disabled),
        readonly: Boolean(readonly),
        required: Boolean(required),
        placeholder,
        schema,
        options,
        onChange,
        onBlur,
        onFocus,
        extensionKey: resolved.extensionKey,
        config: resolved.config,
      }}
      fallback={fallbackNode}
    />
  );
}

export default RemotePluginFieldWidget;
