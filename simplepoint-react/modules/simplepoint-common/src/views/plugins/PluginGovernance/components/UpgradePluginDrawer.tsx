import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import TableActions from '@simplepoint/components/Table/Actions';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useMemo, useRef} from 'react';
import {resolvePluginText, type PluginCatalogView} from '@/api/plugins';
import {UPGRADE_UI_SCHEMA, buildUpgradeSchema, validateUpgradeForm, type UpgradeFormValues} from './schemas';

export interface UpgradePluginDrawerProps {
  target: PluginCatalogView | null;
  saving: boolean;
  formData: UpgradeFormValues;
  onFormDataChange: (next: UpgradeFormValues) => void;
  onClose: () => void;
  onSubmit: (values: UpgradeFormValues) => void;
}

export default function UpgradePluginDrawer({
  target,
  saving,
  formData,
  onFormDataChange,
  onClose,
  onSubmit,
}: UpgradePluginDrawerProps) {
  const {t, locale} = useI18n();
  const formRef = useRef<SFormHandle>(null);
  const schema = useMemo(() => buildUpgradeSchema(target), [target]);

  return (
    <ResourceDrawer
      rootClassName="plugin-upgrade-drawer"
      placement="right"
      defaultWidth={560}
      open={Boolean(target)}
      locked={saving}
      title={
        target
          ? `${t('plugins.governance.upgradeDrawerTitle', '升级插件版本')} · ${resolvePluginText(target.nameLocalization, target.name, locale)}`
          : t('plugins.governance.upgradeDrawerTitle', '升级插件版本')
      }
      onClose={onClose}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'cancelUpgrade',
              sort: 1,
              text: t('cancel', '取消'),
              disabled: saving,
              onClick: onClose,
            },
            {
              key: 'confirmUpgrade',
              sort: 2,
              type: 'primary',
              icon: 'RocketOutlined',
              text: t('plugins.governance.action.confirmUpgrade', '确认升级'),
              loading: saving,
              onClick: () => {
                formRef.current?.submit();
              },
            },
          ]}
        />
      }
    >
      {target ? (
        <SForm
          key={`upgrade-${target.pluginId}-${target.currentVersion}`}
          ref={formRef}
          hideSubmit
          i18nNamespaces={['plugins', 'common']}
          schema={schema}
          uiSchema={UPGRADE_UI_SCHEMA}
          formData={formData}
          disabled={saving}
          onChange={(event) => {
            onFormDataChange((event.formData ?? {version: ''}) as UpgradeFormValues);
          }}
          customValidate={validateUpgradeForm}
          onSubmit={(event) => {
            onSubmit(event.formData as UpgradeFormValues);
          }}
        />
      ) : null}
    </ResourceDrawer>
  );
}
