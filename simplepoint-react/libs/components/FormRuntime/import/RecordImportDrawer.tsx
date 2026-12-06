import {useRef, useState} from 'react';
import {Alert, Space} from 'antd';
import {get, post} from '@simplepoint/shared/api/methods';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useOwnedData} from '@simplepoint/shared/hooks/useOwnedData';
import {resolveLocalizedText} from '@simplepoint/shared/i18n/localizedText';
import DataTable from '../../DataTable';
import ResourceDrawer from '../../ResourceDrawer';
import TableActions from '../../Table/Actions';
import type {ApplicationFormRuntimeView} from '../contracts';
import {correctionCsv, InvalidImportFile, readImportFile, templateCsv, type ImportColumn, type ImportFile,
  type ImportResult, type ImportTemplate} from './csv';

type Props = {descriptor: ApplicationFormRuntimeView; url: string; available: boolean; onClose: () => void; onSaved: () => void};

export default function RecordImportDrawer({descriptor, url, available, onClose, onSaved}: Props) {
  const {t, locale} = useI18n();
  const operation = useOperationScope(url);
  const input = useRef<HTMLInputElement>(null);
  const [file, setFile] = useState<ImportFile>();
  const [results, setResults] = useState<ImportResult[]>([]);
  const [error, setError] = useState('');
  const [writing, setWriting] = useState(false);
  const query = useOwnedData<ImportTemplate>(['app', 'runtime', 'record-import', url, descriptor.formVersion],
    ({signal}) => get(url, undefined, {signal, notifyOnError: false}),
    {enabled: operation.selected && available, retry: false, refetchOnMount: 'always'});
  const template = query.data?.runtime.formId === descriptor.formId
      && query.data.runtime.formVersion === descriptor.formVersion ? query.data : undefined;
  const label = (column: ImportColumn) => resolveLocalizedText(column.labelLocalization, locale, undefined, 'TENANT', column.label).text;
  const rowKey = t('app.import.key', '行标识');
  const download = (content: string, suffix = '') => {
    const href = URL.createObjectURL(new Blob([content], {type: 'text/csv;charset=utf-8'}));
    const anchor = document.createElement('a');
    anchor.href = href; anchor.download = descriptor.formName + suffix + '.csv'; anchor.click();
    setTimeout(() => URL.revokeObjectURL(href), 1000);
  };
  const preview = async (selection: File) => {
    if (!template || !available) return;
    const job = operation.beginRead(); if (!job) return;
    setError(''); setFile(undefined); setResults([]);
    try {
      if (selection.size > 2_000_000) throw new InvalidImportFile('size');
      const text = new TextDecoder('utf-8', {fatal: true, ignoreBOM: true}).decode(await selection.arrayBuffer());
      const parsed = readImportFile(text, descriptor, template);
      if (!operation.current(job.signal)) return;
      const response = await post<ImportResult[]>(url + '/preview', parsed.batch, {signal: job.signal, notifyOnError: false});
      if (operation.current(job.signal)) {setFile(parsed); setResults(response);}
    } catch (cause) {
      if (operation.current(job.signal)) setError(cause instanceof InvalidImportFile
        ? t('app.import.file.' + cause.reason, {row: String(cause.row ?? 1), max: String(template.maxRows)})
        : resolveApiErrorMessage(cause, t('app.import.readFailed', '文件读取或预检失败')));
    } finally {operation.finish(job);}
  };
  const commit = async () => {
    if (!file || !available) return;
    const job = operation.begin(); if (!job) return;
    setWriting(true); setError('');
    try {
      const response = await post<ImportResult[]>(url, file.batch, {signal: job.signal, notifyOnError: false});
      if (operation.current(job.signal)) {setResults(response); if (response.some(row => row.status === 'SAVED')) onSaved();}
    } catch (cause) {
      if (operation.current(job.signal)) setError(resolveApiErrorMessage(cause, t('app.import.commitFailed', '导入中断，可使用同一文件重试')));
    } finally {if (operation.current(job.signal)) setWriting(false); operation.finish(job);}
  };
  const fieldName = (position?: number | null) => {
    if (position == null) return '';
    if (position === 0) return rowKey;
    const column = template?.columns.find(item => item.fieldId === file?.batch.columns[position - 1]);
    return column ? label(column) : t('app.import.columnNumber', {number: position + 1});
  };
  const disabled = operation.busy || !available || !template || query.isError || query.isFetching;
  return <ResourceDrawer open locked={writing} title={t('app.import.title', '批量导入')} placement="right" defaultWidth={760} onClose={onClose}>
    <Space orientation="vertical" style={{width: '100%'}} size="middle">
      <p>{t('app.import.help', {max: template?.maxRows ?? 100})}</p>
      <TableActions selectedKeys={[]} selectedRows={[]} buttons={[
        {key: 'template', sort: 0, icon: 'DownloadOutlined', text: t('app.import.download', '下载 CSV 模板'), disabled},
        {key: 'pick', sort: 1, icon: 'FileSearchOutlined', text: t('app.import.pick', '选择文件并预检'), disabled},
        ...(file && results.some(row => row.retryKey) ? [{key: 'correct', sort: 2, icon: 'DownloadOutlined',
          text: t('app.import.downloadCorrection', '下载修正文件'), disabled}] : []),
        {key: 'commit', sort: 3, type: 'primary', icon: 'ImportOutlined', text: t('app.import.save', '导入为草稿'),
          disabled: disabled || !file || results.some(row => row.status === 'INVALID') || !results.some(row => row.status === 'READY')},
      ]} onButtonEvents={{
        template: () => {if (template && available) download(templateCsv(descriptor, template, crypto.randomUUID(), rowKey, label));},
        correct: () => {if (file && !disabled) download(correctionCsv(file, results), '-retry');},
        pick: () => input.current?.click(), commit: () => void commit()}}/>
      {/* The file remains local until parsed; the OSS attachment widget persists uploads. */}
      <input type="file" hidden accept=".csv,text/csv" ref={input} onChange={event => {
        const selected = event.currentTarget.files?.[0]; event.currentTarget.value = '';
        if (selected) void preview(selected);
      }}/>
      {!!query.data && !template && <Alert type="warning" showIcon title={t('app.runtime.versionChanged', '表单已更新，请加载新版本后继续')}/>}
      {(error || query.error) && <Alert showIcon type="error" title={error ||
        resolveApiErrorMessage(query.error, t('app.import.readFailed', '文件读取或预检失败'))}/>}
      {results.length > 0 && <DataTable<ImportResult> rowKey="row" settings={false} defaultOrder="provided"
        selectable={false} pagination={false} scroll={{x: 540, y: 380}} dataSource={results} columns={[
          {key: 'row', title: t('app.import.row', '文件行'), width: 90, render: (_, entry) => file?.positions[entry.row - 1]?.number},
          {key: 'state', title: t('app.import.status', '状态'), width: 120, render: (_, entry) => t('app.import.status.' + entry.status)},
          {key: 'issues', title: t('app.import.issue', '预检与导入结果'), render: (_, entry) => <>
            {entry.issues.map(issue => [fieldName(issue.column), t(issue.messageKey)].filter(Boolean).join(' · ')).join('；')}
            {entry.retryKey && <div>{t('app.import.correctInFile', '请在修正文件中修改本行数据，再重新预检。')}</div>}
          </>},
        ]}/>}
    </Space>
  </ResourceDrawer>;
}
