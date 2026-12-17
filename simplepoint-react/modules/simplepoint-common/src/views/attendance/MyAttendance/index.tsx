import DataTable, {
  type ColumnsType,
  type QuerySchema,
  type TableQueryState,
} from '@simplepoint/components/DataTable';
import {LoadingPlaceholder} from '@simplepoint/components/LoadingFeedback';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {transportFilters} from '@simplepoint/components/Table/query';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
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
import {Alert, App, Card, Descriptions, Space, Tag, Typography} from 'antd';
import {useCallback, useEffect, useMemo, useState} from 'react';
import {
  attendanceApi,
  attendancePageUrls,
  type DailyLedgerView,
  type DailyStatus,
  type PunchType,
} from '@/api/attendance';
import MonthPeriodBar from '../components/MonthPeriodBar';
import {
  buildWebPunchCommand,
  currentYearMonth,
  dailyStatusMeta,
  dayTypeLabel,
  enrichDailyLedgerTableSchema,
  formatEffectiveShiftSummary,
  formatInstant,
  formatMinutesToHours,
  periodLockMeta,
  punchStatusMeta,
} from '../components/status';
import '../components/attendance.css';

const I18N_NAMESPACES = ['attendance', 'table', 'common'];

function MyAttendanceView() {
  const {t, ensure, locale} = useI18n();
  const {message} = App.useApp();
  const queryClient = useQueryClient();
  const queryScope = useQueryScope();
  const selected = usePageSelected();
  const operation = useOperationScope(attendancePageUrls.myMonthly);

  useEffect(() => {
    void ensure(I18N_NAMESPACES);
  }, [ensure, locale]);

  const [month, setMonth] = useState<string>(currentYearMonth);
  const [queryState, setQueryState] = useState<TableQueryState>({filters: {}});
  const [pagination, setPagination] = useState({page: 0, size: DEFAULT_TABLE_PAGE_SIZE});

  usePageRetention(!operation.busy, operation.busy);

  const todayQuery = useOwnedData(
    ['attendance', 'today'],
    ({signal}) => attendanceApi.today(signal),
    {retry: false},
  );

  const summaryQuery = useOwnedData(
    ['attendance', 'my-summary', month],
    ({signal}) => attendanceApi.monthly(month, signal),
    {retry: false},
  );

  const schemaQuery = useSchema(attendancePageUrls.myMonthly, {
    staleTime: 30_000,
    retry: false,
  });

  const statusLabels = useMemo<Record<DailyStatus, string>>(
    () => ({
      NORMAL: t('attendance.status.NORMAL', '正常'),
      LATE: t('attendance.status.LATE', '迟到'),
      EARLY_LEAVE: t('attendance.status.EARLY_LEAVE', '早退'),
      LATE_AND_EARLY: t('attendance.status.LATE_AND_EARLY', '迟到且早退'),
      MISSING_IN: t('attendance.status.MISSING_IN', '缺上班卡'),
      MISSING_OUT: t('attendance.status.MISSING_OUT', '缺下班卡'),
      ABSENT: t('attendance.status.ABSENT', '旷工'),
      LEAVE: t('attendance.status.LEAVE', '请假'),
      BUSINESS_TRIP: t('attendance.status.BUSINESS_TRIP', '出差'),
      FIELD_WORK: t('attendance.status.FIELD_WORK', '外勤'),
      REST: t('attendance.status.REST', '休息'),
      OVERTIME: t('attendance.status.OVERTIME', '加班'),
    }),
    [t],
  );

  const querySchema = useMemo<QuerySchema | undefined>(() => {
    const raw = schemaQuery.data?.schema;
    if (!raw || !raw['x-query']) return undefined;
    return enrichDailyLedgerTableSchema(raw, statusLabels) as unknown as QuerySchema;
  }, [schemaQuery.data?.schema, statusLabels]);

  const pageQuery = useOwnedData(
    [attendancePageUrls.myMonthly, month, queryState, pagination],
    ({signal}) =>
      attendanceApi.queryMyMonthlyPage(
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

  const refreshAll = useCallback(async () => {
    await Promise.all([
      queryClient.invalidateQueries({queryKey: scopedQueryKey(queryScope, ['attendance', 'today'])}),
      queryClient.invalidateQueries({
        queryKey: scopedQueryKey(queryScope, ['attendance', 'my-summary', month]),
      }),
      queryClient.invalidateQueries({
        queryKey: scopedQueryKey(queryScope, [attendancePageUrls.myMonthly]),
      }),
    ]);
  }, [month, queryClient, queryScope]);

  const handleWebPunch = useCallback(
    async (punchType: PunchType) => {
      const req = operation.begin();
      if (!req) return;
      try {
        await attendanceApi.punch(
          buildWebPunchCommand(punchType, todayQuery.data ?? null),
          req.signal,
        );
        if (!operation.current(req.signal)) return;
        if (operation.isSelected()) {
          message.success(
            punchType === 'CHECK_IN'
              ? `${t('attendance.action.checkIn', '上班打卡')} ✓`
              : `${t('attendance.action.checkOut', '下班打卡')} ✓`,
          );
        }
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
    [message, operation, refreshAll, t, todayQuery.data],
  );

  const columns = useMemo<ColumnsType<DailyLedgerView>>(
    () => [
      {title: t('attendance.field.workDate', '考勤日期'), dataIndex: 'workDate', width: 115},
      {title: '班次', dataIndex: 'shiftName', width: 130, render: (v?: string | null) => v || '—'},
      {title: '日类型', dataIndex: 'dayType', width: 100, render: v => dayTypeLabel(v)},
      {
        title: '出勤状态',
        dataIndex: 'status',
        width: 115,
        render: (v: DailyStatus) => {
          const meta = dailyStatusMeta(v);
          return <StatusTag label={statusLabels[v] ?? meta.label} tone={meta.tone} />;
        },
      },
      {
        title: t('attendance.action.checkIn', '上班打卡'),
        dataIndex: 'checkInAt',
        width: 170,
        render: (v?: string | null) => formatInstant(v, locale),
      },
      {
        title: t('attendance.action.checkOut', '下班打卡'),
        dataIndex: 'checkOutAt',
        width: 170,
        render: (v?: string | null) => formatInstant(v, locale),
      },
      {
        title: '工时',
        dataIndex: 'workMinutes',
        width: 90,
        render: (v?: number | null) => formatMinutesToHours(v),
      },
      {title: '迟到(分)', dataIndex: 'lateMinutes', width: 85},
      {title: '早退(分)', dataIndex: 'earlyLeaveMinutes', width: 85},
      {
        title: '加班',
        dataIndex: 'overtimeMinutes',
        width: 85,
        render: (v?: number | null) => formatMinutesToHours(v),
      },
      {title: '请假(天)', dataIndex: 'leaveDays', width: 85},
      {
        title: '备注',
        dataIndex: 'summaryNote',
        width: 180,
        ellipsis: true,
        render: (v?: string | null) => v || '—',
      },
    ],
    [locale, statusLabels, t],
  );

  const today = todayQuery.data ?? null;
  const summary = summaryQuery.data ?? null;
  const lockStatus = summary?.periodLockStatus ?? 'OPEN';
  const lockMeta = periodLockMeta(lockStatus);
  const lockLabel =
    lockStatus === 'LOCKED'
      ? t('attendance.lock.LOCKED', '已锁账')
      : t('attendance.lock.OPEN', '未锁账');

  const pageData =
    pageQuery.data ??
    normalizePage<DailyLedgerView>({
      content: [],
      totalElements: 0,
      number: pagination.page,
      size: pagination.size,
    });

  const fatalError = todayQuery.error ?? schemaQuery.error;
  const loadError = pageQuery.error;

  return (
    <div className="sp-attendance-page">
      <div className="sp-attendance-summary-strip">
        {fatalError ? (
          <Alert
            type="error"
            showIcon
            title={t('table.loadFail', '加载失败')}
            description={resolveApiErrorMessage(
              fatalError,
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
                      void todayQuery.refetch();
                      void schemaQuery.refetch();
                    },
                  },
                ]}
              />
            }
          />
        ) : (
          <Card size="small" className="sp-attendance-card" loading={todayQuery.isLoading}>
            <div className="sp-attendance-toolbar">
              <Space wrap size={10}>
                <Typography.Text strong>
                  今日：{today?.workDate ?? '—'} ({dayTypeLabel(today?.dayType)})
                </Typography.Text>
                <Tag color="blue">考勤组：{today?.group?.name ?? '未分配'}</Tag>
                <Tag color="cyan">班次：{formatEffectiveShiftSummary(today)}</Tag>
                {today?.dailySummary ? (
                  <StatusTag
                    label={
                      statusLabels[today.dailySummary.status] ??
                      dailyStatusMeta(today.dailySummary.status).label
                    }
                    tone={dailyStatusMeta(today.dailySummary.status).tone}
                  />
                ) : null}
              </Space>
              <TableActions
                appearance="toolbar"
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[
                  {
                    key: 'check-in',
                    sort: 0,
                    text: t('attendance.action.checkIn', '上班打卡'),
                    icon: 'LoginOutlined',
                    type: 'primary',
                    disabled: operation.busy || !selected || lockStatus === 'LOCKED',
                  },
                  {
                    key: 'check-out',
                    sort: 1,
                    text: t('attendance.action.checkOut', '下班打卡'),
                    icon: 'LogoutOutlined',
                    disabled: operation.busy || !selected || lockStatus === 'LOCKED',
                  },
                ]}
                onButtonEvents={{
                  'check-in': () => {
                    void handleWebPunch('CHECK_IN');
                  },
                  'check-out': () => {
                    void handleWebPunch('CHECK_OUT');
                  },
                }}
              />
            </div>

            <Descriptions size="small" column={3} style={{marginTop: 10}}>
              <Descriptions.Item label={t('attendance.action.checkIn', '上班打卡')}>
                {today?.checkIn ? (
                  <Space size={6}>
                    <span>{formatInstant(today.checkIn.punchedAt, locale)}</span>
                    <StatusTag
                      label={punchStatusMeta(today.checkIn.status).label}
                      tone={punchStatusMeta(today.checkIn.status).tone}
                    />
                  </Space>
                ) : (
                  '尚未打卡'
                )}
              </Descriptions.Item>
              <Descriptions.Item label={t('attendance.action.checkOut', '下班打卡')}>
                {today?.checkOut ? (
                  <Space size={6}>
                    <span>{formatInstant(today.checkOut.punchedAt, locale)}</span>
                    <StatusTag
                      label={punchStatusMeta(today.checkOut.status).label}
                      tone={punchStatusMeta(today.checkOut.status).tone}
                    />
                  </Space>
                ) : (
                  '尚未打卡'
                )}
              </Descriptions.Item>
              <Descriptions.Item label="本月考勤锁账">
                <StatusTag label={lockLabel} tone={lockMeta.tone} />
              </Descriptions.Item>
            </Descriptions>
          </Card>
        )}
      </div>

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
                    void pageQuery.refetch();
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
          <DataTable<DailyLedgerView>
            fitContainer
            defaultOrder="provided"
            selectable={false}
            rowKey="id"
            storageKey="attendance.my"
            columns={columns}
            dataSource={loadError ? [] : pageData.content}
            loading={pageQuery.isFetching || schemaQuery.isFetching}
            refresh={() => {
              void refreshAll();
            }}
            toolbarExtra={
              <MonthPeriodBar
                month={month}
                disabled={operation.busy}
                onChange={handleMonthChange}
                extra={<StatusTag label={`${month} · ${lockLabel}`} tone={lockMeta.tone} />}
              />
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
            scroll={{x: 1320}}
          />
        ) : null}
      </div>
    </div>
  );
}

export default function MyAttendancePage() {
  return <MyAttendanceView key={JSON.stringify(useQueryScope())} />;
}
