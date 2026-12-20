import DataTable, {
  type ColumnsType,
  type QuerySchema,
  type TableQueryState,
} from '@simplepoint/components/DataTable';
import {LoadingPlaceholder} from '@simplepoint/components/LoadingFeedback';
import ReferenceLabel from '@simplepoint/components/ReferenceLabel';
import StatusTag from '@simplepoint/components/StatusTag';
import type {TableButtonProps} from '@simplepoint/components/Table';
import TableActions from '@simplepoint/components/Table/Actions';
import {transportFilters} from '@simplepoint/components/Table/query';
import {isHttpError, resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {scopedQueryKey} from '@simplepoint/shared/api/queryScope';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useOwnedData} from '@simplepoint/shared/hooks/useOwnedData';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {useSchema} from '@simplepoint/shared/hooks/useSchema';
import {usePageRetention, usePageSelected} from '@simplepoint/shared/page/hooks';
import {DEFAULT_TABLE_PAGE_SIZE} from '@simplepoint/shared/types/pagination';
import {normalizePage, toPagination} from '@simplepoint/shared/types/request';
import {useQueryClient} from '@tanstack/react-query';
import {Alert, App, Space, Tooltip} from 'antd';
import {useCallback, useEffect, useMemo, useState} from 'react';
import {
  attendanceApi,
  attendancePageUrls,
  type AttendanceGroupView,
  type BatchRosterCommand,
  type RosterCellView,
  type RosterRowView,
  type ShiftView,
} from '@/api/attendance';
import AttendanceDrawers, {type AttendanceDrawerMode} from '../components/AttendanceDrawers';
import MonthPeriodBar from '../components/MonthPeriodBar';
import {
  currentYearMonth,
  enumerateDates,
  formatRosterCellDisplay,
  getRosterWeekdayInfo,
  monthBounds,
  periodLockMeta,
} from '../components/status';
import '../components/attendance.css';

const I18N_NAMESPACES = ['attendance', 'table', 'common'];
const EMPTY_SHIFTS: ShiftView[] = [];
const EMPTY_GROUPS: AttendanceGroupView[] = [];

