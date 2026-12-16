import {DEFAULT_TABLE_PAGE_SIZE} from '@simplepoint/shared/types/pagination';
import {hasOwn} from '@simplepoint/shared/utils/hasOwn.ts';
import React, { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState} from 'react';
import type {FilterValue, SorterResult, TableCurrentDataSource, TablePaginationConfig, TableRowSelection} from 'antd/es/table/interface';
import {App as AntApp, Button, Col, Row, Space, Table as AntTable, Tag, Tooltip, type ButtonProps, type TableProps as AntTableProps} from 'antd';
import {
  ClearOutlined,
  FilterFilled,
  FilterOutlined,
  FullscreenExitOutlined,
  FullscreenOutlined,
  InboxOutlined,
  ReloadOutlined,
  SettingOutlined,
} from '@simplepoint/shared/types/icon';
import type {ColumnType, ColumnsType} from 'antd/es/table';
import {ResizableHeaderCell} from './ResizableHeaderCell';
import {estimateTableScrollX} from './resizable';
import {RJSFSchema} from '@rjsf/utils';
import {Page, toPagination} from '@simplepoint/shared/types/request';
import {createIcon} from '@simplepoint/shared/types/icon';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {isRowSelectionClick} from './rowClickSelection';
import {usePreference, preferenceUser} from '@simplepoint/shared/preferences/usePreference';
import PreferenceFeedback from './PreferenceFeedback';
import {formatTemporal} from '@simplepoint/shared/format/temporal';
import ReferenceLabel from '../ReferenceLabel';
import {referenceLabelFor} from '../ReferenceLabel/model.ts';
import TableActions from './Actions';
export {default as TableActions} from './Actions';
import ColumnFilter, {ColumnFilterType} from './ColumnFilter';
import {parseColumnFilter} from './filters';
import QueryTools from './QueryTools';
import {pageSizeOptions} from './pagination';
import {isListColumnVisible, visibleKeySignature} from './visibleKeys';
import {encodeDocument, readDocument, validateView, type QueryContract} from './query';
import {
  extractSchemaProperties,
  inferColumnFilterKind,
  isRecord,
  normalizeOptionValue,
  normalizeTreeRows,
  resolveDictionaryCode,
  resolveDictionaryOptions,
  resolveOptionLabel,
  schemaScalarType,
  toNumberWidth,
  type SchemaPropertyDef,
} from './schemaProperties.ts';
import {
  ColumnFixed,
  ColumnSetting,
  DEFAULT_TABLE_DISPLAY_SETTINGS,
  TableDisplaySettings,
  normalizeColumnSettings,
} from './settings';
import {MAX_TABLE_COLUMN_WIDTH, normalizeTableDisplaySettings} from './settings';

import CardView, {type CardViewConfig} from './CardView';
import ViewToggle from './ViewToggle';
import {useCardLayout} from './useCardLayout';

const ColumnSettings = React.lazy(() => import('./ColumnSettings'));

const MIN_COLUMN_WIDTH = 80;
const DEFAULT_ICON_COLUMN_WIDTH = 80;
const DEFAULT_NUMBER_COLUMN_WIDTH = 120;
const DEFAULT_TEXT_COLUMN_WIDTH = 150;


export type TableButtonProps = ButtonProps & {
  key: string;
  sort: number;
  argumentMaxSize?: number;
  argumentMinSize?: number;
  text?: string;
  iconOnly?: boolean;
  /** Defaults to both wherever the action's selection size fits. */
  placement?: 'row' | 'toolbar';
  color?: string;
  variant?: string;
};

export type TableChangeExtra<T = Record<string, unknown>> = Partial<TableCurrentDataSource<T>> & {
  action?: 'paginate' | 'sort' | 'filter';
};

export type TableOnChange<T = Record<string, unknown>> = (
  pagination: TablePaginationConfig,
  filters: Record<string, FilterValue | null>,
  sorter: SorterResult<T> | SorterResult<T>[],
  extra: TableChangeExtra<T>,
) => void;

