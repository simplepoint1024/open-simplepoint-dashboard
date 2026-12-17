import type {ColumnsType, DataTableQuery, QuerySchema, TableQueryState} from '@simplepoint/components/DataTable';
import {transportFilters} from '@simplepoint/components/Table/query';
import type {QueryParams} from '@simplepoint/shared/api/client';
import {get, usePage} from '@simplepoint/shared/api/methods';
import {useSchema} from '@simplepoint/shared/hooks/useSchema';
import {DEFAULT_TABLE_PAGE_SIZE} from '@simplepoint/shared/types/pagination';
import {normalizePage, type RawPage, toPagination} from '@simplepoint/shared/types/request';
import {useCallback, useEffect, useMemo, useState} from 'react';
import {type EnumOption, enrichQuerySchemaEnums} from './invoiceSchema';

/**
 * Scoped remote table list hook for invoice endpoints that accept a fixed server scope
 * parameter (for example Wallet `MINE | SHARED | ALL`) alongside the platform `/schema`
 * and `/page` contract. Never filters or re-sorts a loaded page on the client.
 */
export function useScopedInvoiceList<T extends object>(
  endpoint: string,
  active: boolean,
  extraParams: QueryParams,
  enumOptions?: Record<string, readonly EnumOption[]>,
) {
  const extraKey = JSON.stringify(extraParams);
  const schemaResult = useSchema(endpoint, {enabled: active, retry: false});
  const rawSchema = schemaResult.data?.schema?.['x-query']
    ? (schemaResult.data.schema as unknown as QuerySchema)
    : undefined;
  const schema = useMemo(
    () => (enumOptions ? enrichQuerySchemaEnums(rawSchema, enumOptions) : rawSchema),
    [rawSchema, enumOptions],
  );

  const [state, setState] = useState<TableQueryState>({filters: {}});
  const [pagination, setPagination] = useState({page: 0, size: DEFAULT_TABLE_PAGE_SIZE});

  useEffect(() => {
    setPagination((prev) => (prev.page === 0 ? prev : {...prev, page: 0}));
  }, [extraKey]);

  const result = usePage<T>(
    [endpoint, extraKey, state, pagination],
    async ({signal}) => {
      const response = normalizePage(
        await get<RawPage<T>>(
          endpoint,
          {
            ...extraParams,
            ...transportFilters(state.filters),
            ...pagination,
            ...(state.sort ? {sort: state.sort} : {}),
          },
          {signal},
        ),
      );
      return response;
    },
    {enabled: active && Boolean(rawSchema), retry: false},
  );

  useEffect(() => {
    if (result.data && pagination.page > 0 && result.data.page.totalElements <= pagination.page * pagination.size) {
      setPagination((previous) => ({
        ...previous,
        page: Math.max(0, result.data!.page.totalPages - 1),
      }));
    }
  }, [result.data, pagination]);

  const page =
    result.data ??
    normalizePage<T>({
      content: [],
      totalElements: 0,
      number: pagination.page,
      size: pagination.size,
    });

  const refresh = useCallback(async () => {
    if (active) await result.refetch();
  }, [active, result.refetch]);

  const invalidSchema = Boolean(schemaResult.data) && !rawSchema;
  const error = schemaResult.error ?? result.error ?? (invalidSchema ? new Error('查询配置不完整') : undefined);

  const reset = useCallback(() => {
    setState({filters: {}});
    setPagination((previous) => ({...previous, page: 0}));
  }, []);

  const retry = useCallback(() => {
    void (schemaResult.error || invalidSchema ? schemaResult.refetch() : result.refetch());
  }, [schemaResult, invalidSchema, result]);

  const onQueryChange = useCallback((next: TableQueryState) => {
    setState(next);
    setPagination((previous) => ({...previous, page: 0}));
  }, []);

  const query = useMemo<DataTableQuery | undefined>(
    () =>
      schema
        ? {
            mode: 'remote',
            schema,
            state,
            contextKey: extraKey,
            onChange: onQueryChange,
          }
        : undefined,
    [schema, state, extraKey, onQueryChange],
  );

  const columns = useCallback(
    (definitions: ColumnsType<T>): ColumnsType<T> =>
      !schema
        ? []
        : definitions.filter(
            (column) =>
              !('dataIndex' in column) || !column.dataIndex || Boolean(schema.properties[String(column.dataIndex)]),
          ),
    [schema],
  );

  const tablePagination = useMemo(
    () => ({
      ...toPagination(page),
      current: pagination.page + 1,
      pageSize: pagination.size,
      showSizeChanger: true,
      onChange: (number: number, size: number) => setPagination({page: number - 1, size}),
    }),
    [page, pagination.page, pagination.size],
  );

  return {
    page,
    schema,
    query,
    dataSource: error ? [] : page.content,
    loading: result.isFetching || schemaResult.isFetching,
    pagination: tablePagination,
    error,
    retry,
    reset,
    refresh,
    columns,
  };
}
