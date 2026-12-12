import {
  bundleExportUrl,
  bundleFileName,
  type ApplicationBundle,
  type BundleExportSource,
} from './bundle';
import type {ApplicationSummary} from './model';
import SForm from '@simplepoint/components/SForm/Lazy';
import type {SFormHandle} from '@simplepoint/components/SForm';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {get} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import type {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {resolveLocalizedText} from '@simplepoint/shared/i18n/localizedText';
import {Alert, App, Modal, Space} from 'antd';
import {useEffect, useMemo, useRef, useState} from 'react';

type OperationScope = ReturnType<typeof useOperationScope>;
type ExportFormValues = {source: BundleExportSource};

function triggerJsonDownload(filename: string, payload: ApplicationBundle) {
  const blob = new Blob([JSON.stringify(payload, null, 2)], {type: 'application/json;charset=utf-8'});
  const href = URL.createObjectURL(blob);
  const anchor = document.createElement('a');
  anchor.href = href;
  anchor.download = filename;
  anchor.style.display = 'none';
  document.body.appendChild(anchor);
  anchor.click();
  anchor.remove();
  setTimeout(() => URL.revokeObjectURL(href), 1000);
}

type ExportModalProps = {
  application?: ApplicationSummary;
  visible: boolean;
  operation: OperationScope;
  onClose: () => void;
};

export function ExportApplicationModal({application, visible, operation, onClose}: ExportModalProps) {
  const {t, locale} = useI18n();
  const {message} = App.useApp();
  const formRef = useRef<SFormHandle>(null);
  const [values, setValues] = useState<ExportFormValues>({source: 'DRAFT'});
  const [exporting, setExporting] = useState(false);
  const [error, setError] = useState('');
  const exportingRef = useRef(false);

  useEffect(() => {
    if (application) {
      setValues({source: application.status === 'PUBLISHED' ? 'PUBLISHED' : 'DRAFT'});
      setError('');
    }
  }, [application]);

  const canExportPublished = !!application && application.status !== 'DRAFT';
  const displayName = application
    ? resolveLocalizedText(application.nameLocalization, locale, undefined, 'TENANT', application.name).text
    : '';

  const schema = useMemo(() => ({
    type: 'object' as const,
    required: ['source'],
    properties: {
      source: {
        type: 'string' as const,
        title: t('app.bundle.exportSource', '导出内容来源'),
        oneOf: [
          {const: 'DRAFT', title: t('app.bundle.sourceDraft', '当前草稿定义（含全部未发布页面与表单）')},
          ...(canExportPublished
            ? [{const: 'PUBLISHED', title: t('app.bundle.sourcePublished', '已发布版本快照（仅含当前生效的发布版本）')}]
            : []),
        ],
      },
    },
  }), [canExportPublished, t]);

  const handleClose = () => {
    if (exportingRef.current || !operation.isSelected()) return;
    setError('');
    onClose();
  };

  const handleExport = async (submitted: ExportFormValues) => {
    if (!application || exportingRef.current) return;
    const controller = operation.begin();
    if (!controller) return;
    setError('');
    exportingRef.current = true;
    setExporting(true);
    try {
      const source: BundleExportSource = canExportPublished ? submitted.source : 'DRAFT';
      const bundle = await get<ApplicationBundle>(
        bundleExportUrl(application.id, source),
        undefined,
        {signal: controller.signal, notifyOnError: false},
      );
      if (!operation.current(controller.signal)) return;
      triggerJsonDownload(bundleFileName(displayName || application.name, source), bundle);
      const rebindCount = Array.isArray(bundle.rebindItems) ? bundle.rebindItems.length : 0;
      if (rebindCount > 0) {
        message.success(
          t('app.bundle.exportedWithRebinds', '已导出应用定义包，包含 {count} 项导入后需重新绑定的配置', {
            count: rebindCount,
          }),
        );
      } else {
        message.success(t('app.bundle.exported', '已导出应用定义包'));
      }
      onClose();
    } catch (cause) {
      if (operation.current(controller.signal)) {
        setError(resolveApiErrorMessage(cause, t('app.bundle.exportFailed', '导出应用定义包失败')));
      }
    } finally {
      exportingRef.current = false;
      operation.finish(controller);
      if (operation.current()) setExporting(false);
    }
  };

  return (
    <Modal
      wrapClassName="app-bundle-export"
      title={t('app.bundle.exportTitle', '导出应用定义包')}
      open={!!application && visible}
      confirmLoading={exporting}
      destroyOnHidden={!application}
      closable={!exporting}
      maskClosable={!exporting}
      keyboard={!exporting}
      onOk={() => formRef.current?.submit()}
      onCancel={handleClose}
      cancelButtonProps={{disabled: exporting}}
      okText={t('app.bundle.exportConfirm', '下载定义包')}
    >
      <Space orientation="vertical" size="middle" style={{width: '100%'}}>
        {application && (
          <Alert
            showIcon
            type="info"
            title={t('app.bundle.exportHint', '仅导出应用、页面、菜单与表单定义，不包含业务数据、租户标识、审批实例和外部服务授权。')}
            description={!canExportPublished
              ? t('app.bundle.draftOnlyHint', '当前应用尚未发布，仅可导出草稿定义。')
              : undefined}
          />
        )}
        {error && <Alert showIcon type="error" title={error}/>}
        <SForm
          ref={formRef}
          hideSubmit
          disabled={exporting}
          schema={schema}
          formData={values}
          onChange={({formData}) => {
            if (!exportingRef.current && formData) setValues(formData as ExportFormValues);
          }}
          onSubmit={({formData}) => void handleExport(formData as ExportFormValues)}
        />
      </Space>
    </Modal>
  );
}
