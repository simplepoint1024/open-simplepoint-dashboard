import {useRef, useState} from 'react';
import {Alert, Space, Tag, Typography} from 'antd';
import {get, post} from '@simplepoint/shared/api/methods';
import {request, resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useOwnedData} from '@simplepoint/shared/hooks/useOwnedData';
import {resolveLocalizedText} from '@simplepoint/shared/i18n/localizedText';
import DataTable from '../../DataTable';
import ResourceDrawer from '../../ResourceDrawer';
import TableActions from '../../Table/Actions';
import type {ApplicationFormRuntimeView} from '../contracts';
import {
  correctionCsv,
  InvalidImportFile,
  readImportFile,
  templateCsv,
  type ImportColumn,
  type ImportFile,
  type ImportResult,
  type ImportTemplate,
} from './csv';
import {
  buildImportUploadFormData,
  classifyImportFilename,
  IMPORT_FILE_ACCEPT,
  isSignedTemplateCsv,
  MAX_IMPORT_UPLOAD_BYTES,
  parseContentDispositionFilename,
  sanitizeDownloadFilename,
  spreadsheetColumnLetter,
  summarizeImportResults,
  triggerBlobDownload,
} from './upload';

type Props = {
  descriptor: ApplicationFormRuntimeView;
  url: string;
  available: boolean;
  onClose: () => void;
  onSaved: () => void;
};

type ImportSource =
  | {kind: 'csv-batch'; file: ImportFile; filename: string}
  | {kind: 'upload'; file: File; filename: string; format: 'xlsx' | 'csv'};

