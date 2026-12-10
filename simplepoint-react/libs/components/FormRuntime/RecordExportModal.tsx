import {useMemo, useRef, useState} from 'react';
import {Alert, App, Modal} from 'antd';
import type {RJSFSchema} from '@rjsf/utils';
import SForm from '../SForm/Lazy';
import type {SFormHandle} from '../SForm';
import TableActions from '../Table/Actions';
import {post} from '@simplepoint/shared/api/methods';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import type {ApplicationFormRuntimeView} from './contracts';
import type {recordPageQuery} from './recordTableModel';

type ActiveQuery = Pick<ReturnType<typeof recordPageQuery>, 'filter' | 'sorts'>;

type ExportFormat = 'XLSX' | 'CSV';
type ExportResponse = {
  filename: string;
  contentType: string;
  contentBase64: string;
  rowCount: number;
  truncated: boolean;
};
type ExportFormValues = {format: ExportFormat; fieldScope: 'ALL' | 'CUSTOM'; fieldIds?: string[]};

function triggerBase64Download(filename: string, contentType: string, contentBase64: string) {
  const binary = atob(contentBase64);
  const bytes = new Uint8Array(binary.length);
  for (let index = 0; index < binary.length; index++) {
    bytes[index] = binary.charCodeAt(index);
  }
  const blob = new Blob([bytes], {type: contentType});
  const href = URL.createObjectURL(blob);
  const anchor = document.createElement('a');
  anchor.href = href;
  anchor.download = filename;
  anchor.style.display = 'none';
  document.body.appendChild(anchor);
  anchor.click();
  anchor.remove();
  setTimeout(() => URL.revokeObjectURL(href), 1500);
}

export default function RecordExportModal({
  url,
  descriptor,
  query,
  available,
  onClose,
}: {
  url: string;
  descriptor: ApplicationFormRuntimeView;
  query?: ActiveQuery;
  available: boolean;
  onClose: () => void;
}) {
  const {t} = useI18n();
  const {message} = App.useApp();
  const selected = usePageSelected();
  const operation = useOperationScope(url);
  const formRef = useRef<SFormHandle>(null);
  const [values, setValues] = useState<ExportFormValues>({format: 'XLSX', fieldScope: 'ALL', fieldIds: []});
  const [error, setError] = useState('');

  const fieldOptions = useMemo(() => [
    {value: 'recordState', label: t('app.runtime.record.state', '状态')},
    ...descriptor.document.fields.map(field => ({value: field.fieldId, label: field.label})),
    {value: 'createdBy', label: t('app.runtime.record.createdBy', '创建人')},
    {value: 'createdAt', label: t('app.runtime.record.createdAt', '创建时间')},
    {value: 'updatedBy', label: t('app.runtime.record.updatedBy', '更新人')},
    {value: 'updatedAt', label: t('app.runtime.record.updatedAt', '更新时间')},
  ], [descriptor.document.fields, t]);

  const schema: RJSFSchema = useMemo(() => ({
    type: 'object',
    required: ['format', 'fieldScope'],
    properties: {
      format: {
        type: 'string',
        title: t('app.export.format', '导出格式'),
        oneOf: [
          {const: 'XLSX', title: t('app.export.formatXlsx', 'Excel 表格 (.xlsx)')},
          {const: 'CSV', title: t('app.export.formatCsv', 'CSV 文本 (.csv)')},
        ],
      },
      fieldScope: {
        type: 'string',
        title: t('app.export.fieldScope', '导出列范围'),
        oneOf: [
          {const: 'ALL', title: t('app.export.scopeAll', '全部可见字段')},
          {const: 'CUSTOM', title: t('app.export.scopeCustom', '按需选择字段')},
        ],
      },
      ...(values.fieldScope === 'CUSTOM' ? {
        fieldIds: {
          type: 'array',
          title: t('app.export.selectFields', '选择导出字段'),
          uniqueItems: true,
          items: {
            type: 'string',
            oneOf: fieldOptions.map(option => ({const: option.value, title: option.label})),
          },
        },
      } : {}),
    },
  }), [fieldOptions, t, values.fieldScope]);

  const handleExport = async (submitted: ExportFormValues) => {
    if (!available || operation.busy) return;
    const chosenFields = submitted.fieldScope === 'CUSTOM' ? (submitted.fieldIds ?? []) : [];
    if (submitted.fieldScope === 'CUSTOM' && !chosenFields.length) {
      setError(t('app.export.emptyFields', '请至少选择一个要导出的字段'));
      return;
    }
    const request = operation.begin();
    if (!request) return;
    setError('');
    try {
      const result = await post<ExportResponse>(
        url,
        {
          format: submitted.format,
          fieldIds: chosenFields,
          filter: query?.filter,
          sorts: query?.sorts ?? [],
        },
        {signal: request.signal, notifyOnError: false},
      );
      if (!operation.current(request.signal)) return;
      triggerBase64Download(result.filename, result.contentType, result.contentBase64);
      if (result.truncated) {
        message.warning(t('app.export.truncated', '已导出前 {count} 条记录（达到单次导出上限）', {count: result.rowCount}));
      } else {
        message.success(t('app.export.success', '已成功导出 {count} 条记录', {count: result.rowCount}));
      }
      onClose();
    } catch (cause) {
      if (operation.current(request.signal)) {
        setError(resolveApiErrorMessage(cause, t('app.export.failed', '数据导出失败')));
      }
    } finally {
      operation.finish(request);
    }
  };

  return <Modal
    open={selected}
    title={t('app.export.title', '导出数据')}
    width={520}
    destroyOnHidden
    closable={!operation.busy}
    mask={{closable: !operation.busy}}
    footer={<TableActions
      selectedKeys={[]}
      selectedRows={[]}
      buttons={[
        {key: 'cancel', sort: 0, disabled: operation.busy, text: t('app.cancel', '取消')},
        {
          key: 'confirm',
          sort: 1,
          type: 'primary',
          icon: 'DownloadOutlined',
          disabled: !available || operation.busy,
          loading: operation.busy,
          text: t('app.export.confirm', '开始导出'),
        },
      ]}
      onButtonEvents={{
        cancel: () => {if (!operation.busy) onClose();},
        confirm: () => formRef.current?.submit(),
      }}
    />}
    onCancel={() => {if (!operation.busy) onClose();}}
  >
    <Alert
      type="info"
      showIcon
      style={{marginBottom: 16}}
      title={t('app.export.hint', '将按当前列表筛选条件、排序及您的字段与数据权限导出，单次最多导出 10,000 条记录。')}
    />
    {error && <Alert type="error" showIcon style={{marginBottom: 16}} title={error}/>}
    <SForm
      ref={formRef}
      hideSubmit
      disabled={operation.busy || !available}
      schema={schema}
      formData={values}
      onChange={({formData}, changed) => {
        if (changed && formData) {
          setValues(formData as ExportFormValues);
          setError('');
        }
      }}
      onSubmit={({formData}) => {
        if (formData) void handleExport(formData as ExportFormValues);
      }}
    />
  </Modal>;
}
