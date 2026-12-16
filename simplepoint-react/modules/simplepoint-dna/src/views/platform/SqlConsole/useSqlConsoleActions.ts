import type {TranslateFn} from '@simplepoint/shared/i18n/translator';
import {App as AntApp} from 'antd';
import {useCallback, useRef, useState, type RefObject} from 'react';
import {resolveErrorMessage} from '../shared';
import type {ParamModalState} from './SqlConsoleDialogs';
import type {SqlEditorRef} from './SqlEditor';
import {
  buildLocalExportArtifact,
  buildParameterPromptFields,
  type LocalExportFormat,
  type RememberedParameter,
} from './sqlWorksheetState';
import type {BuildSqlConsolePayloadOptions, ExportFormat, SqlQueryResult} from './types';

const saveBlob = (blob: Blob, fileName: string) => {
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement('a');
  anchor.href = url;
  anchor.download = fileName;
  document.body.appendChild(anchor);
  anchor.click();
  anchor.remove();
  window.setTimeout(() => URL.revokeObjectURL(url), 1000);
};

type UseSqlConsoleActionsOptions = {
  aliveRef: RefObject<boolean>;
  busyRef: RefObject<boolean>;
  editorRef: RefObject<SqlEditorRef | null>;
  exportFromServer: (format: ExportFormat, sqlOverride?: string) => Promise<Blob | null>;
  lastExecutedSql: string;
  onOpenOptions: () => void;
  parametersText: string;
  pinResult: (result: SqlQueryResult, executedSql: string) => void;
  queryResult: SqlQueryResult | null;
  sql: string;
  submit: (mode: 'explain' | 'query', options?: BuildSqlConsolePayloadOptions) => Promise<void>;
  t: TranslateFn;
};

export function useSqlConsoleActions({
  aliveRef,
  busyRef,
  editorRef,
  exportFromServer,
  lastExecutedSql,
  onOpenOptions,
  parametersText,
  pinResult,
  queryResult,
  sql,
  submit,
  t,
}: UseSqlConsoleActionsOptions) {
  const {message} = AntApp.useApp();
  const [exportFormat, setExportFormat] = useState<ExportFormat | null>(null);
  const [formattingSql, setFormattingSql] = useState(false);
  const formattingSqlRef = useRef(false);
  const paramMemoryRef = useRef(new Map<string, RememberedParameter>());
  const [paramModal, setParamModal] = useState<ParamModalState>({
    open: false,
    mode: 'query',
    targetSql: '',
    fields: [],
  });

  const submitWithParamCheck = useCallback(
    (mode: 'explain' | 'query', explicitSql?: string) => {
      const targetSql = explicitSql ?? editorRef.current?.getExecutionSql() ?? sql;
      if (!parametersText.trim()) {
        const fields = buildParameterPromptFields(targetSql, paramMemoryRef.current);
        if (fields.length > 0) {
          setParamModal({open: true, mode, targetSql, fields});
          return;
        }
      }
      void submit(mode, explicitSql ? {executionSql: explicitSql} : undefined);
    },
    [editorRef, parametersText, sql, submit],
  );

  const openParamPrompt = useCallback(() => {
    const targetSql = editorRef.current?.getExecutionSql() ?? sql;
    const fields = buildParameterPromptFields(targetSql, paramMemoryRef.current);
    if (fields.length === 0) {
      onOpenOptions();
      return;
    }
    setParamModal({open: true, mode: 'query', targetSql, fields});
  }, [editorRef, onOpenOptions, sql]);

  const confirmParamModal = useCallback(
    ({namedParameters, positionalParameters}: {namedParameters: Record<string, unknown>; positionalParameters: unknown[]}) => {
      for (const field of paramModal.fields) {
        const memKey = field.kind === 'named' ? `named:${field.key}` : field.key;
        paramMemoryRef.current.set(memKey, {value: field.value, valueType: field.valueType});
      }
      const targetMode = paramModal.mode;
      const targetSql = paramModal.targetSql;
      setParamModal(prev => ({...prev, open: false}));
      void submit(targetMode, {
        executionSql: targetSql,
        ignoreParameters: true,
        parameters: positionalParameters.length > 0 ? positionalParameters : undefined,
        namedParameters: Object.keys(namedParameters).length > 0 ? namedParameters : undefined,
      });
    },
    [paramModal, submit],
  );

  const exportLocalResults = useCallback(
    (format: LocalExportFormat) => {
      if (busyRef.current || !queryResult) return;
      busyRef.current = true;
      setExportFormat(format);
      try {
        const artifact = buildLocalExportArtifact(format, queryResult);
        saveBlob(new Blob([artifact.content], {type: artifact.mime}), artifact.fileName);
        message.success(t('dna.federation.sqlConsole.page.success.export', '查询结果已导出'));
      } catch (error) {
        message.error(resolveErrorMessage(error, t('dna.federation.sqlConsole.page.error.export', '查询结果导出失败')));
      } finally {
        busyRef.current = false;
        setExportFormat(null);
      }
    },
    [busyRef, message, queryResult, t],
  );

  const exportServerResults = useCallback(
    async (format: ExportFormat) => {
      if (busyRef.current || !queryResult) return;
      busyRef.current = true;
      setExportFormat(format);
      try {
        const blob = await exportFromServer(format, lastExecutedSql);
        if (blob) {
          saveBlob(blob, `export.${format.toLowerCase()}`);
          message.success(t('dna.federation.sqlConsole.page.success.export', '查询结果已导出'));
        }
      } finally {
        busyRef.current = false;
        setExportFormat(null);
      }
    },
    [busyRef, exportFromServer, lastExecutedSql, message, queryResult, t],
  );

  const handlePinResult = useCallback(() => {
    if (!queryResult) return;
    pinResult(queryResult, lastExecutedSql || sql);
    message.success(t('dna.federation.sqlConsole.page.success.pinned', '已固定结果快照，可在“固定快照”页签对比查看'));
  }, [lastExecutedSql, message, pinResult, queryResult, sql, t]);

  const handleFormatSql = useCallback(async () => {
    if (formattingSqlRef.current) return;
    formattingSqlRef.current = true;
    setFormattingSql(true);
    try {
      const result = await editorRef.current?.formatSql();
      if (!result || result === 'empty') {
        message.warning(t('dna.federation.sqlConsole.page.warning.formatEmpty', '请输入要格式化的 SQL'));
      } else if (result === 'unchanged') {
        message.success(t('dna.federation.sqlConsole.page.success.alreadyFormatted', 'SQL 已符合格式规范'));
      } else {
        message.success(t('dna.federation.sqlConsole.page.success.format', 'SQL 已格式化'));
      }
    } catch (error) {
      message.error(resolveErrorMessage(error, t('dna.federation.sqlConsole.page.error.format', 'SQL 格式化失败')));
    } finally {
      formattingSqlRef.current = false;
      if (aliveRef.current) setFormattingSql(false);
    }
  }, [aliveRef, editorRef, message, t]);

  return {
    exportFormat,
    formattingSql,
    paramModal,
    setParamModal,
    submitWithParamCheck,
    openParamPrompt,
    confirmParamModal,
    exportLocalResults,
    exportServerResults,
    handlePinResult,
    handleFormatSql,
  };
}