export default function RecordImportDrawer({descriptor, url, available, onClose, onSaved}: Props) {
  const {t, locale} = useI18n();
  const operation = useOperationScope(url);
  const input = useRef<HTMLInputElement>(null);
  const [source, setSource] = useState<ImportSource>();
  const [results, setResults] = useState<ImportResult[]>([]);
  const [error, setError] = useState('');
  const [downloadingXlsx, setDownloadingXlsx] = useState(false);
  const [previewing, setPreviewing] = useState(false);
  const [writing, setWriting] = useState(false);

  const query = useOwnedData<ImportTemplate>(
    ['app', 'runtime', 'record-import', url, descriptor.formVersion],
    ({signal}) => get(url, undefined, {signal, notifyOnError: false}),
    {enabled: operation.selected && available, retry: false, refetchOnMount: 'always'},
  );
  const template =
    query.data?.runtime.formId === descriptor.formId && query.data.runtime.formVersion === descriptor.formVersion
      ? query.data
      : undefined;

  const label = (column: ImportColumn) =>
    resolveLocalizedText(column.labelLocalization, locale, undefined, 'TENANT', column.label).text;
  const rowKey = t('app.import.key', '行标识');

  const downloadCsv = (content: string, suffix = '') => {
    const filename = sanitizeDownloadFilename(
      `${descriptor.pageName || descriptor.formName}${suffix}.csv`,
      `records${suffix}.csv`,
    );
    triggerBlobDownload(new Blob([content], {type: 'text/csv;charset=utf-8'}), filename);
  };

  const downloadXlsxTemplate = async () => {
    if (!template || !available) return;
    const job = operation.beginRead();
    if (!job) return;
    setDownloadingXlsx(true);
    setError('');
    try {
      const response = await request<Response>(`${url}/template.xlsx`, {
        method: 'GET',
        responseType: 'response',
        signal: job.signal,
        notifyOnError: false,
      });
      const blob = await response.blob();
      if (!operation.current(job.signal)) return;
      const fallbackName = `${descriptor.pageName || descriptor.formName || 'records'}-import-template.xlsx`;
      const filename = parseContentDispositionFilename(response.headers.get('content-disposition'), fallbackName);
      triggerBlobDownload(blob, filename);
    } catch (cause) {
      if (operation.current(job.signal)) {
        setError(resolveApiErrorMessage(cause, t('app.import.templateDownloadFailed', 'Excel 模板下载失败')));
      }
    } finally {
      if (operation.current(job.signal)) setDownloadingXlsx(false);
      operation.finish(job);
    }
  };

  const preview = async (selection: File) => {
    if (!template || !available) return;
    const kind = classifyImportFilename(selection.name);
    if (kind === 'unsupported') {
      setError(t('app.import.unsupportedFile', '仅支持上传 .xlsx 或 .csv 文件'));
      return;
    }
    if (selection.size === 0) {
      setError(t('app.import.emptyFile', '所选文件为空，请填写数据后重新上传'));
      return;
    }
    if (selection.size > MAX_IMPORT_UPLOAD_BYTES) {
      setError(t('app.import.uploadTooLarge', '上传文件大小不能超过 5 MB'));
      return;
    }

    const job = operation.beginRead();
    if (!job) return;
    setPreviewing(true);
    setError('');
    setSource(undefined);
    setResults([]);
    try {
      if (kind === 'csv') {
        const head = new TextDecoder('utf-8', {fatal: false}).decode(await selection.slice(0, 256).arrayBuffer());
        if (!operation.current(job.signal)) return;
        if (isSignedTemplateCsv(head)) {
          if (selection.size > 2_000_000) throw new InvalidImportFile('size');
          const text = new TextDecoder('utf-8', {fatal: true, ignoreBOM: true}).decode(await selection.arrayBuffer());
          const parsed = readImportFile(text, descriptor, template);
          if (!operation.current(job.signal)) return;
          const response = await post<ImportResult[]>(`${url}/preview`, parsed.batch, {
            signal: job.signal,
            notifyOnError: false,
          });
          if (operation.current(job.signal)) {
            setSource({kind: 'csv-batch', file: parsed, filename: selection.name});
            setResults(response);
          }
          return;
        }
      }

      const response = await request<ImportResult[]>(`${url}/upload/preview`, {
        method: 'POST',
        body: buildImportUploadFormData(selection),
        signal: job.signal,
        notifyOnError: false,
      });
      if (operation.current(job.signal)) {
        setSource({kind: 'upload', file: selection, filename: selection.name, format: kind});
        setResults(response);
      }
    } catch (cause) {
      if (operation.current(job.signal)) {
        setError(
          cause instanceof InvalidImportFile
            ? t(`app.import.file.${cause.reason}`, {row: String(cause.row ?? 1), max: String(template.maxRows)})
            : resolveApiErrorMessage(cause, t('app.import.readFailed', '文件读取或预检失败')),
        );
      }
    } finally {
      if (operation.current(job.signal)) setPreviewing(false);
      operation.finish(job);
    }
  };

  const commit = async () => {
    if (!source || !available) return;
    const job = operation.begin();
    if (!job) return;
    setWriting(true);
    setError('');
    try {
      const response =
        source.kind === 'upload'
          ? await request<ImportResult[]>(`${url}/upload`, {
              method: 'POST',
              body: buildImportUploadFormData(source.file),
              signal: job.signal,
              notifyOnError: false,
            })
          : await post<ImportResult[]>(url, source.file.batch, {
              signal: job.signal,
              notifyOnError: false,
            });
      if (operation.current(job.signal)) {
        setResults(response);
        if (response.some((row) => row.status === 'SAVED')) onSaved();
      }
    } catch (cause) {
      if (operation.current(job.signal)) {
        setError(resolveApiErrorMessage(cause, t('app.import.commitFailed', '导入中断，可使用同一文件重试')));
      }
    } finally {
      if (operation.current(job.signal)) setWriting(false);
      operation.finish(job);
    }
  };

  const fieldName = (position?: number | null) => {
    if (position == null) return '';
    if (position === 0) return rowKey;
    if (source?.kind === 'csv-batch') {
      const column = template?.columns.find((item) => item.fieldId === source.file.batch.columns[position - 1]);
      return column ? label(column) : t('app.import.columnNumber', '第 {number} 列', {number: position + 1});
    }
    const letter = spreadsheetColumnLetter(position);
    return letter
      ? t('app.import.spreadsheetColumn', '第 {number} 列 ({letter})', {number: position, letter})
      : t('app.import.columnNumber', '第 {number} 列', {number: position});
  };

  const statusTone = (status: ImportResult['status']) =>
    status === 'SAVED' ? 'success' : status === 'READY' ? 'processing' : 'error';

  const statusText = (status: ImportResult['status']) => {
    const fallback = status === 'SAVED' ? '已保存' : status === 'READY' ? '可导入' : '校验未通过';
    return t(`app.import.status.${status}`, fallback);
  };

  const summary = summarizeImportResults(results);
  const disabled = operation.busy || !available || !template || query.isError || query.isFetching;
  const canDownloadCorrection = source?.kind === 'csv-batch' && results.some((row) => row.retryKey);

  return (
    <ResourceDrawer
      open
      locked={writing}
      title={t('app.import.title', '批量导入')}
      placement="right"
      defaultWidth={800}
      onClose={onClose}
    >
      <Space orientation="vertical" style={{width: '100%'}} size="middle">
        <Typography.Text type="secondary">
          {t(
            'app.import.helpXlsx',
            '支持下载标准 Excel (.xlsx) 或 CSV 模板填写后直接上传，也支持上传普通 .xlsx / .csv 表格自动匹配表头与选项。单次最多导入 {max} 行。',
            {max: template?.maxRows ?? 100},
          )}
        </Typography.Text>
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'templateXlsx',
              sort: 0,
              icon: 'CloudDownloadOutlined',
              text: t('app.import.downloadXlsx', '下载 Excel 导入模板 (.xlsx)'),
              loading: downloadingXlsx,
              disabled,
            },
            {
              key: 'template',
              sort: 1,
              icon: 'DownloadOutlined',
              text: t('app.import.download', '下载 CSV 模板'),
              disabled,
            },
            {
              key: 'pick',
              sort: 2,
              icon: 'UploadOutlined',
              text: t('app.import.pickSpreadsheet', '选择 .xlsx / .csv 并预检'),
              loading: previewing,
              disabled,
            },
            ...(canDownloadCorrection
              ? [
                  {
                    key: 'correct',
                    sort: 3,
                    icon: 'DownloadOutlined',
                    text: t('app.import.downloadCorrection', '下载修正文件'),
                    disabled,
                  },
                ]
              : []),
            {
              key: 'commit',
              sort: 4,
              type: 'primary',
              icon: 'ImportOutlined',
              text: t('app.import.save', '导入为草稿'),
              loading: writing,
              disabled:
                disabled ||
                !source ||
                results.some((row) => row.status === 'INVALID') ||
                !results.some((row) => row.status === 'READY'),
            },
          ]}
          onButtonEvents={{
            templateXlsx: () => void downloadXlsxTemplate(),
            template: () => {
              if (template && available) {
                downloadCsv(templateCsv(descriptor, template, crypto.randomUUID(), rowKey, label));
              }
            },
            correct: () => {
              if (source?.kind === 'csv-batch' && !disabled) {
                downloadCsv(correctionCsv(source.file, results), '-retry');
              }
            },
            pick: () => input.current?.click(),
            commit: () => void commit(),
          }}
        />
        <input
          type="file"
          hidden
          accept={IMPORT_FILE_ACCEPT}
          ref={input}
          onChange={(event) => {
            const selected = event.currentTarget.files?.[0];
            event.currentTarget.value = '';
            if (selected) void preview(selected);
          }}
        />
        {source && (
          <Space wrap size={[8, 6]}>
            <Tag color="blue">
              {source.kind === 'upload'
                ? source.format === 'xlsx'
                  ? 'Excel (.xlsx)'
                  : t('app.import.modeDirectCsv', 'CSV 直接上传')
                : t('app.import.modeSignedCsv', '模板 CSV')}
            </Tag>
            <Typography.Text strong>{source.filename}</Typography.Text>
            {summary.total > 0 && (
              <>
                <Tag>{t('app.import.summaryTotal', '共 {count} 行', {count: summary.total})}</Tag>
                {summary.ready > 0 && (
                  <Tag color="processing">{t('app.import.summaryReady', '可导入 {count}', {count: summary.ready})}</Tag>
                )}
                {summary.saved > 0 && (
                  <Tag color="success">{t('app.import.summarySaved', '已保存 {count}', {count: summary.saved})}</Tag>
                )}
                {summary.invalid > 0 && (
                  <Tag color="error">{t('app.import.summaryInvalid', '异常 {count}', {count: summary.invalid})}</Tag>
                )}
              </>
            )}
          </Space>
        )}
        {!!query.data && !template && (
          <Alert type="warning" showIcon title={t('app.runtime.versionChanged', '表单已更新，请加载新版本后继续')} />
        )}
        {(error || query.error) && (
          <Alert
            showIcon
            type="error"
            title={error || resolveApiErrorMessage(query.error, t('app.import.readFailed', '文件读取或预检失败'))}
          />
        )}
        {results.length > 0 && (
          <DataTable<ImportResult>
            rowKey="row"
            settings={false}
            defaultOrder="provided"
            selectable={false}
            pagination={false}
            scroll={{x: 560, y: 380}}
            dataSource={results}
            columns={[
              {
                key: 'row',
                title: source?.kind === 'csv-batch' ? t('app.import.row', '文件行') : t('app.import.dataRow', '数据行'),
                width: 90,
                render: (_, entry) =>
                  source?.kind === 'csv-batch'
                    ? (source.file.positions[entry.row - 1]?.number ?? entry.row)
                    : entry.row,
              },
              {
                key: 'state',
                title: t('app.import.status', '状态'),
                width: 120,
                render: (_, entry) => <Tag color={statusTone(entry.status)}>{statusText(entry.status)}</Tag>,
              },
              {
                key: 'issues',
                title: t('app.import.issue', '预检与导入结果'),
                render: (_, entry) => (
                  <>
                    {entry.issues
                      .map((issue) => [fieldName(issue.column), t(issue.messageKey)].filter(Boolean).join(' · '))
                      .join('；')}
                    {entry.retryKey && source?.kind === 'csv-batch' && (
                      <div>{t('app.import.correctInFile', '请在修正文件中修改本行数据，再重新预检。')}</div>
                    )}
                  </>
                ),
              },
            ]}
          />
        )}
      </Space>
    </ResourceDrawer>
  );
}