export interface TableProps<T = Record<string, unknown>> {
  cards?: CardViewConfig | false;
  /** Render schema-declared single-record actions in a fixed trailing column. */
  rowActions?: boolean;
  refresh: () => void;
  pageable: Page<T>;
  schema: RJSFSchema | SchemaPropertyDef[];
  loading?: boolean;
  refreshDisabled?: boolean;
  columnOverrides?: Record<string, Partial<ColumnType<T>> & { order?: number }>;
  filters?: Record<string, string>;
  onFilterChange?: (filters: Record<string, string>) => void;
  sorter?: string | string[];
  onQueryChange?: (filters: Record<string, string>, sort?: string | string[]) => void;
  /** Opt-in for large flat pages; never enabled for expandable or variable-height rows. */
  virtual?: boolean;
  onChange?: TableOnChange<T>;
  rowSelection?: { selectedKeys?: React.Key[]; isRowSelectable?: (row: T) => boolean };
  /** Successful owner mutations can invalidate a selection without remounting table preferences. */
  selectionResetKey?: number;
  onSelectionChange?: (selectedRowKeys: React.Key[], selectedRows: T[]) => void;
  onRowDoubleClick?: (record: T, key: React.Key) => void;
  onRowClick?: (record: T, key: React.Key) => void;
  onButtonEvents?: Record<string, (selectedRowKeys: React.Key[], selectedRows: T[], props: TableButtonProps) => void>;
  /** Optional server-capability projection; never grants an action absent from buttons. */
  isButtonVisible?: (button: TableButtonProps, selectedRows: T[]) => boolean;
  isButtonDisabled?: (
    button: TableButtonProps,
    selectedRowKeys: React.Key[],
    selectedRows: T[],
  ) => boolean;
  buttons?: TableButtonProps[]
  storageKey?: string;
  expandable?: AntTableProps<T>['expandable'];
  /** Row controls follow the first visible business column after user column preferences. */
  rowLeadingExtra?: (record: T) => React.ReactNode;
}

type GlobalI18nWindow = Window & {
  spI18n?: {
    t?: (key: string, fallback?: string) => string;
  };
};

type TreeRow<T extends object> = T & {children?: T[]};

const resolveI18nLabel = (value: unknown): string => {
  if (typeof value !== 'string' || !value.startsWith('i18n:')) return String(value ?? '');
  const key = value.slice(5);
  const t = typeof window !== 'undefined' ? (window as GlobalI18nWindow)?.spI18n?.t : undefined;
  return t?.(key, key) ?? key;
};

