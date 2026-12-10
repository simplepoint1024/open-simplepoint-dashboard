import {
  buildImportCommand,
  bundleExportUrl,
  bundleFileName,
  bundleImportUrl,
  bundlePreviewUrl,
  bundleRebindPreviewUrl,
  bundleRebindUrl,
  parseBundleText,
  type ApplicationBundle,
  type BundleExportSource,
  type BundleImportOverrides,
  type BundleImportPreview,
  type BundleImportResult,
  type BundleParseError,
  type BundleRebindEntry,
  type BundleRebindItem,
  type BundleRebindKind,
  type BundleRebindPreview,
  type BundleRebindResult,
  type BundleRebindStatus,
  type BundleTargetScope,
} from './bundle';
import type {ApplicationSummary} from './model';
import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import SForm from '@simplepoint/components/SForm/Lazy';
import type {SFormHandle} from '@simplepoint/components/SForm';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {get, post} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import type {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {localizedDraft, localizedTextSchema} from '@simplepoint/shared/i18n/localizedSchema';
import {resolveLocalizedText, type LocalizedText} from '@simplepoint/shared/i18n/localizedText';
import {Alert, App, Descriptions, Modal, Space, Tag, Typography} from 'antd';
import {type ChangeEvent, useCallback, useEffect, useMemo, useRef, useState} from 'react';

type OperationScope = ReturnType<typeof useOperationScope>;
type ExportFormValues = {source: BundleExportSource};
type OverrideFormValues = {
  nameLocalization?: LocalizedText;
  description?: string;
  navigationGroup?: boolean;
};
type RebindRow = BundleRebindItem & {rowKey: string};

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

type ImportModalProps = {
  open: boolean;
  visible: boolean;
  canImport: boolean;
  operation: OperationScope;
  onClose: () => void;
  onImported: (result: BundleImportResult) => Promise<void> | void;
};

export function ImportApplicationModal({
  open,
  visible,
  canImport,
  operation,
  onClose,
  onImported,
}: ImportModalProps) {
  const {t, locale} = useI18n();
  const {message} = App.useApp();
  const fileInputRef = useRef<HTMLInputElement>(null);
  const overrideFormRef = useRef<SFormHandle>(null);
  const previewAbortRef = useRef<AbortController | null>(null);
  const importingRef = useRef(false);

  const [fileName, setFileName] = useState('');
  const [bundle, setBundle] = useState<ApplicationBundle>();
  const [overrides, setOverrides] = useState<OverrideFormValues>({});
  const [preview, setPreview] = useState<BundleImportPreview>();
  const [previewing, setPreviewing] = useState(false);
  const [previewStale, setPreviewStale] = useState(false);
  const [importing, setImporting] = useState(false);
  const [error, setError] = useState('');

  const abortPreview = useCallback(() => {
    previewAbortRef.current?.abort();
    previewAbortRef.current = null;
  }, []);

  const resetState = useCallback(() => {
    abortPreview();
    setFileName('');
    setBundle(undefined);
    setOverrides({});
    setPreview(undefined);
    setPreviewing(false);
    setPreviewStale(false);
    setError('');
    if (fileInputRef.current) fileInputRef.current.value = '';
  }, [abortPreview]);

  useEffect(() => {
    if (!open) resetState();
  }, [open, resetState]);

  useEffect(() => () => abortPreview(), [abortPreview]);

  const parseErrorMessage = useCallback((reason: BundleParseError) => {
    switch (reason) {
      case 'empty':
        return t('app.bundle.errorEmpty', '所选文件为空，请选择有效的应用定义包。');
      case 'tooLarge':
        return t('app.bundle.errorTooLarge', '定义包大小超出 16 MiB 上限。');
      case 'invalidJson':
        return t('app.bundle.errorInvalidJson', '文件不是有效的 JSON 格式。');
      case 'unsupportedVersion':
        return t('app.bundle.errorUnsupportedVersion', '不支持的应用定义包格式版本。');
      default:
        return t('app.bundle.errorInvalidFormat', '文件内容不符合应用定义包结构规范。');
    }
  }, [t]);

  const runPreview = useCallback(async (targetBundle: ApplicationBundle, currentOverrides: OverrideFormValues) => {
    abortPreview();
    const controller = new AbortController();
    previewAbortRef.current = controller;
    setPreviewing(true);
    setError('');
    try {
      const command = buildImportCommand(targetBundle, toBundleOverrides(currentOverrides));
      const result = await post<BundleImportPreview>(
        bundlePreviewUrl(),
        command,
        {signal: controller.signal, notifyOnError: false},
      );
      if (previewAbortRef.current !== controller || !operation.current(controller.signal)) return;
      setPreview(result);
      setPreviewStale(false);
    } catch (cause) {
      if (previewAbortRef.current !== controller || !operation.current(controller.signal)) return;
      setPreview(undefined);
      setError(resolveApiErrorMessage(cause, t('app.bundle.previewFailed', '定义包预检失败')));
    } finally {
      if (previewAbortRef.current === controller) {
        previewAbortRef.current = null;
        if (operation.current()) setPreviewing(false);
      }
    }
  }, [abortPreview, operation, t]);

  const handleFileChange = async (event: ChangeEvent<HTMLInputElement>) => {
    const file = event.target.files?.[0];
    if (!file) return;
    abortPreview();
    setFileName(file.name);
    setError('');
    setPreview(undefined);
    setBundle(undefined);
    try {
      const raw = await file.text();
      const parsed = parseBundleText(raw);
      if (!parsed.ok) {
        setError(parseErrorMessage(parsed.reason));
        return;
      }
      const initialOverrides: OverrideFormValues = {
        nameLocalization: localizedDraft(
          parsed.bundle.application.name,
          parsed.bundle.application.nameLocalization as LocalizedText | undefined,
          locale,
        ),
        description: parsed.bundle.application.description ?? '',
        navigationGroup: parsed.bundle.application.navigationGroup,
      };
      setBundle(parsed.bundle);
      setOverrides(initialOverrides);
      void runPreview(parsed.bundle, initialOverrides);
    } catch {
      setError(t('app.bundle.readFailed', '读取所选文件失败'));
    }
  };

  const handleClose = () => {
    if (importingRef.current || !operation.isSelected()) return;
    resetState();
    onClose();
  };

  const handleImport = async (submitted: OverrideFormValues) => {
    if (!bundle || !preview || !preview.checksumValid || !canImport || importingRef.current) return;
    abortPreview();
    const controller = operation.begin();
    if (!controller) return;
    setError('');
    importingRef.current = true;
    setImporting(true);
    try {
      const command = buildImportCommand(bundle, toBundleOverrides(submitted));
      const created = await post<BundleImportResult>(
        bundleImportUrl(),
        command,
        {signal: controller.signal, notifyOnError: false},
      );
      if (!operation.current(controller.signal)) return;
      message.success(
        t('app.bundle.imported', '已导入应用「{name}」（草稿，{pages} 个页面、{forms} 个表单）', {
          name: created.name,
          pages: created.pageCount,
          forms: created.formCount,
        }),
      );
      resetState();
      await onImported(created);
    } catch (cause) {
      if (operation.current(controller.signal)) {
        setError(resolveApiErrorMessage(cause, t('app.bundle.importFailed', '导入应用定义包失败')));
      }
    } finally {
      importingRef.current = false;
      operation.finish(controller);
      if (operation.current()) setImporting(false);
    }
  };

  const rebindKindLabel = useCallback((kind: BundleRebindKind) => {
    switch (kind) {
      case 'FORM_RELATION':
        return t('app.bundle.rebind.formRelation', '表单关联');
      case 'INVERSE_VIEW':
        return t('app.bundle.rebind.inverseView', '反向关联视图');
      case 'RELATED_CALCULATION':
        return t('app.bundle.rebind.relatedCalculation', '关联计算');
      case 'EXECUTION_RULE':
        return t('app.bundle.rebind.executionRule', '审批执行规则');
      case 'NAVIGATION_DIRECTORY':
        return t('app.bundle.rebind.navigationDirectory', '自定义菜单目录');
    }
  }, [t]);

  const scopeLabel = useCallback((scope: BundleTargetScope) => {
    switch (scope) {
      case 'SAME_APPLICATION':
        return t('app.bundle.scope.sameApp', '同应用内');
      case 'EXTERNAL_APPLICATION':
        return t('app.bundle.scope.externalApp', '跨应用');
      case 'WORKFLOW_OR_EXTERNAL':
        return t('app.bundle.scope.externalService', '外部服务');
    }
  }, [t]);

  const rebindColumns: ColumnsType<RebindRow> = useMemo(() => [
    {
      title: t('app.bundle.rebindKind', '类型'),
      dataIndex: 'kind',
      key: 'kind',
      width: 130,
      render: (kind: BundleRebindKind) => <Tag color="orange">{rebindKindLabel(kind)}</Tag>,
    },
    {
      title: t('app.bundle.rebindScope', '范围'),
      dataIndex: 'scope',
      key: 'scope',
      width: 100,
      render: (scope: BundleTargetScope) => (
        <Tag color={scope === 'SAME_APPLICATION' ? 'blue' : 'default'}>{scopeLabel(scope)}</Tag>
      ),
    },
    {
      title: t('app.bundle.rebindSource', '所属表单/页面'),
      key: 'source',
      width: 150,
      ellipsis: true,
      render: (_, item) => item.formCode || item.pageKey || '—',
    },
    {
      title: t('app.bundle.rebindTarget', '字段/标识'),
      key: 'target',
      width: 160,
      ellipsis: true,
      render: (_, item) => [item.detailId, item.fieldId || item.itemId].filter(Boolean).join('.') || '—',
    },
    {
      title: t('app.bundle.rebindDetail', '说明'),
      key: 'detail',
      ellipsis: true,
      render: (_, item) => [item.targetFormCode ? `→ ${item.targetFormCode}` : '', item.summary ?? '']
        .filter(Boolean).join(' · ') || '—',
    },
  ], [rebindKindLabel, scopeLabel, t]);

  const rebindRows: RebindRow[] = useMemo(() => (preview?.rebindItems ?? []).map((item, index) => ({
    ...item,
    rowKey: `${item.kind}:${item.formCode ?? ''}:${item.pageKey ?? ''}:${item.itemId ?? index}:${index}`,
  })), [preview?.rebindItems]);

  const overrideSchema = useMemo(() => ({
    type: 'object' as const,
    required: ['nameLocalization'],
    properties: {
      nameLocalization: localizedTextSchema(t('app.application.name', '应用名称'), 100),
      description: {type: 'string' as const, maxLength: 500, title: t('app.application.description', '说明')},
      navigationGroup: {type: 'boolean' as const, default: false, title: t('app.application.navigationGroup', '作为菜单目录')},
    },
  }), [t]);

  const busy = previewing || importing;

  return (
    <Modal
      wrapClassName="app-bundle-import"
      title={t('app.bundle.importTitle', '导入应用定义包')}
      width={760}
      open={open && visible}
      confirmLoading={importing}
      destroyOnHidden={!open}
      closable={!importing}
      maskClosable={!importing}
      keyboard={!importing}
      onOk={() => overrideFormRef.current?.submit()}
      onCancel={handleClose}
      cancelButtonProps={{disabled: importing}}
      okButtonProps={{
        disabled: !canImport || !bundle || !preview || !preview.checksumValid || busy,
      }}
      okText={t('app.bundle.importConfirm', '确认导入为草稿')}
    >
      <Space orientation="vertical" size="middle" style={{width: '100%'}}>
        <Alert
          showIcon
          type="info"
          title={t('app.bundle.importHint', '导入将在当前租户创建全新草稿应用及表单定义，不自动发布、不创建物理数据表、不写入权限资源或外部服务订阅。')}
        />

        <input
          ref={fileInputRef}
          className="app-bundle-file-input"
          type="file"
          accept=".json,application/json"
          style={{display: 'none'}}
          onChange={event => void handleFileChange(event)}
        />

        <Space wrap align="center">
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'chooseBundleFile',
                sort: 0,
                icon: 'UploadOutlined',
                text: fileName
                  ? t('app.bundle.replaceFile', '重新选择文件')
                  : t('app.bundle.chooseFile', '选择应用定义包 (.json)'),
                disabled: busy,
              },
              ...(bundle ? [{
                key: 'repreviewBundle',
                sort: 1,
                icon: 'ReloadOutlined',
                text: t('app.bundle.repreview', '重新预检'),
                disabled: busy,
              }, {
                key: 'clearBundleFile',
                sort: 2,
                text: t('app.bundle.clearFile', '清除'),
                disabled: busy,
              }] : []),
            ]}
            onButtonEvents={{
              chooseBundleFile: () => fileInputRef.current?.click(),
              repreviewBundle: () => {
                if (bundle) void runPreview(bundle, overrides);
              },
              clearBundleFile: () => resetState(),
            }}
          />
          {fileName && <Typography.Text type="secondary">{fileName}</Typography.Text>}
        </Space>

        {error && <Alert showIcon type="error" title={error}/>}

        {previewing && (
          <Alert showIcon type="info" title={t('app.bundle.previewLoading', '正在服务端校验定义包与结构完整性…')}/>
        )}

        {bundle && (
          <SForm
            ref={overrideFormRef}
            hideSubmit
            disabled={busy}
            schema={overrideSchema}
            uiSchema={{description: {'ui:widget': 'textarea'}}}
            formData={overrides}
            onChange={({formData}) => {
              if (!importingRef.current && formData) {
                setOverrides(formData as OverrideFormValues);
                setPreviewStale(true);
              }
            }}
            onSubmit={({formData}) => void handleImport(formData as OverrideFormValues)}
          />
        )}

        {preview && (
          <Space orientation="vertical" size="small" style={{width: '100%'}}>
            <Descriptions size="small" bordered column={2}>
              <Descriptions.Item label={t('app.bundle.formatVersion', '协议版本')}>
                {preview.formatVersion}
              </Descriptions.Item>
              <Descriptions.Item label={t('app.bundle.checksumStatus', '完整性校验')}>
                <Tag color={preview.checksumValid ? 'green' : 'red'}>
                  {preview.checksumValid
                    ? t('app.bundle.checksumValid', 'SHA-256 校验通过')
                    : t('app.bundle.checksumInvalid', '校验失败')}
                </Tag>
              </Descriptions.Item>
              <Descriptions.Item label={t('app.bundle.source', '导出源')}>
                {preview.source === 'PUBLISHED'
                  ? t('app.bundle.sourcePublishedShort', '已发布快照')
                  : t('app.bundle.sourceDraftShort', '草稿定义')}
              </Descriptions.Item>
              <Descriptions.Item label={t('app.bundle.counts', '包含内容')}>
                {t('app.bundle.countsSummary', '{pages} 个页面 · {forms} 个表单 · {dirs} 个菜单目录', {
                  pages: preview.pageCount,
                  forms: preview.formCount,
                  dirs: preview.navigationDirectoryCount,
                })}
              </Descriptions.Item>
              <Descriptions.Item label={t('app.bundle.formCodes', '表单编码')} span={2}>
                {(preview.formCodes?.length ?? 0) > 0 ? preview.formCodes.join(', ') : '—'}
              </Descriptions.Item>
            </Descriptions>

            {previewStale && (
              <Alert
                showIcon
                type="info"
                title={t('app.bundle.overrideEditedHint', '已修改应用覆盖信息，可直接导入，或点击「重新预检」刷新预览摘要。')}
              />
            )}

            {rebindRows.length > 0 && (
              <>
                <Alert
                  showIcon
                  type="warning"
                  title={t('app.bundle.rebindWarning', '包含 {count} 项依赖源环境标识的配置已剥离，导入后需在目标环境中按清单重新绑定。', {
                    count: rebindRows.length,
                  })}
                />
                <DataTable<RebindRow>
                  rowKey="rowKey"
                  defaultOrder="provided"
                  settings={false}
                  cards={false}
                  selectable={false}
                  size="small"
                  columns={rebindColumns}
                  dataSource={rebindRows}
                  pagination={{pageSize: 50, hideOnSinglePage: true}}
                  scroll={{x: 'max-content', y: 220}}
                />
              </>
            )}
          </Space>
        )}
      </Space>
    </Modal>
  );
}

