import {
  bundleRebindPreviewUrl,
  bundleRebindUrl,
  parseBundleText,
  type ApplicationBundle,
  type BundleRebindEntry,
  type BundleRebindKind,
  type BundleRebindPreview,
  type BundleRebindResult,
  type BundleRebindStatus,
} from './bundle';
import type {ApplicationSummary} from './model';
import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {post} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import type {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {resolveLocalizedText} from '@simplepoint/shared/i18n/localizedText';
import {Alert, App, Descriptions, Modal, Space, Tag, Typography} from 'antd';
import {type ChangeEvent, useCallback, useEffect, useMemo, useRef, useState} from 'react';

type OperationScope = ReturnType<typeof useOperationScope>;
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