const App = <T extends object = Record<string, unknown>>(props: TableProps<T>) => {
  const {t, locale} = useI18n();
  const contract = isRecord(props.schema) ? (props.schema['x-query'] as QueryContract | undefined) : undefined;
  const {message} = AntApp.useApp();
  const sortList = useMemo(() => props.sorter ? (Array.isArray(props.sorter) ? props.sorter : [props.sorter]) : [], [props.sorter]);
  const [filters, setFilters] = useState<Record<string, string>>(props.filters ?? {});

  // ── 列配置持久化类型 ───────────────────────────────────────────────────────
  type StoredColConfig = { visible: boolean; fixed?: ColumnFixed | null; order?: number };

  // ── 动态计算表格体可滚动高度 ─────────────────────────────────────────────────
  const containerRef = useRef<HTMLDivElement>(null);
  const toolbarRef   = useRef<HTMLDivElement>(null);
  const [scrollY, setScrollY] = useState<number>(400);



  useEffect(() => {
    setFilters(props.filters ?? {});
  }, [props.filters]);

  const properties = useMemo<Record<string, SchemaPropertyDef>>(
    () => extractSchemaProperties(props.schema),
    [props.schema],
  );

  const columnIdentity = useMemo(() => visibleKeySignature(properties), [properties]);
  const visibleKeys = useMemo<string[]>(() => JSON.parse(columnIdentity), [columnIdentity]);

  const user = preferenceUser();
  const columnsPreference = usePreference<Record<string, StoredColConfig>>(
    props.storageKey ? `sp.table.cols.${props.storageKey}` : undefined, {}, raw => {
      if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return {};
      return Object.fromEntries(Object.entries(raw).filter(([, v]) => typeof v === 'boolean' || v && typeof v === 'object')
        .map(([key, value]) => {
          if (typeof value === 'boolean') return [key, {visible: value}];
          const stored = value as Partial<StoredColConfig>;
          return [key, {visible: typeof stored.visible === 'boolean' ? stored.visible : true,
            ...('fixed' in stored ? {fixed: stored.fixed === 'left' || stored.fixed === 'right' ? stored.fixed : null} : {}),
            ...(Number.isSafeInteger(stored.order) && stored.order! >= 0 ? {order: stored.order} : {})}];
        }));
    }, props.storageKey ? `sp.table.cols.${user}.${props.storageKey}` : undefined);
  const widthsPreference = usePreference<Record<string, number>>(
    props.storageKey ? `sp.table.widths.${props.storageKey}` : undefined, {}, raw =>
      raw && typeof raw === 'object' && !Array.isArray(raw) ? Object.fromEntries(Object.entries(raw)
        .filter(([, width]) => typeof width === 'number' && Number.isFinite(width) && width >= MIN_COLUMN_WIDTH)) : {},
    props.storageKey ? `sp.table.widths.${user}.${props.storageKey}` : undefined);
  const displayPreference = usePreference(props.storageKey ? `sp.table.display.${props.storageKey}` : undefined,
    DEFAULT_TABLE_DISPLAY_SETTINGS, raw => normalizeTableDisplaySettings(raw as Partial<TableDisplaySettings>),
    props.storageKey ? `sp.table.display.${user}.${props.storageKey}` : undefined);
  const {value: colConfigs, setValue: setColConfigs} = columnsPreference;
  const {value: colWidths, setValue: setColWidths} = widthsPreference;
  const {value: displaySettings, setValue: setDisplaySettings} = displayPreference;


  const [settingsOpen, setSettingsOpen] = useState(false);
  const [isFullscreen, setIsFullscreen] = useState(false);
  const [draftWidths, setDraftWidths] = useState<Record<string, number>>({});

  // Build ColumnSetting[] for the settings drawer (sorted by user order)
  const settingsItems = useMemo<ColumnSetting[]>(() => {
    const entries = visibleKeys.map((key, schemaIdx) => {
      const sd: SchemaPropertyDef = properties[key] ?? {};
      const rawLabel = sd.title ?? key;
      const cfg = colConfigs[key];
      const configuredFixed = props.columnOverrides?.[key]?.fixed;
      const defaultFixed: ColumnFixed = configuredFixed === true || configuredFixed === 'left'
        ? 'left'
        : configuredFixed === 'right' ? 'right' : undefined;
      const hasStoredFixed = Boolean(cfg && hasOwn(cfg, 'fixed'));
      return {
        key,
        label: resolveI18nLabel(rawLabel),
        visible: isListColumnVisible(true, sd, cfg?.visible),
        fixed: hasStoredFixed ? (cfg?.fixed ?? undefined) : defaultFixed,
        width: colWidths[key],
        _order: typeof cfg?.order === 'number' ? cfg.order : schemaIdx,
      };
    });
    entries.sort((a, b) => a._order - b._order);
    return normalizeColumnSettings(entries.map(({_order: _, ...rest}) => rest));
  }, [visibleKeys, properties, colConfigs, colWidths, props.columnOverrides]);

  const handleSettingsSave = useCallback((items: ColumnSetting[], nextDisplaySettings: TableDisplaySettings) => {
    const next: Record<string, StoredColConfig> = {};
    const nextWidths: Record<string, number> = {};
    items.forEach((item, idx) => {
      next[item.key] = {visible: item.visible, fixed: item.fixed ?? null, order: idx};
      if (typeof item.width === 'number') nextWidths[item.key] = item.width;
    });
    setColConfigs(next);
    setColWidths(nextWidths);
    setDisplaySettings(nextDisplaySettings);
  }, [setColConfigs, setColWidths, setDisplaySettings]);

  const handleSettingsReset = () => {
    columnsPreference.reset(); widthsPreference.reset(); displayPreference.reset();
  };

  const handleResizePreview = useCallback((key: string, nextWidth: number) => {
    const width = Math.max(MIN_COLUMN_WIDTH, Math.min(MAX_TABLE_COLUMN_WIDTH, Math.round(nextWidth)));
    setDraftWidths(prev => (prev[key] === width ? prev : {...prev, [key]: width}));
  }, []);

  const handleResizeCommit = useCallback((key: string, nextWidth: number) => {
    const width = Math.max(MIN_COLUMN_WIDTH, Math.min(MAX_TABLE_COLUMN_WIDTH, Math.round(nextWidth)));
    setDraftWidths(prev => {
      if (!(key in prev)) return prev;
      const next = {...prev};
      delete next[key];
      return next;
    });
    setColWidths(prev => (prev[key] === width ? prev : {...prev, [key]: width}));
  }, [setColWidths]);

  const handleResizeReset = useCallback((key: string) => {
    setDraftWidths(prev => {
      if (!(key in prev)) return prev;
      const next = {...prev};
      delete next[key];
      return next;
    });
    setColWidths(prev => {
      if (!(key in prev)) return prev;
      const next = {...prev};
      delete next[key];
      return next;
    });
  }, [setColWidths]);

  useEffect(() => {
    const handleFullscreenChange = () => setIsFullscreen(document.fullscreenElement === containerRef.current);
    document.addEventListener('fullscreenchange', handleFullscreenChange);
    return () => document.removeEventListener('fullscreenchange', handleFullscreenChange);
  }, []);

  const toggleFullscreen = useCallback(() => {
    const container = containerRef.current;
    if (!container || typeof document === 'undefined') return;
    if (document.fullscreenElement === container) {
      void document.exitFullscreen().catch(() => { /* browser may deny fullscreen */ });
    } else {
      void container.requestFullscreen().catch(() => { /* browser may deny fullscreen */ });
    }
  }, []);

  const anonKeyMapRef = useRef(new WeakMap<object, number>());
  const anonKeySeqRef = useRef(1);
  const keyOfRecord = useCallback((record: T): React.Key => {
    const rec = record as Record<string, unknown>;
    const k = rec.id ?? rec.key;
    if (typeof k === 'string' || typeof k === 'number') return k;
    const map = anonKeyMapRef.current;
    let n = map.get(record);
    if (!n) {
      n = anonKeySeqRef.current++;
      map.set(record, n);
    }
    return `~${n}`;
  }, []);

  const columns = useMemo<ColumnsType<T>>(() => {
    const entries = Object.entries(properties);
    const generated: Array<{ order: number; column: ColumnType<T> }> = entries
      .filter(([key, schemaDef]) => isListColumnVisible(visibleKeys.includes(key), schemaDef, colConfigs[key]?.visible))
      .map(([key, schemaDef]) => {
        const baseTitle = typeof schemaDef?.title === 'string' ? schemaDef.title : key;
        const scalarType = schemaScalarType(schemaDef);
        const isBoolean = scalarType === 'boolean';
        const isNumber = scalarType === 'number' || scalarType === 'integer' || Boolean(schemaDef?.['x-decimal']);
        const align = key === 'icon' ? 'center' : (isNumber ? 'right' : undefined);
        const dictionaryCode = resolveDictionaryCode(schemaDef);
        const resolvedOptions = resolveDictionaryOptions(schemaDef, resolveI18nLabel);
        const hasOptions = resolvedOptions.length > 0;
        const dictionaryOptions = dictionaryCode || hasOptions ? resolvedOptions : undefined;
        const schemaFormat = typeof schemaDef?.format === 'string' ? schemaDef.format : undefined;

        const renderCell: ColumnType<T>['render'] | undefined =
          schemaFormat && ['date', 'date-time', 'time'].includes(schemaFormat)
            ? (val: unknown) => formatTemporal(val, {locale, kind: schemaFormat === 'date' ? 'date' : schemaFormat === 'time' ? 'time' : 'datetime'})
            : isBoolean
              ? (val: unknown) => {
                const active = val === true || val === 1 || val === 'true' || val === '1';
                return (
                  <Tag
                    color={active ? 'success' : 'default'}
                    style={{margin: 0, fontSize: 11, lineHeight: '18px', padding: '0 6px', borderRadius: 3}}
                  >
                    {active ? t('common.yes', '是') : t('common.no', '否')}
                  </Tag>
                );
              }
              : key === 'icon'
                ? (val: unknown) => (
                  <span style={{display: 'inline-flex', alignItems: 'center', justifyContent: 'center', width: '100%'}}>
                    {typeof val === 'string' ? createIcon(val) : null}
                  </span>
                )
                : hasOptions
                  ? (val: unknown) => Array.isArray(val)
                    ? val.map(item => (
                      <Tag key={normalizeOptionValue(item)} style={{marginInlineEnd: 4}}>
                        {resolveOptionLabel(schemaDef, item, resolveI18nLabel) ?? String(item)}
                      </Tag>
                    ))
                    : (resolveOptionLabel(schemaDef, val, resolveI18nLabel) ?? (val as React.ReactNode))
                  : undefined;

        const textEllipsisRender: ColumnType<T>['render'] | undefined =
          (!displaySettings.wrapText && !isBoolean && key !== 'icon' && !hasOptions)
            ? (val: unknown) => {
              if (val === null || val === undefined || val === '') return null;
              const str = String(val);
              if (str.length <= 30) return str;
              return (
                <Tooltip title={str} placement="topLeft">
                  <span style={{display: 'block', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap', maxWidth: '100%'}}>
                    {str}
                  </span>
                </Tooltip>
              );
            }
            : undefined;

        // 推断列类型，传给 ColumnFilter 以决定操作符分组
        const columnFilterType: ColumnFilterType = inferColumnFilterKind(schemaDef, contract?.fields[key]?.javaType);

        const isActive = Boolean(filters[key]);
        const capability = contract?.fields[key];
        const structuredFilter = readDocument(filters[key]);
        const sortDirection = sortList.find(s => s.split(',')[0] === key)?.split(',')[1];

        const defaultWidth = isBoolean || key === 'icon'
          ? DEFAULT_ICON_COLUMN_WIDTH
          : isNumber ? DEFAULT_NUMBER_COLUMN_WIDTH : DEFAULT_TEXT_COLUMN_WIDTH;

        const column: ColumnType<T> = {
          title: baseTitle,
          dataIndex: key,
          key,
          align,
          sorter: contract ? (capability?.sortable ? {multiple: sortList.some(s => s.split(',')[0] === key) ? 100 - sortList.findIndex(s => s.split(',')[0] === key) : 1} : false) : true,
          showSorterTooltip: false,
          sortOrder: sortDirection === 'asc' ? 'ascend' : sortDirection === 'desc' ? 'descend' : null,
          ...((!displaySettings.wrapText && !isBoolean && key !== 'icon') ? {ellipsis: true} : {}),
        };

        column.filterDropdown = ({close}) => (
          <div onKeyDown={(e) => e.stopPropagation()} onMouseDown={(e) => e.stopPropagation()}
               onClick={(e) => e.stopPropagation()}>
            <ColumnFilter
              initialOp={structuredFilter?.op ?? parseColumnFilter(filters[key]).op}
              initialValue={structuredFilter?.value}
              operators={capability?.operators}
              javaType={capability?.javaType}
              format={schemaFormat}
              initialText={parseColumnFilter(filters[key]).text}
              columnType={columnFilterType}
              columnLabel={baseTitle}
              options={dictionaryOptions}
              onChange={(op: string, text: string, typedValue) => {
                // is:null / is:not:null 不需要 text
                const isNullOp = op === 'is:null' || op === 'is:not:null';
                const value = (isNullOp || text) ? capability
                  ? encodeDocument({field: key, op, ...(isNullOp ? {} : {value: typedValue})})
                  : `${op}${text ? `:${text}` : ''}` : '';
                const next = {...filters};
                if (value) next[key] = value; else delete next[key];
                if (contract) {
                  try {validateView({name: 'header', filters: next, sort: props.sorter}, contract);}
                  catch (e) {void message.error((e as Error).message); return;}
                }
                setFilters(next);
                if (props.onFilterChange) props.onFilterChange(next);
                else props.refresh();
                try { close?.(); } catch { /* ignore */ }
              }}
            />
          </div>
        );

        // 激活时换成实心图标 + 主色，未激活时细线图标 + 半透明
        column.filterIcon = () => isActive
          ? <FilterFilled style={{color: '#1677ff', fontSize: 13}}/>
          : <FilterOutlined style={{opacity: 0.4, fontSize: 12}}/>;

        if (contract && !capability?.operators.length) {
          column.filterDropdown = undefined;
          column.filterIcon = undefined;
        }
        const referenceLabelsKey = typeof schemaDef?.['x-reference-labels'] === 'string'
          ? schemaDef['x-reference-labels']
          : undefined;
        column.render = referenceLabelsKey
          ? (value, record) => <ReferenceLabel value={value}
            projection={referenceLabelFor(record, referenceLabelsKey, key)}/>
          : (renderCell ?? textEllipsisRender);

        const override = props.columnOverrides?.[key];
        const {order: overrideOrder, ...overrideRest} = override || {};
        const overrideOnHeaderCell = overrideRest.onHeaderCell;
        const overrideWidth = toNumberWidth(overrideRest.width);
        const requestedWidth = draftWidths[key] ?? colWidths[key] ?? overrideWidth ?? defaultWidth;
        const columnWidth = typeof requestedWidth === 'number' && Number.isFinite(requestedWidth)
          ? Math.max(MIN_COLUMN_WIDTH, Math.min(MAX_TABLE_COLUMN_WIDTH, Math.round(requestedWidth)))
          : defaultWidth;

        // User config order takes precedence over schema/override order
        const userOrder = colConfigs[key]?.order;
        const columnConfig = colConfigs[key];
        const hasUserFixed = Boolean(columnConfig && hasOwn(columnConfig, 'fixed'));
        const userFixed = columnConfig?.fixed ?? undefined;
        const finalOrder = typeof userOrder === 'number'
          ? userOrder
          : typeof overrideOrder === 'number' ? overrideOrder : Number.MAX_SAFE_INTEGER;

        return {
          order: finalOrder,
          column: {
            ...column,
            ...overrideRest,
            ...(hasUserFixed ? {fixed: userFixed} : {}),
            ...(displaySettings.wrapText ? {ellipsis: false} : {}),
            key,
            dataIndex: key,
            width: columnWidth,
            onHeaderCell: (col, index) => ({
              ...(overrideOnHeaderCell?.(col, index) ?? {}),
              resizable: true,
              resizeWidth: columnWidth,
              minWidth: MIN_COLUMN_WIDTH,
              maxWidth: MAX_TABLE_COLUMN_WIDTH,
              onResizePreview: (nextWidth: number) => handleResizePreview(key, nextWidth),
              onResizeCommit: (nextWidth: number) => handleResizeCommit(key, nextWidth),
              onResizeReset: () => handleResizeReset(key),
            } as React.HTMLAttributes<HTMLElement>),
          },
        };
      });

    const result = generated
      .sort((left, right) => {
        const fixedRank = (fixed: ColumnType<T>['fixed']) => (
          fixed === true || fixed === 'left' ? 0 : fixed === 'right' ? 2 : 1
        );
        return fixedRank(left.column.fixed) - fixedRank(right.column.fixed)
          || left.order - right.order;
      })
      .map((item, index) => {
        if (index !== 0 || !props.rowLeadingExtra) return item.column;
        const original = item.column.render;
        return {...item.column, render: (value: unknown, record: T, rowIndex: number) => {
          const extra = props.rowLeadingExtra?.(record);
          const rendered = original ? original(value, record, rowIndex) : value;
          if (!extra) return rendered as React.ReactNode;
          const wrap = (content: React.ReactNode) => <Space size={4} wrap>
              <PreferenceFeedback preferences={[columnsPreference, widthsPreference, displayPreference]}/>{content}{extra}</Space>;
          if (rendered && typeof rendered === 'object' && !React.isValidElement(rendered)
            && !('$$typeof' in rendered) && 'children' in rendered) {
            return {...rendered, children: wrap((rendered as {children?: React.ReactNode}).children)};
          }
          return wrap(rendered as React.ReactNode);
        }};
      });
    const rowButtons = props.buttons?.filter(button => button.placement !== 'toolbar' && button.argumentMinSize === 1
      && (button.argumentMaxSize == null || button.argumentMaxSize >= 1));
    if (props.rowActions && rowButtons?.length) result.push({
      key: '__platform_row_actions__', title: t('table.actions', '操作'), fixed: 'right', width: 240,
      render: (_value: unknown, record: T) => <TableActions appearance="row" buttons={rowButtons}
        selectedKeys={[keyOfRecord(record)]} selectedRows={[record]}
        onButtonEvents={props.onButtonEvents} isButtonDisabled={props.isButtonDisabled} isButtonVisible={props.isButtonVisible}/>,
    });
    return result;
  }, [props.rowActions, props.buttons, props.onButtonEvents, props.isButtonDisabled, props.isButtonVisible, keyOfRecord, properties, colConfigs, visibleKeys, filters, contract, sortList, colWidths, draftWidths, displaySettings.wrapText, handleResizePreview, handleResizeCommit, handleResizeReset, props.onFilterChange, props.refresh, props.columnOverrides, props.rowLeadingExtra, t, locale])

  const rawDataSource = props.pageable?.content ?? [];
  const dataSource = useMemo(
    () => props.expandable ? rawDataSource : normalizeTreeRows(rawDataSource),
    [props.expandable, rawDataSource],
  );
  useLayoutEffect(() => {
    const update = () => {
      const ct = containerRef.current;
      const tb = toolbarRef.current;
      if (!ct) return;
      const stage = ct.querySelector('.sp-table-stage');
      const header = ct.querySelector('.ant-table-header');
      const pagination = ct.querySelector('.ant-pagination');
      const margins = pagination ? getComputedStyle(pagination) : undefined;
      // Only virtual rows need a pixel viewport; ordinary tables fill their bounded flex body.
      setScrollY(Math.max(40, (stage?.getBoundingClientRect().height ?? ct.clientHeight - (tb?.clientHeight ?? 0))
        - (header?.getBoundingClientRect().height ?? 40) - (pagination?.getBoundingClientRect().height ?? 0)
        - (parseFloat(margins?.marginTop ?? '') || 0) - (parseFloat(margins?.marginBottom ?? '') || 0) - 2));
    };
    const ro = new ResizeObserver(update);
    if (containerRef.current) ro.observe(containerRef.current);
    if (toolbarRef.current) ro.observe(toolbarRef.current);
    containerRef.current?.querySelectorAll('.sp-table-stage, .ant-table-header, .ant-pagination')
      .forEach(element => ro.observe(element));
    update();
    return () => ro.disconnect();
  }, [displaySettings.size, displaySettings.viewMode, displaySettings.showSizeChanger, displaySettings.showQuickJumper,
    props.virtual, dataSource.length >= 100]);

  const rowByKey = useMemo(() => {
    const rowsByKey = new Map<React.Key, T>();
    const visit = (rows: T[]) => {
      rows.forEach((row) => {
        rowsByKey.set(keyOfRecord(row), row);
        const children = (row as TreeRow<T>)?.children;
        if (Array.isArray(children) && children.length) {
          visit(children);
        }
      });
    };
    visit(dataSource);
    return rowsByKey;
  }, [dataSource, keyOfRecord]);

  const pagination = {
    ...toPagination(props.pageable),
    pageSizeOptions: pageSizeOptions(contract?.maxPageSize),
    showSizeChanger: displaySettings.showSizeChanger,
    showQuickJumper: displaySettings.showQuickJumper,
    showTotal: (total: number) => t('table.total', '共 {total} 条', {total}),
  };

  const [selectedRowKeys, setSelectedRowKeys] = useState<React.Key[]>(props.rowSelection?.selectedKeys ?? []);
  const [selectedRows, setSelectedRows] = useState<T[]>([]);
  const previousSelectionReset = useRef(props.selectionResetKey);
  useEffect(() => {
    if (previousSelectionReset.current === props.selectionResetKey) return;
    previousSelectionReset.current = props.selectionResetKey;
    setSelectedRowKeys([]); setSelectedRows([]); props.onSelectionChange?.([], []);
  }, [props.selectionResetKey, props.onSelectionChange]);

  useEffect(() => {
    if (props.rowSelection?.selectedKeys) {
      setSelectedRowKeys(props.rowSelection.selectedKeys);
    }
  }, [props.rowSelection?.selectedKeys]);

  const getSelectedRowsForEvent = useCallback(() => {
    if (!selectedRowKeys.length) return [];
    const currentRows = selectedRowKeys
      .map((key) => rowByKey.get(key))
      .filter((row): row is T => !!row);
    return currentRows;
  }, [rowByKey, selectedRowKeys, selectedRows]);

  const onSelectChange = useCallback(
    (keys: React.Key[], rows: T[]) => {
      setSelectedRowKeys(keys);
      setSelectedRows(rows);
      props.onSelectionChange?.(keys, rows);
    },
    [props],
  );

  const rowSelection: TableRowSelection<T> = {
    selectedRowKeys,
    getCheckboxProps: row => ({disabled: props.rowSelection?.isRowSelectable?.(row) === false}),
    onChange: (keys: React.Key[], rows: T[]) => onSelectChange(keys, rows),
  };

  useEffect(() => {
    if (props.loading || !selectedRowKeys.length) return;
    const visibleKeys = selectedRowKeys.filter(key => rowByKey.has(key));
    if (visibleKeys.length !== selectedRowKeys.length) {
      onSelectChange(visibleKeys, visibleKeys.map(key => rowByKey.get(key)!));
    }
  }, [props.loading, rowByKey, selectedRowKeys, onSelectChange]);

  const emptyText = useMemo(() => (
    <div className="sp-table-empty">
      <InboxOutlined className="sp-table-empty-icon" />
      <div className="sp-table-empty-title">{t('table.emptyText', '暂无数据')}</div>
    </div>
  ), [t]);

  const cardsSupported = props.cards !== false && !props.expandable
    && !dataSource.some(record => Array.isArray((record as TreeRow<T>).children) && ((record as TreeRow<T>).children?.length ?? 0) > 0);
  const viewMode = cardsSupported ? displaySettings.viewMode : 'table';
  const changeCardPage = (current: number, pageSize: number) => {
    onSelectChange([], []);
    props.onChange?.({current, pageSize}, {}, [], {action: 'paginate'});
  };
  const cardLayout = useCardLayout(containerRef, viewMode, cardsSupported, displaySettings.cardRows,
    pagination.current ?? 1, pagination.pageSize ?? DEFAULT_TABLE_PAGE_SIZE, pagination.total ?? 0, changeCardPage,
    contract?.maxPageSize, props.cards ? props.cards.minWidth : undefined);

  return (
    <div ref={containerRef} className="sp-table-root" style={{height: '100%', display: 'flex', flexDirection: 'column'}}>
      <div ref={toolbarRef} className="sp-table-toolbar">
        <Row justify="space-between" align="middle" className="sp-table-toolbar-row">
          <Col className="sp-table-toolbar-main">
            <Space className="sp-table-button-group" size={[8, 8]} wrap>
              <TableActions buttons={props.buttons?.filter(button => button.placement !== 'row')} selectedKeys={selectedRowKeys} selectedRows={getSelectedRowsForEvent()}
                onButtonEvents={props.onButtonEvents} isButtonDisabled={props.isButtonDisabled} isButtonVisible={props.isButtonVisible} />
              {selectedRowKeys.length > 0 && (
                <Tag
                  className="sp-table-selected-tag"
                  color="blue"
                  closable
                  onClose={() => { setSelectedRowKeys([]); setSelectedRows([]); props.onSelectionChange?.([], []); }}
                >
                  {t('table.selectedCount', '已选 {count} 条', {count: selectedRowKeys.length})}
                </Tag>
              )}
            </Space>
          </Col>
          <Col className="sp-table-toolbar-actions">
            <Space size={4} wrap>
              <PreferenceFeedback preferences={[columnsPreference, widthsPreference, displayPreference]}/>
              {cardsSupported && <ViewToggle mode={viewMode} rows={displaySettings.cardRows}
                onMode={viewMode => setDisplaySettings(previous => ({...previous, viewMode}))}
                onRows={cardRows => setDisplaySettings(previous => ({...previous, cardRows}))} />}
              {contract?.version === 1 && props.onQueryChange && <QueryTools contract={contract} properties={properties}
                filters={filters} sort={props.sorter} storageKey={props.storageKey} onApply={props.onQueryChange} />}
              {Object.keys(filters).length > 0 && (
                <Tooltip title={t('table.clearFilters', '清除全部筛选')}>
                  <Button
                    aria-label={t('table.clearFilters', '清除全部筛选')}
                    className="sp-table-icon-button"
                    type="text"
                    icon={<ClearOutlined/>}
                    onClick={() => {
                      setFilters({});
                      if (props.onFilterChange) props.onFilterChange({});
                      else props.refresh();
                    }}
                  />
                </Tooltip>
              )}
              <Tooltip title={t('table.refresh', '刷新')}>
                <Button
                  aria-label={t('table.refresh', '刷新')}
                  className="sp-table-icon-button"
                  type="text"
                  icon={<ReloadOutlined/>}
                  onClick={() => props.refresh()}
                  loading={props.loading}
                  disabled={props.refreshDisabled}
                />
              </Tooltip>
              <Tooltip title={isFullscreen ? t('table.exitFullscreen', '退出全屏') : t('table.fullscreen', '全屏')}>
                <Button
                  aria-label={isFullscreen ? t('table.exitFullscreen', '退出全屏') : t('table.fullscreen', '全屏')}
                  className="sp-table-icon-button"
                  icon={isFullscreen ? <FullscreenExitOutlined/> : <FullscreenOutlined/>}
                  type="text"
                  onClick={toggleFullscreen}
                />
              </Tooltip>
              <Tooltip title={t('table.settings.title', '表格设置')}>
                <Button
                  aria-label={t('table.settings.title', '表格设置')}
                  className="sp-table-icon-button"
                  icon={<SettingOutlined/>}
                  type="text"
                  onClick={() => setSettingsOpen(true)}
                />
              </Tooltip>
            </Space>
          </Col>
        </Row>
      </div>
      <div className="sp-table-stage" style={{flex: 1, minHeight: 0, display: 'flex', flexDirection: 'column', overflow: 'hidden'}}>
        {viewMode === 'cards' ? <CardView<T> data={dataSource} columns={columns.filter(column => column.key !== '__platform_row_actions__')}
          columnsCount={cardLayout.columns} config={props.cards || undefined} rowKey={keyOfRecord}
          selection={rowSelection} loading={props.loading} emptyText={emptyText}
          pagination={{...pagination, onChange: changeCardPage}}
          onRow={record => ({onClick: event => {
            if (!isRowSelectionClick(event) || props.rowSelection?.isRowSelectable?.(record) === false) return;
            const key = keyOfRecord(record);
            const keys = selectedRowKeys.includes(key) ? selectedRowKeys.filter(item => item !== key) : [...selectedRowKeys, key];
            onSelectChange(keys, keys.map(item => rowByKey.get(item)).filter((row): row is T => !!row));
            props.onRowClick?.(record, key);
          }, onDoubleClick: event => {
            if (!isRowSelectionClick(event) || props.rowSelection?.isRowSelectable?.(record) === false) return;
            onSelectChange([keyOfRecord(record)], [record]);
            props.onRowDoubleClick?.(record, keyOfRecord(record));
          }})}
          actions={record => <TableActions appearance="row" buttons={props.buttons?.filter(button => button.placement !== 'toolbar' && (button.argumentMinSize ?? 0) === 1
            && (button.argumentMaxSize == null || button.argumentMaxSize >= 1))}
            selectedKeys={[keyOfRecord(record)]} selectedRows={[record]} onButtonEvents={props.onButtonEvents}
            isButtonDisabled={props.isButtonDisabled} isButtonVisible={props.isButtonVisible} />}
        /> : <AntTable<T>
          className={[
            'sp-table-fill',
            displaySettings.striped && 'sp-table-striped',
            displaySettings.wrapText && 'sp-table-wrap',
            !displaySettings.rowHover && 'sp-table-no-hover',
          ].filter(Boolean).join(' ')}
          bordered={displaySettings.bordered}
          columns={columns}
          dataSource={dataSource}
          expandable={props.expandable}
          loading={{spinning: !!props.loading, delay: 200}}
          pagination={pagination}
          size={displaySettings.size}
          sticky={displaySettings.stickyHeader}
          rowKey={keyOfRecord}
          onChange={props.onChange}
          onRow={record => ({
            onClick: event => {
              if (!isRowSelectionClick(event) || props.rowSelection?.isRowSelectable?.(record) === false) return;
              const key = keyOfRecord(record);
              const keys = selectedRowKeys.includes(key)
                ? selectedRowKeys.filter(selected => selected !== key) : [...selectedRowKeys, key];
              onSelectChange(keys, keys.map(selected => rowByKey.get(selected)).filter((row): row is T => !!row));
              props.onRowClick?.(record, key);
            },
            onDoubleClick: event => {
              if (!props.onRowDoubleClick || props.rowSelection?.isRowSelectable?.(record) === false) return;
              const target = event.target as HTMLElement | null;
              if (target?.closest('button, a, input, textarea, select, [role="button"], .ant-checkbox-wrapper')) {
                return;
              }
              const key = keyOfRecord(record);
              onSelectChange([key], [record]);
              props.onRowDoubleClick?.(record, key);
            },
          })}
          rowSelection={rowSelection}
          tableLayout="fixed"
          virtual={props.virtual === true && !props.expandable && !displaySettings.wrapText && dataSource.length >= 100}
          scroll={{
            y: props.virtual === true && !props.expandable && !displaySettings.wrapText && dataSource.length >= 100 ? scrollY : '100%',
            x: estimateTableScrollX(columns, DEFAULT_TEXT_COLUMN_WIDTH, 48),
          }}
          locale={{emptyText}}
          components={{header: {cell: ResizableHeaderCell}}}
        />}
      </div>
      {settingsOpen && <React.Suspense fallback={null}><ColumnSettings
        open={settingsOpen}
        settings={settingsItems}
        displaySettings={displaySettings}
        onSave={handleSettingsSave}
        onClose={() => setSettingsOpen(false)}
        onReset={handleSettingsReset}
      /></React.Suspense>}
    </div>
  );
};

export default App;