function RostersViewPage() {
  const {t, ensure, locale} = useI18n();
  const {message} = App.useApp();
  const queryClient = useQueryClient();
  const queryScope = useQueryScope();
  const selected = usePageSelected();
  const operation = useOperationScope(attendancePageUrls.rosters);

  useEffect(() => {
    void ensure(I18N_NAMESPACES);
  }, [ensure, locale]);

  const [month, setMonth] = useState<string>(currentYearMonth);
  const [queryState, setQueryState] = useState<TableQueryState>({filters: {}});
  const [pagination, setPagination] = useState({page: 0, size: DEFAULT_TABLE_PAGE_SIZE});
  const [drawerMode, setDrawerMode] = useState<AttendanceDrawerMode>(null);

  const hasActiveOverlay = Boolean(drawerMode);
  const busy = operation.busy;
  usePageRetention(!hasActiveOverlay && !busy, hasActiveOverlay || busy);

  const schemaQuery = useSchema(attendancePageUrls.rosters, {
    staleTime: 30_000,
    retry: false,
  });

  const querySchema = useMemo<QuerySchema | undefined>(() => {
    const raw = schemaQuery.data?.schema;
    if (!raw || !raw['x-query']) return undefined;
    return raw as unknown as QuerySchema;
  }, [schemaQuery.data?.schema]);

  const lockQuery = useOwnedData(
    ['attendance', 'period-lock', month],
    ({signal}) => attendanceApi.getPeriodLock(month, signal),
    {retry: false},
  );

  const pageQuery = useOwnedData(
    [attendancePageUrls.rosters, month, queryState, pagination],
    ({signal}) =>
      attendanceApi.queryRostersPage(
        {
          month,
          page: pagination.page,
          size: pagination.size,
          filters: transportFilters(queryState.filters),
          sort: queryState.sort,
        },
        signal,
      ),
    {enabled: Boolean(querySchema), retry: false},
  );

  // Lazy-load shift & group options only when the user actually opens a roster editor drawer.
  const shiftsQuery = useOwnedData(
    ['attendance', 'roster-shifts'],
    ({signal}) => attendanceApi.shifts(signal),
    {enabled: Boolean(drawerMode), retry: false},
  );

  const groupsQuery = useOwnedData(
    ['attendance', 'roster-groups'],
    ({signal}) => attendanceApi.groups(signal),
    {enabled: drawerMode?.kind === 'batchRoster', retry: false},
  );

  const accessDenied = useMemo(
    () =>
      [schemaQuery.error, pageQuery.error].some(
        error => isHttpError(error) && [401, 403, 404].includes(error.status),
      ),
    [pageQuery.error, schemaQuery.error],
  );

  useEffect(() => {
    if (accessDenied) {
      setDrawerMode(null);
    }
  }, [accessDenied]);

  useEffect(() => {
    const data = pageQuery.data;
    if (data && pagination.page > 0 && data.page.totalElements <= pagination.page * pagination.size) {
      setPagination(prev => ({...prev, page: Math.max(0, data.page.totalPages - 1)}));
    }
  }, [pageQuery.data, pagination]);

  const handleMonthChange = useCallback((nextMonth: string) => {
    setMonth(nextMonth);
    setQueryState({filters: {}});
    setPagination(prev => ({...prev, page: 0}));
  }, []);

  const closeDrawer = useCallback(() => {
    setDrawerMode(null);
  }, []);

  const refreshAll = useCallback(async () => {
    await Promise.all([
      queryClient.invalidateQueries({
        queryKey: scopedQueryKey(queryScope, [attendancePageUrls.rosters]),
      }),
      queryClient.invalidateQueries({
        queryKey: scopedQueryKey(queryScope, ['attendance', 'period-lock', month]),
      }),
    ]);
  }, [month, queryClient, queryScope]);

  const handleSaveRosters = useCallback(
    async (command: BatchRosterCommand) => {
      const req = operation.begin();
      if (!req) return;
      try {
        const res = await attendanceApi.saveRostersBatch(command, req.signal);
        if (!operation.current(req.signal)) return;
        if (operation.isSelected()) {
          message.success(`已保存 ${res.saved} 条排班记录`);
        }
        setDrawerMode(null);
        await refreshAll();
      } catch (reason: unknown) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(
            resolveApiErrorMessage(reason, t('error.operationFailed', '操作失败，请重试')),
          );
        }
      } finally {
        operation.finish(req);
      }
    },
    [message, operation, refreshAll, t],
  );

  const serverButtons = useMemo<TableButtonProps[]>(
    () => schemaQuery.data?.buttons ?? [],
    [schemaQuery.data?.buttons],
  );

  const canManage = useMemo(
    () => !schemaQuery.error && serverButtons.some(btn => btn.key === 'batchRoster'),
    [schemaQuery.error, serverButtons],
  );

  const lockStatus = lockQuery.data?.status ?? 'OPEN';
  const lockMeta = periodLockMeta(lockStatus);
  const lockLabel =
    lockStatus === 'LOCKED'
      ? t('attendance.lock.LOCKED', '已锁账')
      : t('attendance.lock.OPEN', '未锁账');

  const dates = useMemo(() => {
    const {startDate, endDate} = monthBounds(month);
    return enumerateDates(startDate, endDate);
  }, [month]);

  const pageData =
    pageQuery.data ??
    normalizePage<RosterRowView>({
      content: [],
      totalElements: 0,
      number: pagination.page,
      size: pagination.size,
    });

  const editable = canManage && lockStatus !== 'LOCKED' && !hasActiveOverlay && !busy && selected;

  const openRosterCell = useCallback(
    (row: RosterRowView, cell: RosterCellView) => {
      if (!operation.current() || !operation.isSelected() || operation.isBusy() || hasActiveOverlay) {
        return;
      }
      setDrawerMode({kind: 'rosterCell', row: structuredClone(row), cell: structuredClone(cell)});
    },
    [hasActiveOverlay, operation],
  );

  const columns = useMemo<ColumnsType<RosterRowView>>(() => {
    const baseCols: ColumnsType<RosterRowView> = [
      {
        title: t('attendance.field.employee', '员工'),
        dataIndex: 'userName',
        width: 120,
        fixed: 'left',
        render: (v: string | null | undefined, r: RosterRowView) => (
          <ReferenceLabel value={r.userId} projection={{id: r.userId, label: v || null}} />
        ),
      },
      {
        title: t('attendance.field.department', '部门'),
        dataIndex: 'orgName',
        width: 115,
        fixed: 'left',
        render: (v?: string | null) => v || '—',
      },
      {
        title: '考勤组',
        dataIndex: 'groupName',
        width: 120,
        render: (v?: string | null) => v || '—',
      },
    ];

    const dayCols: ColumnsType<RosterRowView> = dates.map((dateStr, idx) => {
      const {dayNum, weekday} = getRosterWeekdayInfo(dateStr);
      return {
        title: (
          <div style={{textAlign: 'center', lineHeight: 1.2}}>
            <div>{dayNum}</div>
            <div style={{fontSize: 11, opacity: 0.65}}>{`周${weekday}`}</div>
          </div>
        ),
        key: dateStr,
        width: 78,
        align: 'center' as const,
        render: (_: unknown, row: RosterRowView) => {
          const cell =
            row.days[idx]?.workDate === dateStr
              ? row.days[idx]
              : row.days.find(item => item.workDate === dateStr);
          if (!cell) return '—';
          const display = formatRosterCellDisplay(cell, dateStr, editable);
          const handleOpen = () => {
            if (!editable) return;
            openRosterCell(row, cell);
          };
          return (
            <Tooltip title={display.tooltip}>
              <div
                role={editable ? 'button' : undefined}
                tabIndex={editable ? 0 : undefined}
                className={display.className}
                style={display.style}
                onClick={handleOpen}
                onKeyDown={event => {
                  if (editable && (event.key === 'Enter' || event.key === ' ')) {
                    event.preventDefault();
                    handleOpen();
                  }
                }}
              >
                {display.label}
              </div>
            </Tooltip>
          );
        },
      };
    });

    return [...baseCols, ...dayCols];
  }, [dates, editable, openRosterCell, t]);

  const toolbarButtons = useMemo<TableButtonProps[]>(
    () =>
      serverButtons.map(btn => ({
        ...btn,
        disabled:
          btn.disabled ||
          busy ||
          hasActiveOverlay ||
          !selected ||
          lockStatus === 'LOCKED' ||
          pageData.content.length === 0,
      })),
    [busy, hasActiveOverlay, lockStatus, pageData.content.length, selected, serverButtons],
  );

  const toolbarButtonEvents = useMemo(
    () => ({
      batchRoster: () => {
        if (
          !operation.current() ||
          !operation.isSelected() ||
          operation.isBusy() ||
          hasActiveOverlay ||
          lockStatus === 'LOCKED' ||
          pageData.content.length === 0
        ) {
          return;
        }
        setDrawerMode({kind: 'batchRoster', yearMonth: month, rows: pageData.content});
      },
    }),
    [hasActiveOverlay, lockStatus, month, operation, pageData.content],
  );

  const loadError = schemaQuery.error ?? pageQuery.error;

  return (
    <div className="sp-attendance-page">
      {loadError ? (
        <Alert
          type="error"
          showIcon
          title={t('table.loadFail', '加载失败')}
          description={resolveApiErrorMessage(
            loadError,
            t('error.operationFailed', '操作失败，请重试'),
          )}
          action={
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'retry',
                  sort: 0,
                  text: t('table.retry', '重试'),
                  icon: 'ReloadOutlined',
                  onClick: () => {
                    if (schemaQuery.error) {
                      void schemaQuery.refetch();
                    } else {
                      void pageQuery.refetch();
                    }
                  },
                },
              ]}
            />
          }
        />
      ) : null}

      <div className="sp-attendance-table-wrap">
        {schemaQuery.isLoading ? (
          <LoadingPlaceholder />
        ) : querySchema ? (
          <DataTable<RosterRowView>
            fitContainer
            defaultOrder="provided"
            selectable={false}
            rowKey="userId"
            storageKey="attendance.rosters"
            columns={columns}
            dataSource={loadError ? [] : pageData.content}
            loading={pageQuery.isFetching || schemaQuery.isFetching}
            refresh={() => {
              void refreshAll();
            }}
            toolbarExtra={
              <Space size={8} wrap>
                <MonthPeriodBar
                  month={month}
                  disabled={busy}
                  onChange={handleMonthChange}
                  extra={<StatusTag label={`${month} · ${lockLabel}`} tone={lockMeta.tone} />}
                />
                {toolbarButtons.length > 0 ? (
                  <TableActions
                    appearance="toolbar"
                    selectedKeys={[]}
                    selectedRows={[]}
                    buttons={toolbarButtons}
                    onButtonEvents={toolbarButtonEvents}
                  />
                ) : null}
              </Space>
            }
            query={{
              mode: 'remote',
              schema: querySchema,
              state: queryState,
              contextKey: month,
              onChange: next => {
                setQueryState(next);
                setPagination(prev => ({...prev, page: 0}));
              },
            }}
            pagination={{
              ...toPagination(pageData),
              current: pagination.page + 1,
              pageSize: pagination.size,
              showSizeChanger: true,
              onChange: (nextPage, nextSize) => {
                setPagination({page: nextPage - 1, size: nextSize});
              },
            }}
            scroll={{x: 355 + dates.length * 78}}
          />
        ) : null}
      </div>

      <AttendanceDrawers
        mode={drawerMode}
        shifts={shiftsQuery.data ?? EMPTY_SHIFTS}
        groups={groupsQuery.data ?? EMPTY_GROUPS}
        submitting={busy}
        onClose={closeDrawer}
        onSaveRosters={handleSaveRosters}
      />
    </div>
  );
}

export default function RostersPage() {
  return <RostersViewPage key={JSON.stringify(useQueryScope())} />;
}
