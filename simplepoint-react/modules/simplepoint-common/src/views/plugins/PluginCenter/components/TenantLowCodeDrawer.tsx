import PluginExtensionDesigner from '@simplepoint/components/PluginExtensionDesigner/Lazy';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {resolveStudioDrawerWidth} from '../../components/pluginShared';

export interface TenantLowCodeDrawerProps {
  open: boolean;
  busy: boolean;
  onBusyChange: (busy: boolean) => void;
  onClose: () => void;
  onPublished: () => void;
}

export default function TenantLowCodeDrawer({
  open,
  busy,
  onBusyChange,
  onClose,
  onPublished,
}: TenantLowCodeDrawerProps) {
  const {t} = useI18n();

  return (
    <ResourceDrawer
      rootClassName="tenant-lowcode-extension-drawer"
      placement="right"
      defaultWidth={resolveStudioDrawerWidth()}
      bodyPadding={0}
      open={open}
      locked={busy}
      title={t('plugins.center.lowCodeDrawerTitle', '可视化扩展包设计器 (Tier 3)')}
      onClose={() => {
        if (!busy) onClose();
      }}
    >
      {open ? (
        <PluginExtensionDesigner
          scope="tenant"
          onBusyChange={onBusyChange}
          onCancel={onClose}
          onPublished={onPublished}
        />
      ) : null}
    </ResourceDrawer>
  );
}