function toBundleOverrides(values: OverrideFormValues): BundleImportOverrides {
  return {
    name: values.nameLocalization?.defaultValue,
    nameLocalization: values.nameLocalization,
    description: values.description,
    navigationGroup: values.navigationGroup,
  };
}

type RebindStatusRow = BundleRebindEntry & {rowKey: string};

type RebindModalProps = {
  application?: ApplicationSummary;
  visible: boolean;
  operation: OperationScope;
  onClose: () => void;
  onRebound: () => Promise<void> | void;
};

export function RebindApplicationModal({
  application,
  visible,
  operation,
  onClose,
  onRebound,
}: RebindModalProps) {
  const {t, locale} = useI18n();
  const {message} = App.useApp();
  const fileInputRef = useRef<HTMLInputElement>(null);
  const [fileName, setFileName] = useState('');
  const [bundle, setBundle] = useState<ApplicationBundle>();
  const [preview, setPreview] = useState<BundleRebindPreview>();
  const [result, setResult] = useState<BundleRebindResult>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => {
    if (application) {
      setFileName('');
      setBundle(undefined);
      setPreview(undefined);
      setResult(undefined);
      setError('');
    }
  }, [application]);

  const appName = application
    ? resolveLocalizedText(application.nameLocalization, locale, undefined, 'TENANT', application.name).text
    : '';

  const runPreview = useCallback(async (candidate: ApplicationBundle) => {
    if (!application) return;
    const controller = operation.beginRead();
    if (!controller) return;
    setError('');
    setBusy(true);
    try {
      const checked = await post<BundleRebindPreview>(
        bundleRebindPreviewUrl(application.id),
        {bundle: candidate},
        {signal: controller.signal, notifyOnError: false},
      );
      if (!operation.current(controller.signal)) return;
      setPreview(checked);
      setResult(undefined);
    } catch (cause) {
      if (operation.current(controller.signal)) {
        setError(resolveApiErrorMessage(cause, t('app.bundle.rebindPreviewFailed', '重绑预检失败')));
      }
    } finally {
      operation.finish(controller);
      if (operation.current()) setBusy(false);
    }
  }, [application, operation, t]);

  const handleFileChange = async (event: ChangeEvent<HTMLInputElement>) => {
    const file = event.target.files?.[0];
    event.target.value = '';
    if (!file) return;
    setError('');
    const raw = await file.text();
    const parsed = parseBundleText(raw);
    if (!parsed.ok) {
      setError(t('app.bundle.errorInvalidFormat', '文件内容不符合应用定义包结构规范。'));
      return;
    }
    setFileName(file.name);
    setBundle(parsed.bundle);
    await runPreview(parsed.bundle);
  };

  const handleApply = async () => {
    if (!application || !bundle || busy) return;
    const controller = operation.begin();
    if (!controller) return;
    setError('');
    setBusy(true);
    try {
      const applied = await post<BundleRebindResult>(
        bundleRebindUrl(application.id),
        {bundle},
        {signal: controller.signal, notifyOnError: false},
      );
      if (!operation.current(controller.signal)) return;
      setResult(applied);
      setPreview(undefined);
      message.success(
        t('app.bundle.rebindSuccess', '自动重绑完成：恢复 {relations} 项关联、{nav} 个菜单目录', {
          relations: applied.relationsRestored,
          nav: applied.navigationRestored,
        }),
      );
      await onRebound();
    } catch (cause) {
      if (operation.current(controller.signal)) {
        setError(resolveApiErrorMessage(cause, t('app.bundle.rebindFailed', '自动重绑执行失败')));
      }
    } finally {
      operation.finish(controller);
      if (operation.current()) setBusy(false);
    }
  };

  const kindLabel = useCallback((kind: BundleRebindKind) => ({
    FORM_RELATION: t('app.bundle.rebind.formRelation', '表单关联'),
    INVERSE_VIEW: t('app.bundle.rebind.inverseView', '反向关联视图'),
    RELATED_CALCULATION: t('app.bundle.rebind.relatedCalculation', '关联计算'),
    EXECUTION_RULE: t('app.bundle.rebind.executionRule', '审批执行规则'),
    NAVIGATION_DIRECTORY: t('app.bundle.rebind.navigationDirectory', '自定义菜单目录'),
  })[kind] ?? kind, [t]);

  const statusTag = useCallback((status: BundleRebindStatus) => {
    switch (status) {
      case 'READY':
        return <Tag color="green">{t('app.bundle.rebindStatus.ready', '可自动恢复')}</Tag>;
      case 'ALREADY_BOUND':
        return <Tag color="blue">{t('app.bundle.rebindStatus.alreadyBound', '已绑定')}</Tag>;
      case 'WAITING_TARGET_PUBLISH':
        return <Tag color="orange">{t('app.bundle.rebindStatus.waitingPublish', '待目标表单发布')}</Tag>;
      default:
        return <Tag>{t('app.bundle.rebindStatus.manual', '需手动配置')}</Tag>;
    }
  }, [t]);

  const rows: RebindStatusRow[] = useMemo(() => {
    const list = result?.remainingItems ?? preview?.items ?? [];
    return list.map((item, idx) => ({
      ...item,
      rowKey: `${item.kind}-${item.formCode ?? ''}-${item.itemId ?? idx}-${idx}`,
    }));
  }, [preview?.items, result?.remainingItems]);

  const columns: ColumnsType<RebindStatusRow> = useMemo(() => [
    {
      title: t('app.bundle.rebindKind', '类型'),
      dataIndex: 'kind',
      key: 'kind',
      width: 120,
      render: (value: BundleRebindKind) => kindLabel(value),
    },
    {
      title: t('app.bundle.rebindStatusCol', '状态'),
      dataIndex: 'status',
      key: 'status',
      width: 130,
      render: (value: BundleRebindStatus) => statusTag(value),
    },
    {
      title: t('app.bundle.rebindTarget', '字段/标识'),
      key: 'target',
      ellipsis: true,
      render: (_, row) => [row.formCode, row.fieldId, row.targetFormCode ? `→ ${row.targetFormCode}` : undefined]
        .filter(Boolean).join(' · ') || row.itemId || '—',
    },
    {
      title: t('app.bundle.rebindDetail', '说明'),
      dataIndex: 'summary',
      key: 'summary',
      width: 150,
      ellipsis: true,
      render: (value?: string) => value || '—',
    },
  ], [kindLabel, statusTag, t]);

  return (
    <Modal
      open={!!application && visible}
      title={t('app.bundle.rebindTitle', '自动重绑同应用依赖 · {name}', {name: appName})}
      width={860}
      destroyOnHidden
      closable={!busy}
      mask={{closable: !busy}}
      onCancel={() => {if (!busy) onClose();}}
      footer={<TableActions
        selectedKeys={[]}
        selectedRows={[]}
        buttons={[
          {key: 'close', sort: 0, disabled: busy, text: t('app.cancel', '取消')},
          ...(preview && preview.readyCount > 0 ? [{
            key: 'apply',
            sort: 1,
            type: 'primary' as const,
            icon: 'LinkOutlined',
            loading: busy,
            disabled: busy,
            text: t('app.bundle.rebindApply', '执行自动重绑 ({count})', {count: preview.readyCount}),
          }] : []),
        ]}
        onButtonEvents={{
          close: () => {if (!busy) onClose();},
          apply: () => void handleApply(),
        }}
      />}
    >
      <Space orientation="vertical" size="middle" style={{width: '100%'}}>
        <Alert
          type="info"
          showIcon
          title={t('app.bundle.rebindHint', '上传原应用定义包 (.bundle.json) 后，系统可自动恢复同应用的菜单目录结构与目标已发布的表单关联；跨应用与流程规则仍保持清晰清单由管理员手动绑定。')}
        />
        <input
          ref={fileInputRef}
          type="file"
          accept=".json,application/json"
          style={{display: 'none'}}
          onChange={event => void handleFileChange(event)}
        />
        <Space align="center">
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[{
              key: 'pick',
              sort: 0,
              icon: 'UploadOutlined',
              disabled: busy,
              text: t('app.bundle.chooseFile', '选择应用定义包 (.json)'),
            }]}
            onButtonEvents={{pick: () => fileInputRef.current?.click()}}
          />
          {fileName && <Typography.Text type="secondary">{fileName}</Typography.Text>}
        </Space>
        {error && <Alert type="error" showIcon title={error}/>}
        {preview && (
          <Descriptions size="small" bordered column={4}>
            <Descriptions.Item label={t('app.bundle.rebindStatus.ready', '可自动恢复')}>
              <Tag color="green">{preview.readyCount}</Tag>
            </Descriptions.Item>
            <Descriptions.Item label={t('app.bundle.rebindStatus.waitingPublish', '待目标表单发布')}>
              <Tag color="orange">{preview.waitingCount}</Tag>
            </Descriptions.Item>
            <Descriptions.Item label={t('app.bundle.rebindStatus.alreadyBound', '已绑定')}>
              <Tag color="blue">{preview.alreadyBoundCount}</Tag>
            </Descriptions.Item>
            <Descriptions.Item label={t('app.bundle.rebindStatus.manual', '需手动配置')}>
              <Tag>{preview.manualCount}</Tag>
            </Descriptions.Item>
          </Descriptions>
        )}
        {result && (
          <Alert
            type="success"
            showIcon
            title={t('app.bundle.rebindSuccess', '自动重绑完成：恢复 {relations} 项关联、{nav} 个菜单目录', {
              relations: result.relationsRestored,
              nav: result.navigationRestored,
            })}
          />
        )}
        {rows.length > 0 && (
          <DataTable<RebindStatusRow>
            rowKey="rowKey"
            defaultOrder="provided"
            settings={false}
            cards={false}
            selectable={false}
            size="small"
            columns={columns}
            dataSource={rows}
            pagination={{pageSize: 50, hideOnSinglePage: true}}
            scroll={{x: 'max-content', y: 240}}
          />
        )}
      </Space>
    </Modal>
  );
}
