import {useCallback, useEffect, useMemo, useState} from 'react';
import {App, Button, Tag, Tooltip} from 'antd';
import type {ColumnType, ColumnsType, TableProps} from 'antd/es/table';
import {ClearOutlined, FilterFilled, FilterOutlined} from '@simplepoint/shared/types/icon';
import {get} from '@simplepoint/shared/api/methods';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import ColumnFilter from '../Table/ColumnFilter';
import QueryTools from '../Table/QueryTools';
import {encodeDocument, filterNode, nullOps, validateView} from '../Table/query';
import {
  normalizeOptionValue,
  resolveDictionaryCode,
  resolveDictionaryOptions,
  type SchemaPropertyDef,
} from '../Table/schemaProperties';
import ReferenceLabel from '../ReferenceLabel';
import {referenceLabelFor} from '../ReferenceLabel/model';
import {compileLocalQuery, localQuerySchema, type LocalFields, type QuerySchema, type TableQueryState} from './localQuery';

type DictionaryOptionVo = {label?: string; value?: string};

export type DataTableQuery = {
  mode: 'local';
  /** Complete supplied data or an explicitly bounded result snapshot, never a server page. */
  scope: 'complete' | 'result';
  fields: LocalFields;
  contextKey?: string;
} | {
  mode: 'remote';
  schema: QuerySchema;
  state: TableQueryState;
  onChange: (state: TableQueryState) => void;
  contextKey?: string;
};

const empty: TableQueryState = {filters: {}};

