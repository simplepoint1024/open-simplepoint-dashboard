import {DEFAULT_TABLE_PAGE_SIZE} from '@simplepoint/shared/types/pagination';
import {useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState} from 'react';
import type {QueryFunctionContext} from '@tanstack/react-query';
import type {IChangeEvent} from '@rjsf/core';
import type {RJSFSchema} from '@rjsf/utils';
import type {FilterValue, SorterResult, TablePaginationConfig} from 'antd/es/table/interface';
import {App} from 'antd';
import {sortSchemaProperties, useSchema, type TableSchema, type TableSchemaProps} from '@simplepoint/shared/hooks/useSchema';
import {isHttpError, resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {del, get, post, put} from '@simplepoint/shared/api/methods';
import {useOwnedData} from '@simplepoint/shared/hooks/useOwnedData';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {getStoredContextId, getStoredRoleId, getStoredTenantId} from '@simplepoint/shared/api/contextId';
import type {TableButtonProps, TableChangeExtra, TableOnChange} from '../Table';
import type {
  SimpleTableAfterSubmitContext,
  SimpleTableBeforeSubmitContext,
  SimpleTableFormData,
  SimpleTableProps,
  SimpleTableRecord,
  SimpleTableRefreshTargets,
  SimpleTableSubmitAction,
} from './types';
import {resolveSimpleTableLoadError, resolveSimpleTableOperationError} from './errorMessage';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {scopedPagePlaceholder} from '@simplepoint/shared/api/queryScope';
import type {Page} from '@simplepoint/shared/types/request';
import {usePageActive, usePageRetention} from '@simplepoint/shared/page/hooks';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {hasRecordIdentity} from './recordIdentity';
import {defaultCrudData} from './defaultCrudData';
import {projectedFormSchema} from './formSchema';
import {serverViolations, serverValidationMessage, type FieldViolation} from '../../shared/validation/server';
import {transportFilters} from '../Table/query';
import {reachableServerPage} from './pagination';
import {
  prepareFormSubmission,
  claimFormSubmission,
  startFormWrite,
  cancelFormPreparation,
  cancelFormValidation,
  finishFormSubmission,
  type FormSubmission,
} from './formSubmission';

const nsLoadedCache = new Set<string>();

const asRecord = (value: unknown): SimpleTableRecord =>
  value && typeof value === 'object' && !Array.isArray(value)
    ? (value as SimpleTableRecord)
    : {};

export type SimpleTableController<
  T = SimpleTableRecord,
  TEditing = T,
> = {
  t: ReturnType<typeof useI18n>['t'];
  status: {
    bootLoading: boolean;
    tableLoading: boolean;
    submitLoading: boolean;
    submitError?: string;
    submitViolations?: FieldViolation[];
    isSubmitting: () => boolean;
    deleteOpen: boolean;
    drawerSchemaLoading: boolean;
    hasSchemaError: boolean;
    hasPageError: boolean;
    showPageWarning: boolean;
    pageErrorMessage: string;
  };
  schema: {
    data: TableSchemaProps | undefined;
    formSchema: RJSFSchema | undefined;
    error: unknown;
    dictionariesError: unknown;
    retryDictionaries: () => Promise<unknown>;
    retry: () => Promise<unknown>;
  };
  table: {
    data: Page<T> | undefined;
    filters: Record<string, string>;
    sorter: string | string[] | undefined;
    onQueryChange: (filters: Record<string, string>, sort?: string | string[]) => void;
    buttons: TableButtonProps[];
    onChange: TableOnChange<T>;
    onFilterChange: (filters: Record<string, string>) => void;
    refresh: () => void;
    refreshDisabled: boolean;
    selectionResetKey: number;
  };
  drawer: {
    open: boolean;
    editingRecord: TEditing | null;
    setOpen: (open: boolean) => void;
    close: () => void;
    canClose: () => boolean;
  };
  deletion: {open: boolean; count: number; error?: string; confirm: () => Promise<void>; cancel: () => void};
  actions: {
    defaultEvents: Record<string, (selectedRowKeys: React.Key[], selectedRows: T[], props?: TableButtonProps) => void>;
    handleFormSubmit: (event: IChangeEvent) => Promise<void>;
    beginFormSubmit: () => boolean;
    handleFormError: () => void;
    clearFormViolations: () => void;
    retryPage: () => Promise<unknown>;
  };
};

export function useSimpleTableController<
  T = SimpleTableRecord,
  TFormData = SimpleTableFormData,
  TEditing = T,
>(props: SimpleTableProps<T, TFormData, TEditing>): SimpleTableController<T, TEditing> {
  const scope = useQueryScope();
  const schemaContext = JSON.stringify(props.schemaParams ?? null);
  const resourceKey = JSON.stringify([props.baseUrl, props.name, props.queryContext ?? '', schemaContext]);
  const session = JSON.stringify([scope, resourceKey]);
  const {t, ensure, locale, ready} = useI18n();
  const {message} = App.useApp();
  const operation = useOperationScope(resourceKey);
  const active = usePageActive(), activity = useRef(active); activity.current = active;
  const [i18nReady, setI18nReady] = useState(false);
  const [page, setPage] = useState<number>(1);
  const [size, setSize] = useState<number>(DEFAULT_TABLE_PAGE_SIZE);
  const [filters, setFilters] = useState<Record<string, string>>(props.initialFilters ?? {});
  const [sort, setSort] = useState<string | string[] | undefined>(undefined);
  const [tenantId, setTenantId] = useState<string>(() => getStoredTenantId() ?? '');
  const [roleId, setRoleId] = useState<string>(() => getStoredRoleId(getStoredTenantId()) ?? '');
  const [contextId, setContextId] = useState<string>(() => getStoredContextId(getStoredTenantId(), getStoredRoleId(getStoredTenantId())) ?? '');
  const [innerDrawerOpen, setInnerDrawerOpen] = useState(false);
  const [innerEditing, setInnerEditing] = useState<TEditing | null>(null);
  const [submitLoading, setSubmitLoading] = useState(false);
  const [submitError, setSubmitError] = useState<string>();
  const [submitViolations, setSubmitViolations] = useState<FieldViolation[]>();
  const [selectionResetKey, setSelectionResetKey] = useState(0);
  useEffect(() => {setSubmitError(undefined); setSubmitViolations(undefined);}, [props.drawerOpen, innerDrawerOpen]);
  const [deletion, setDeletion] = useState<{
    keys: React.Key[];
    rows: T[];
    scope: string;
    error?: string;
  }>();
  const confirmingDelete = !!deletion && deletion.scope === session;
  const submissionLock = useRef(false);
  const readAccess = useRef({blocked: false, epoch: 0});
  const formSubmission = useRef<FormSubmission<{action: SimpleTableSubmitAction; editingRecord: TEditing | null}> | undefined>(undefined);
  useLayoutEffect(() => {
    if (active && operation.selected) return;
    const pending = cancelFormPreparation(formSubmission, session); if (!pending) return;
    operation.finish(pending.request);
    if (operation.current()) {submissionLock.current = false; setSubmitLoading(false);}
  }, [active, operation.selected, session, operation.finish, operation.current]);
  const previousScope = useRef(session);
  useLayoutEffect(() => {
    const next = session; if (previousScope.current === next) return;
    previousScope.current = next; submissionLock.current = false; formSubmission.current = undefined;
    setDeletion(undefined); setSubmitLoading(false); setSubmitError(undefined); setSubmitViolations(undefined);
    setSelectionResetKey(previous => previous + 1);
    setInnerDrawerOpen(false); setInnerEditing(null); setPage(1); setFilters(props.initialFilters ?? {}); setSort(undefined);
    props.onDrawerOpenChange?.(false); props.onEditingRecordChange?.(null);
  }, [session]);

  const submitRefreshTargets = useMemo<Required<SimpleTableRefreshTargets>>(
    () => ({
      page: props.submitRefreshTargets?.page ?? true,
      schema: props.submitRefreshTargets?.schema ?? true,
    }),
    [props.submitRefreshTargets],
  );

  const deleteRefreshTargets = useMemo<Required<SimpleTableRefreshTargets>>(
    () => ({
      page: props.deleteRefreshTargets?.page ?? true,
      schema: props.deleteRefreshTargets?.schema ?? true,
    }),
    [props.deleteRefreshTargets],
  );

  useEffect(() => {
    const ns = Array.isArray(props.i18nNamespaces) ? props.i18nNamespaces : [];
    const merged = Array.from(new Set(['table', ...ns])).sort();
    const cacheKey = `${locale}::${merged.join(',')}`;
    if (nsLoadedCache.has(cacheKey)) {
      setI18nReady(true);
      return;
    }
    let cancelled = false;
    void (async () => {
      try {
        await ensure(merged);
      } finally {
        if (!cancelled) {
          nsLoadedCache.add(cacheKey);
          setI18nReady(true);
        }
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [props.i18nNamespaces, ensure, locale]);

  const {
    data: rawSchemaData,
    isLoading: schemaLoading,
    error: schemaError,
    refetch: refetchSchema,
    dictionariesLoading,
    dictionariesError,
    retryDictionaries,
  } = useSchema(props.baseUrl, {staleTime: props.schemaStaleTime}, props.schemaParams);

  const schemaData = useMemo<TableSchemaProps | undefined>(() => rawSchemaData && props.schemaTransform
    ? {...rawSchemaData, schema: props.schemaTransform(rawSchemaData.schema) as TableSchema}
    : rawSchemaData,
  [rawSchemaData, props.schemaTransform]);

  const drawerOpen = props.drawerOpen ?? innerDrawerOpen;
  const interactionLocked = drawerOpen || operation.busy || submitLoading || confirmingDelete;
  useLayoutEffect(() => {props.onInteractionLockChange?.(interactionLocked);}, [props.onInteractionLockChange, interactionLocked]);
  // Custom routes remain protected unless their owner explicitly opts in.
  usePageRetention(props.allowTabEviction === true && !interactionLocked, interactionLocked);
  const updateDrawerOpen = (open: boolean) => {
    props.onDrawerOpenChange?.(open);
    if (props.drawerOpen === undefined) setInnerDrawerOpen(open);
  };
  const canCloseDrawer = () => !props.formCloseDisabled && operation.current() && operation.isSelected() && !operation.isBusy();
  const setDrawerOpen = (open: boolean) => {
    if (operation.current() && operation.isSelected() && !operation.isBusy() && (open || !props.formCloseDisabled)) updateDrawerOpen(open);
  };

  const editingRecord = (props.editingRecord ?? innerEditing) as TEditing | null;
  const setEditingRecord = (rec: TEditing | null) => {
    props.onEditingRecordChange?.(rec);
    if (props.editingRecord === undefined) setInnerEditing(rec);
  };

  const fetchPage = ({signal}: QueryFunctionContext) =>
    props.loadPage
      ? props.loadPage({page: page - 1, size, filters: transportFilters(filters), sort, signal})
      : get<Page<T>>(props.baseUrl, {
          page: page - 1,
          size,
          ...transportFilters(filters),
          ...(sort ? {sort} : {}),
        }, {signal});

  const {data: pageData, isLoading: pageLoading, isFetching: pageFetching, error: pageError, refetch: refetchPage} = useOwnedData<Page<T>>(
    [props.baseUrl, props.name, props.queryContext ?? '', schemaContext, tenantId, roleId, contextId, page, size, filters, sort],
    fetchPage,
    {
      placeholderData: scopedPagePlaceholder<Page<T>>(scope, [props.baseUrl, props.name, props.queryContext ?? '', schemaContext]),
      retry: (count, error) => !(isHttpError(error) && error.status >= 400 && error.status < 500)
        && !(isHttpError(error) && error.status === 500) && count < 1,
    },
  );

  const accessError = [schemaError, pageError].find(error => isHttpError(error) && [401, 403, 404].includes(error.status));
  readAccess.current.blocked = !!accessError;
  const denialHandler = useRef(props.onReadAccessDenied); denialHandler.current = props.onReadAccessDenied;
  useLayoutEffect(() => {
    if (!accessError) return;
    readAccess.current.epoch++;
    // Permission loss closes even retained editors. A transient transport failure preserves drafts.
    updateDrawerOpen(false); setEditingRecord(null); setDeletion(undefined);
    setSelectionResetKey(previous => previous + 1);
    denialHandler.current?.(accessError);
  }, [accessError]);

  useEffect(() => {
    const handleTenantChange = (event: Event) => {
      const nextTenantId = (event as CustomEvent<string | undefined>).detail ?? getStoredTenantId() ?? '';
      const nextRoleId = getStoredRoleId(nextTenantId) ?? '';
      setTenantId(nextTenantId);
      setRoleId(nextRoleId);
      setContextId(getStoredContextId(nextTenantId, nextRoleId) ?? '');
    };

    const handleRoleChange = (event: Event) => {
      const detail = (event as CustomEvent<{tenantId?: string; roleId?: string}>).detail;
      const nextTenantId = detail?.tenantId ?? tenantId;
      if ((nextTenantId ?? '') !== tenantId) {
        return;
      }
      const nextRoleId = detail?.roleId ?? getStoredRoleId(nextTenantId) ?? '';
      setRoleId(nextRoleId);
      setContextId(getStoredContextId(nextTenantId, nextRoleId) ?? '');
    };

    const handleContextChange = (event: Event) => {
      const detail = (event as CustomEvent<{tenantId?: string; roleId?: string; contextId?: string}>).detail;
      if (detail && typeof detail === 'object') {
        if ((detail.tenantId ?? '') !== tenantId) {
          return;
        }
        if ((detail.roleId ?? '') !== roleId) {
          return;
        }
        setContextId(detail.contextId ?? '');
        return;
      }
      setContextId(getStoredContextId(tenantId, roleId) ?? '');
    };

    window.addEventListener('sp-set-tenant', handleTenantChange as EventListener);
    window.addEventListener('sp-set-role', handleRoleChange as EventListener);
    window.addEventListener('sp-set-context-id', handleContextChange as EventListener);

    return () => {
      window.removeEventListener('sp-set-tenant', handleTenantChange as EventListener);
      window.removeEventListener('sp-set-role', handleRoleChange as EventListener);
      window.removeEventListener('sp-set-context-id', handleContextChange as EventListener);
    };
  }, [tenantId, roleId]);

  useEffect(() => {
    setPage(1);
  }, [tenantId, roleId, contextId]);

  const bootLoading = !ready || !i18nReady || (schemaLoading && !schemaData) || (!pageData && pageLoading && !pageError);
  useEffect(() => {
    if (pageFetching || pageError) return;
    const reachable = reachableServerPage(page, pageData?.page);
    if (reachable !== page) setPage(reachable);
  }, [page, pageData, pageFetching, pageError]);
  const tableLoading = !bootLoading && pageFetching;
  const drawerSchemaLoading = drawerOpen && ((schemaLoading && !schemaData) || dictionariesLoading);
  const hasSchemaError = !bootLoading && !!schemaError;
  const hasPageError = !bootLoading && !schemaError && !!pageError && (!pageData || !!accessError);
  const showPageWarning = !bootLoading && !schemaError && !!pageError && !!pageData && !accessError;

  const refreshTargets = async (targets: Required<SimpleTableRefreshTargets>) => {
    const tasks: Array<Promise<unknown>> = [];
    if (targets.page) {
      tasks.push(refetchPage());
    }
    if (targets.schema) {
      tasks.push(refetchSchema());
    }
    if (tasks.length === 0) {
      return;
    }
    await Promise.allSettled(tasks);
  };

  const handleTableChange: TableOnChange<T> = (
    pagination: TablePaginationConfig,
    _tableFilters: Record<string, FilterValue | null>,
    sorter: SorterResult<T> | SorterResult<T>[],
    extra: TableChangeExtra<T>,
  ) => {
    setPage(extra?.action === 'sort' ? 1 : pagination?.current ?? 1);
    setSize(pagination?.pageSize ?? size);
    if (extra?.action === 'paginate') return;
    const list = (Array.isArray(sorter) ? sorter : [sorter]).filter(
      (s): s is SorterResult<T> & {field: NonNullable<SorterResult<T>['field']>; order: NonNullable<SorterResult<T>['order']>} =>
        Boolean(s?.field && s?.order),
    );
    if (list.length > 3) {message.warning(t('table.query.maxSort', '最多支持三个排序字段')); return;}
    const sorts = list.map(s => `${Array.isArray(s.field) ? s.field.join('.') : String(s.field)},${s.order === 'ascend' ? 'asc' : 'desc'}`);
    setSort(sorts.length > 1 ? sorts : sorts[0]);
  };

  const handleFilterChange = useCallback((nextFilters: Record<string, string>) => {
    setFilters(nextFilters);
    setPage(1);
  }, []);
  const refreshPage = useCallback(() => {void refetchPage();}, [refetchPage]);

  const handleAdd = () => {
    const button = schemaData?.buttons?.find((item: TableButtonProps) => item.key === 'add');
    if (!button || schemaError || readAccess.current.blocked || !operation.current() || !operation.isSelected() || operation.isBusy() || drawerOpen || confirmingDelete || (props.isButtonVisible?.(button, []) === false || props.isButtonDisabled?.(button, [], []))) return;
    props.onInteractionLockChange?.(true);
    setEditingRecord(null);
    setDrawerOpen(true);
  };

  const handleEdit = async (_keys: React.Key[], rows: T[]) => {
    const button = schemaData?.buttons?.find((item: TableButtonProps) => item.key === 'edit');
    if (!button || schemaError || readAccess.current.blocked || !operation.current() || !operation.isSelected() || operation.isBusy() || drawerOpen || confirmingDelete
      || rows?.length !== 1 || !hasRecordIdentity(rows[0]) || (props.isButtonVisible?.(button, rows) === false || props.isButtonDisabled?.(button, _keys, rows))) return;
    props.onInteractionLockChange?.(true);
    if (!props.loadEditingRecord) {
      setEditingRecord(rows[0] as unknown as TEditing); setDrawerOpen(true); return;
    }
    const request = operation.beginRead();
    if (!request) {props.onInteractionLockChange?.(false); return;}
    let opened = false;
    const accessEpoch = readAccess.current.epoch;
    try {
      const record = await props.loadEditingRecord(rows[0], request.signal);
      if (!operation.current(request.signal) || !operation.isSelected() || readAccess.current.blocked || readAccess.current.epoch !== accessEpoch) return;
      if (!hasRecordIdentity(record) || (record as {id?: unknown}).id !== (rows[0] as {id?: unknown}).id) throw new Error('Editing record identity changed');
      // This request owns the operation lock; the user-action guard would reject its completion.
      setEditingRecord(record as unknown as TEditing); updateDrawerOpen(true); opened = true;
    } catch (error) {
      if (operation.current(request.signal)) message.error(resolveApiErrorMessage(error, t('table.loadFail', '加载失败')));
      props.onInteractionLockChange?.(false);
    } finally {operation.finish(request); if (!opened) props.onInteractionLockChange?.(false);}
  };

  const handleDelete = (keys: React.Key[], rows: T[]) => {
    const button = schemaData?.buttons?.find((item: TableButtonProps) => item.key === 'delete' || item.key === 'del');
    if (!button || schemaError || readAccess.current.blocked || !operation.current() || !operation.isSelected() || operation.isBusy() || drawerOpen || confirmingDelete
      || !keys.length || rows?.length !== keys.length || rows.some(row => !hasRecordIdentity(row))
      || (props.isButtonVisible?.(button, rows) === false || props.isButtonDisabled?.(button, keys, rows))) return;
    props.onInteractionLockChange?.(true);
    setDeletion({keys: [...keys], rows: [...rows], scope: session});
  };

  const confirmDelete = async () => {
    if (!deletion || !confirmingDelete || submissionLock.current || schemaError || readAccess.current.blocked
      || !schemaData?.buttons?.some((button: TableButtonProps) => button.key === 'delete' || button.key === 'del')) return;
    const button = schemaData.buttons.find((item: TableButtonProps) => item.key === 'delete' || item.key === 'del');
    if (!button || props.isButtonVisible?.(button, deletion.rows) === false) return;
    const request = operation.begin(); if (!request) return;
    submissionLock.current = true; setSubmitLoading(true); setDeletion({...deletion, error: undefined});
    try {
      if (props.deleteRows) {
        await props.deleteRows(deletion.rows, request.signal);
      } else {
        await del(props.baseUrl, deletion.keys.map(String), {
          signal: request.signal,
          notifyOnError: false,
        });
      }
      if (!operation.current(request.signal)) return;
      setDeletion(undefined);
      setSelectionResetKey(previous => previous + 1);
      if (operation.isSelected()) message.success(t('table.deleteSuccess', '删除成功'));
      await refreshTargets(deleteRefreshTargets);
    } catch (error) {
      if (!operation.current(request.signal)) return;
      const detail = resolveSimpleTableOperationError(error, 'delete', props.errorMessageResolver, () => resolveApiErrorMessage(error, ''));
      setDeletion({...deletion, error: t('table.deleteFail', '删除失败: {msg}', {msg: detail})});
    } finally {
      if (operation.current()) submissionLock.current = false;
      operation.finish(request);
      if (operation.current()) setSubmitLoading(false);
    }
  };

  const beginFormSubmit = () => {
    if (!drawerOpen || readAccess.current.blocked || !activity.current || !operation.current() || !operation.isSelected() || submissionLock.current || operation.isBusy()) return false;
    const action: SimpleTableSubmitAction = editingRecord ? 'edit' : 'add';
    const button = schemaData?.buttons?.find((item: TableButtonProps) => item.key === action);
    if (schemaError || confirmingDelete || !button || props.isButtonVisible?.(button, editingRecord ? [editingRecord as unknown as T] : []) === false) {
      setSubmitError(t('table.actionUnavailable', '此操作暂不可用，请刷新页面后重试')); return false;
    }
    const request = operation.begin(); if (!request) return false;
    if (!prepareFormSubmission(formSubmission, session, request, {action, editingRecord: editingRecord ? {...editingRecord} : null})) {
      operation.finish(request); return false;
    }
    submissionLock.current = true;
    setSubmitLoading(true); setSubmitError(undefined); setSubmitViolations(undefined); return true;
  };
  const handleFormError = () => {
    const pending = cancelFormValidation(formSubmission, session); if (!pending) return;
    operation.finish(pending.request);
    if (operation.current()) {submissionLock.current = false; setSubmitLoading(false);}
  };
  const handleFormSubmit = async ({formData}: IChangeEvent) => {
    // Only the callback belonging to an accepted pre-validation intent can write.
    const submission = claimFormSubmission(formSubmission, session); if (!submission) return;
    const {request, target: {action, editingRecord: capturedEditing}} = submission;
    const accessEpoch = readAccess.current.epoch;
    try {
      if (!operation.current(request.signal) || readAccess.current.blocked) return;
      const typedFormData = (formData ?? {}) as TFormData;
      const beforeSubmitContext: SimpleTableBeforeSubmitContext<TFormData, TEditing> = {
        action,
        formData: typedFormData,
        currentEditing: capturedEditing,
        baseUrl: props.baseUrl,
        signal: request.signal,
      };
      const normalizedFormData = props.beforeSubmit
        ? await props.beforeSubmit(beforeSubmitContext)
        : typedFormData;
      let submittedData: TFormData = (normalizedFormData ?? typedFormData) as TFormData;
      if (!operation.current(request.signal) || readAccess.current.blocked || readAccess.current.epoch !== accessEpoch
        || !operation.isSelected() || !activity.current || !startFormWrite(formSubmission, submission)) return;

      let result: unknown;
      if (props.onSubmit) {
        result = await props.onSubmit(
          action,
          submittedData,
          capturedEditing as TEditing,
          beforeSubmitContext,
        );
      } else if (action === 'edit') {
        const mergedRecord = defaultCrudData(
          schemaData?.schema,
          {...asRecord(capturedEditing), ...asRecord(submittedData)},
          capturedEditing ? asRecord(capturedEditing) : null,
        ) as TFormData;
        submittedData = props.defaultSubmitDataTransform
          ? props.defaultSubmitDataTransform(mergedRecord, beforeSubmitContext)
          : mergedRecord;
        if (!operation.current(request.signal) || !operation.isSelected() || !activity.current) return;
        result = await put(props.baseUrl, submittedData, {signal: request.signal, notifyOnError: false});
        if (operation.current(request.signal) && operation.isSelected()) message.success(t('table.editSuccess', '修改成功'));
      } else {
        const filteredRecord = defaultCrudData(schemaData?.schema, asRecord(submittedData)) as TFormData;
        submittedData = props.defaultSubmitDataTransform
          ? props.defaultSubmitDataTransform(filteredRecord, beforeSubmitContext)
          : filteredRecord;
        if (!operation.current(request.signal) || !operation.isSelected() || !activity.current) return;
        result = await post(props.baseUrl, submittedData, {signal: request.signal, notifyOnError: false});
        if (operation.current(request.signal) && operation.isSelected()) message.success(t('table.addSuccess', '新增成功'));
      }
      if (!operation.current(request.signal)) return;

      const afterSubmitContext: SimpleTableAfterSubmitContext<TFormData, TEditing> = {
        ...beforeSubmitContext,
        submittedData,
        result,
      };
      if (props.afterSubmit) {
        try {
          await props.afterSubmit(afterSubmitContext);
        } catch (afterSubmitError) {
          console.warn('[SimpleTable] afterSubmit hook failed:', afterSubmitError);
        }
      }

      if (!operation.current(request.signal)) return;

      updateDrawerOpen(false);
      setEditingRecord(null);
      await refreshTargets(submitRefreshTargets);
    } catch (error: unknown) {
      if (!operation.current(request.signal)) return;
      if (isHttpError(error) && error.status === 401) {
        return;
      }
      const detail = resolveSimpleTableOperationError(
        error,
        action,
        props.errorMessageResolver,
        () => resolveApiErrorMessage(error, ''),
      );
      setSubmitError(detail);
      const errorData = error && typeof error === 'object' && 'data' in error
        ? (error as {data?: unknown}).data
        : undefined;
      setSubmitViolations(serverViolations(errorData));
      if (operation.isSelected()) message.error(t('table.actionFail', '操作失败: {msg}', {msg: detail}));
    } finally {
      const released = finishFormSubmission(formSubmission, submission);
      if (released && operation.current()) submissionLock.current = false;
      operation.finish(request);
      if (released && operation.current()) setSubmitLoading(false);
    }
  };

  const mergedButtons: TableButtonProps[] = useMemo(() => {
    const arr = [...(schemaData?.buttons ?? []), ...(props.customButtons ?? [])];
    return arr.sort((a, b) => {
      const s1 = typeof a.sort === 'number' ? a.sort : Infinity;
      const s2 = typeof b.sort === 'number' ? b.sort : Infinity;
      return s1 - s2;
    });
  }, [schemaData?.buttons, props.customButtons]);

  const formSchema = useMemo<RJSFSchema | undefined>(() => {
    if (!schemaData?.schema) {
      return undefined;
    }
    const transformed = props.formSchemaTransform
      ? props.formSchemaTransform(schemaData.schema, editingRecord)
      : schemaData.schema;
    return sortSchemaProperties(projectedFormSchema(schemaData.schema, transformed));
  }, [schemaData?.schema, props.formSchemaTransform, editingRecord]);

  return {
    t,
    status: {
      bootLoading,
      tableLoading,
      submitLoading,
      submitError: submitViolations ? serverValidationMessage({code: 'VALIDATION_FAILED', fieldErrors: submitViolations}, t) : submitError,
      submitViolations,
      isSubmitting: operation.isBusy,
      deleteOpen: confirmingDelete,
      drawerSchemaLoading,
      hasSchemaError,
      hasPageError,
      showPageWarning,
      pageErrorMessage: resolveSimpleTableLoadError(pageError, t('table.pageLoadFail', '列表数据加载失败，请稍后重试。')),
    },
    schema: {
      data: schemaData,
      formSchema,
      error: schemaError,
      dictionariesError,
      retryDictionaries,
      retry: refetchSchema,
    },
    table: {
      data: accessError ? undefined : pageData,
      filters,
      sorter: sort,
      onQueryChange: (nextFilters, nextSort) => {setFilters(nextFilters); setSort(nextSort); setPage(1);},
      buttons: mergedButtons,
      onChange: handleTableChange,
      onFilterChange: handleFilterChange,
      refresh: refreshPage,
      refreshDisabled: submitLoading,
      selectionResetKey,
    },
    drawer: {
      open: drawerOpen,
      editingRecord,
      setOpen: setDrawerOpen,
      close: () => setDrawerOpen(false),
      canClose: canCloseDrawer,
    },
    deletion: {
      open: confirmingDelete,
      count: deletion?.keys.length ?? 0,
      error: deletion?.error,
      confirm: confirmDelete,
      cancel: () => {if (!operation.isBusy()) setDeletion(undefined);},
    },
    actions: {
      defaultEvents: {
        add: handleAdd,
        edit: (keys, rows) => {
          void handleEdit(keys, rows);
        },
        delete: handleDelete,
        del: handleDelete,
      },
      handleFormSubmit,
      beginFormSubmit,
      handleFormError,
      clearFormViolations: () => setSubmitViolations(undefined),
      retryPage: refetchPage,
    },
  };
}