/** Shared query UI, with explicit local/remote ownership to prevent filtering only a server page. */
export function useTableQuery<T extends object>(query: DataTableQuery | undefined,
  sourceColumns: ColumnsType<T>, data: readonly T[], storageKey: string, allColumns = sourceColumns) {
  const scope = useQueryScope();
  const {t, locale} = useI18n();
  const {message} = App.useApp();
  const [local, setLocal] = useState<{key: string; state: TableQueryState; page: number; size?: number}>({key: '', state: empty, page: 1});
  const [remoteDictionaryOptions, setRemoteDictionaryOptions] = useState<Record<string, Array<{value: string; label: string}>>>({});
  const resolveLabel = useCallback((raw: unknown): string => {
    const text = normalizeOptionValue(raw);
    return text.startsWith('i18n:') ? t(text.slice(5), text.slice(5)) : text;
  }, [t]);
  const schema = useMemo(() => {
    if (query?.mode !== 'local') return query?.schema;
    const localSchema = localQuerySchema(query.fields);
    for (const [name, field] of Object.entries(query.fields)) {
      const column = allColumns.find(col => !('children' in col)
        && String(col.key ?? (Array.isArray(col.dataIndex) ? col.dataIndex.join('.') : col.dataIndex)) === (field.columnKey ?? name));
      if (!field.label && typeof column?.title === 'string') localSchema.properties[name].title = column.title;
    }
    return localSchema;
  }, [query, allColumns]);

  const unhydratedDictCodes = useMemo(() => {
    if (query?.mode !== 'remote' || !schema?.properties) return [] as string[];
    const codes = new Set<string>();
    for (const prop of Object.values(schema.properties)) {
      const def = prop as SchemaPropertyDef | undefined;
      if (resolveDictionaryOptions(def).length > 0) continue;
      const code = resolveDictionaryCode(def);
      if (code) codes.add(code);
    }
    return [...codes].sort();
  }, [query?.mode, schema]);

  const dictFetchSignature = `${locale}|${JSON.stringify(scope)}|${unhydratedDictCodes.join(',')}`;
  useEffect(() => {
    if (!unhydratedDictCodes.length) return;
    const controller = new AbortController();
    void Promise.all(
      unhydratedDictCodes.map(async code => {
        try {
          const rows = await get<DictionaryOptionVo[]>('/common/platform/dictionaries/options', {dictionaryCode: code}, {
            signal: controller.signal,
            notifyOnError: false,
          });
          if (!Array.isArray(rows) || rows.length === 0) return [code, []] as const;
          return [
            code,
            rows
              .filter(item => item && item.value != null)
              .map(item => ({value: String(item.value), label: item.label ?? String(item.value)})),
          ] as const;
        } catch {
          return [code, []] as const;
        }
      }),
    ).then(entries => {
      if (controller.signal.aborted) return;
      setRemoteDictionaryOptions(prev => {
        let changed = false;
        const next = {...prev};
        for (const [code, opts] of entries) {
          if (opts.length > 0) {
            next[code] = [...opts];
            changed = true;
          }
        }
        return changed ? next : prev;
      });
    });
    return () => controller.abort();
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [dictFetchSignature]);

  const effectiveSchema = useMemo(() => {
    if (!schema || !Object.keys(remoteDictionaryOptions).length) return schema;
    let changed = false;
    const nextProperties: QuerySchema['properties'] = {...schema.properties};
    for (const [key, prop] of Object.entries(schema.properties)) {
      const def = prop as SchemaPropertyDef | undefined;
      if (resolveDictionaryOptions(def).length > 0) continue;
      const code = resolveDictionaryCode(def);
      const loaded = code ? remoteDictionaryOptions[code] : undefined;
      if (loaded?.length) {
        nextProperties[key] = {
          ...prop,
          oneOf: loaded.map(opt => ({const: opt.value, title: opt.label})),
        };
        changed = true;
      }
    }
    return changed ? {...schema, properties: nextProperties} : schema;
  }, [schema, remoteDictionaryOptions]);

  const definitionKey = JSON.stringify(query?.mode === 'local' ? Object.fromEntries(Object.entries(query.fields)
    .sort(([a], [b]) => a.localeCompare(b)).map(([name, {label: _label, ...definition}]) => [name, definition])) : effectiveSchema?.['x-query']);
  const stateKey = JSON.stringify([scope, storageKey, query?.contextKey, definitionKey]);
  const current = query?.mode === 'remote' ? query.state : local.key === stateKey ? local.state : empty;
  const page = local.key === stateKey ? local.page : 1;
  const fields = query?.mode === 'local' ? query.fields : undefined;
  const contract = effectiveSchema?.['x-query'];
  const apply = useCallback((filters: Record<string, string>, sort?: string | string[]) => {
    if (!contract || !query) return;
    const state = {filters, sort};
    try {
      validateView({name: 'current', ...state}, contract);
      // Typed values (dates, bounds, decimals) are checked before accepting local state.
      if (query.mode === 'local') compileLocalQuery(query.fields, state);
      if (query.mode === 'remote') query.onChange(state);
      else setLocal(previous => ({key: stateKey, state, page: 1, size: previous.key === stateKey ? previous.size : undefined}));
    } catch (error) {void message.error((error as Error).message);}
  }, [contract, query, stateKey, message]);
  const result = useMemo(() => {
    if (!fields) return {rows: data, error: undefined};
    try {
      const compiled = compileLocalQuery(fields, current);
      const hasFilters = Object.keys(current.filters).length > 0;
      const hasSort = Array.isArray(current.sort) ? current.sort.length > 0 : Boolean(current.sort);
      const rows = hasFilters ? data.filter(compiled.matches) : data;
      return {rows: hasSort ? [...rows].sort(compiled.compare) : rows, error: undefined};
    } catch (error) {
      // Do not silently show unfiltered data when an old view becomes incompatible.
      return {rows: [], error: (error as Error).message};
    }
  }, [data, fields, current]);
  const sorts = useMemo(() => current.sort ? Array.isArray(current.sort) ? current.sort : [current.sort] : [], [current.sort]);
  const columns = useMemo<ColumnsType<T>>(() => {
    if (!contract) return sourceColumns;
    const decorate = (definitions: ColumnsType<T>): ColumnsType<T> => definitions.map(column => {
      if ('children' in column) return {...column, children: decorate(column.children)};
      const key = String(column.key ?? (Array.isArray(column.dataIndex) ? column.dataIndex.join('.') : column.dataIndex));
      const alias = fields ? Object.keys(fields).find(field => (fields[field].columnKey ?? field) === key) : key;
      const property = alias ? effectiveSchema?.properties[alias] : undefined;
      const propDef = property as SchemaPropertyDef | undefined;
      const referenceLabelsKey = typeof propDef?.['x-reference-labels'] === 'string'
        ? propDef['x-reference-labels']
        : undefined;
      const resolvedOptions = resolveDictionaryOptions(propDef, resolveLabel);
      const optionMap = resolvedOptions.length > 0
        ? new Map(resolvedOptions.map(opt => [opt.value, opt.label]))
        : undefined;
      const defaultRender: ColumnType<T>['render'] | undefined = column.render
        ? column.render
        : referenceLabelsKey && alias
          ? (value, record) => <ReferenceLabel value={value} projection={referenceLabelFor(record, referenceLabelsKey, alias)} />
          : optionMap
            ? (value: unknown) => {
                if (value == null || value === '') return '—';
                if (Array.isArray(value)) {
                  return value.map(item => {
                    const normalized = normalizeOptionValue(item);
                    return (
                      <Tag key={normalized} style={{marginInlineEnd: 4}}>
                        {optionMap.get(normalized) ?? normalized}
                      </Tag>
                    );
                  });
                }
                const normalized = normalizeOptionValue(value);
                return optionMap.get(normalized) ?? normalized;
              }
            : undefined;
      const capability = alias ? contract.fields[alias] : undefined;
      if (!alias || !capability) {
        return {
          ...column,
          ...(defaultRender ? {render: defaultRender} : {}),
          sorter: undefined,
          filterDropdown: undefined,
          filters: undefined,
          onFilter: undefined,
        };
      }
      const node = current.filters[alias] ? filterNode(alias, current.filters[alias]) : undefined;
      const sortIndex = sorts.findIndex(s => s.split(',')[0] === alias);
      const direction = sorts[sortIndex]?.split(',')[1];
      const scalarType = Array.isArray(property?.type) ? property.type.find((value: string) => value !== 'null') : property?.type;
      const type = scalarType === 'number' || scalarType === 'integer' || scalarType === 'boolean'
        ? scalarType : property?.format?.startsWith('date') ? 'date' : 'string';
      const filterOptions = resolvedOptions.length > 0
        ? resolvedOptions
        : property?.enum?.map((value: unknown) => ({value: String(value), label: String(value)}));
      return {...column, key: alias, ...(defaultRender ? {render: defaultRender} : {}), onFilter: undefined, filters: undefined,
        sorter: capability.sortable ? {multiple: sortIndex < 0 ? 1 : 100 - sortIndex} : undefined,
        sortOrder: direction === 'asc' ? 'ascend' : direction === 'desc' ? 'descend' : null,
        filterIcon: () => node ? <FilterFilled style={{color: '#1677ff'}} /> : <FilterOutlined />,
        filterDropdown: ({close}) => <ColumnFilter columnLabel={resolveLabel(property?.title ?? alias)} columnType={type}
          javaType={capability.javaType} format={property?.format} operators={capability.operators}
          options={filterOptions}
          initialOp={node?.op} initialValue={node?.value}
          onChange={(op, text, value) => {
            const next = {...current.filters};
            if (nullOps.includes(op) || text) next[alias] = encodeDocument({field: alias, op, ...(nullOps.includes(op) ? {} : {value})});
            else delete next[alias];
            apply(next, current.sort); close();
          }} />,
      } as ColumnType<T>;
    });
    return decorate(sourceColumns);
  }, [sourceColumns, contract, fields, effectiveSchema, current, sorts, apply, resolveLabel]);
  const handleChange: NonNullable<TableProps<T>['onChange']> = (pagination, _filters, sorter, extra) => {
    if (extra.action === 'sort') {
      const nextSort = (Array.isArray(sorter) ? sorter : [sorter]).filter(s => s.order)
        .map(s => `${String(s.columnKey)},${s.order === 'ascend' ? 'asc' : 'desc'}`);
      apply(current.filters, nextSort.length ? nextSort : undefined);
    } else if (query?.mode === 'local' && extra.action === 'paginate') {
      setLocal({key: stateKey, state: current, page: pagination.current ?? 1, size: pagination.pageSize});
    }
  };
  const scopeHint = query?.mode === 'local' ? query.scope === 'result'
    ? t('table.query.resultScope', '仅筛选当前已返回的结果集，不会重新查询数据源；被截断的结果不包含未返回数据。')
    : t('table.query.localScope', '对已完整加载的数据先筛选和排序，再进行分页。') : undefined;
  // Persist by resource, not serialized schema: JSON property order can change on server restart.
  // Existing views are validated against the current contract when the user applies them.
  const tools = effectiveSchema && contract && Object.keys(contract.fields).length > 0
    ? <><QueryTools contract={contract} properties={effectiveSchema.properties} filters={current.filters} sort={current.sort}
      storageKey={`${storageKey}.query`} scopeHint={scopeHint} onApply={apply} />
      {Object.keys(current.filters).length > 0 && <Tooltip title={t('table.clearFilters', '清除全部筛选')}>
        <Button aria-label={t('table.clearFilters', '清除全部筛选')} className="sp-table-icon-button" type="text"
          icon={<ClearOutlined/>} onClick={() => apply({}, current.sort)} />
      </Tooltip>}</> : null;
  return {columns, data: result.rows, error: result.error, tools, scopeHint, page,
    size: local.key === stateKey ? local.size : undefined, onChange: handleChange,
    reset: () => apply({}, undefined)};
}
