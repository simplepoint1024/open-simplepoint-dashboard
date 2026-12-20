import ReferenceLabel from '@simplepoint/components/ReferenceLabel';
import SimpleTable from '@simplepoint/components/SimpleTable';
import type {
  SimpleTableColumnOverride,
  SimpleTablePageRequest,
} from '@simplepoint/components/SimpleTable/types';
import StatusTag from '@simplepoint/components/StatusTag';
import type {TableButtonProps} from '@simplepoint/components/Table';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {scopedQueryKey} from '@simplepoint/shared/api/queryScope';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useOwnedData} from '@simplepoint/shared/hooks/useOwnedData';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {usePageRetention, usePageSelected} from '@simplepoint/shared/page/hooks';
import {useQueryClient} from '@tanstack/react-query';
import {App, Modal, Space, Typography} from 'antd';
import {type Key, useCallback, useEffect, useMemo, useState} from 'react';
import {
  attendanceApi,
  attendancePageUrls,
  type TeamMonthlySummaryRow,
} from '@/api/attendance';
import AttendanceDrawers, {type AttendanceDrawerMode} from '../components/AttendanceDrawers';
import MonthPeriodBar from '../components/MonthPeriodBar';
import {currentYearMonth, formatInstant, periodLockMeta} from '../components/status';
import '../components/attendance.css';

const TABLE_NAME = 'attendance-team-monthly';
const I18N_NAMESPACES = ['attendance', 'table', 'common'];

function TeamMonthlyViewPage() {
  const {t, ensure, locale} = useI18n();
  const {message} = App.useApp();
  const queryClient = useQueryClient();
  const queryScope = useQueryScope();
  const selected = usePageSelected();
  const operation = useOperationScope(attendancePageUrls.teamMonthly);

  useEffect(() => {
    void ensure(I18N_NAMESPACES);
  }, [ensure, locale]);

  const [month, setMonth] = useState<string>(currentYearMonth);
  const [drawerMode, setDrawerMode] = useState<AttendanceDrawerMode>(null);
  const [lockConfirmOpen, setLockConfirmOpen] = useState(false);

  const hasActiveOverlay = Boolean(drawerMode) || lockConfirmOpen;
  const busy = operation.busy;
  usePageRetention(!hasActiveOverlay && !busy, hasActiveOverlay || busy);

  const lockQuery = useOwnedData(
    ['attendance', 'period-lock', month],
    ({signal}) => attendanceApi.getPeriodLock(month, signal),
    {retry: false},
  );

  const closeAllOverlays = useCallback(() => {
    setDrawerMode(null);
    setLockConfirmOpen(false);
  }, []);

  const refreshAll = useCallback(async () => {
    await Promise.all([
      queryClient.invalidateQueries({
        queryKey: scopedQueryKey(queryScope, [attendancePageUrls.teamMonthly, TABLE_NAME]),
      }),
      queryClient.invalidateQueries({
        queryKey: scopedQueryKey(queryScope, ['attendance', 'period-lock', month]),
      }),
    ]);
  }, [month, queryClient, queryScope]);

  const loadPage = useCallback(
    (request: SimpleTablePageRequest) =>
      attendanceApi.queryTeamMonthlyPage(
        {
          month,
          page: request.page,
          size: request.size,
          filters: request.filters,
          sort: request.sort,
        },
        request.signal,
      ),
    [month],
  );

  const handleConfirmLock = useCallback(async () => {
    const req = operation.begin();
    if (!req) return;
    try {
      await attendanceApi.lockPeriod(month, undefined, req.signal);
      if (!operation.current(req.signal)) return;
      if (operation.isSelected()) {
        message.success(`${month} 考勤已成功锁账`);
      }
      setLockConfirmOpen(false);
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
  }, [message, month, operation, refreshAll, t]);

  const handleUnlockPeriod = useCallback(
    async (yearMonth: string, reason: string) => {
      const req = operation.begin();
      if (!req) return;
      try {
        await attendanceApi.unlockPeriod(yearMonth, reason, req.signal);
        if (!operation.current(req.signal)) return;
        if (operation.isSelected()) {
          message.success(`${yearMonth} 考勤已解锁`);
        }
        setDrawerMode(null);
        await refreshAll();
      } catch (err: unknown) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(
            resolveApiErrorMessage(err, t('error.operationFailed', '操作失败，请重试')),
          );
        }
      } finally {
        operation.finish(req);
      }
    },
    [message, operation, refreshAll, t],
  );

  const handleExportCsv = useCallback(async () => {
    const req = operation.begin();
    if (!req) return;
    try {
      const blob = await attendanceApi.downloadTeamMonthlyCsv({month}, req.signal);
      if (!operation.current(req.signal)) return;
      const url = URL.createObjectURL(blob);
      const link = document.createElement('a');
      link.href = url;
      link.download = `attendance-${month}.csv`;
      link.click();
      URL.revokeObjectURL(url);
    } catch (reason: unknown) {
      if (operation.current(req.signal) && operation.isSelected()) {
        message.error(
          resolveApiErrorMessage(reason, t('error.operationFailed', '操作失败，请重试')),
        );
      }
    } finally {
      operation.finish(req);
    }
  }, [message, month, operation, t]);

  const lockStatus = lockQuery.data?.status ?? 'OPEN';
  const lockMeta = periodLockMeta(lockStatus);
  const lockLabel =
    lockStatus === 'LOCKED'
      ? t('attendance.lock.LOCKED', '已锁账')
      : t('attendance.lock.OPEN', '未锁账');

  const columnOverrides = useMemo<
    Record<string, SimpleTableColumnOverride<TeamMonthlySummaryRow>>
  >(
    () => ({
      userName: {
        width: 120,
        fixed: 'left',
        render: (value: unknown, record) => (
          <ReferenceLabel
            value={record.userId}
            projection={{id: record.userId, label: typeof value === 'string' && value ? value : null}}
          />
        ),
      },
      orgName: {
        width: 125,
        render: (value: unknown) => (typeof value === 'string' && value ? value : '—'),
      },
      groupName: {
        width: 130,
        render: (value: unknown) => (typeof value === 'string' && value ? value : '—'),
      },
      scheduledWorkDays: {width: 85},
      actualWorkDays: {width: 85},
      normalDays: {width: 90},
      lateCount: {width: 85},
      lateMinutes: {width: 90},
      earlyLeaveCount: {width: 85},
      earlyLeaveMinutes: {width: 90},
      missingPunchCount: {width: 75},
      absentDays: {width: 75},
      leaveDays: {width: 85},
      tripDays: {width: 85},
      fieldWorkCount: {width: 85},
      workHours: {width: 95},
      overtimeHours: {width: 90},
      abnormalDays: {
        width: 100,
        render: (value: unknown) => {
          const count = typeof value === 'number' ? value : 0;
          return count > 0 ? (
            <StatusTag label={`${count} 天异常`} tone="warning" />
          ) : (
            <StatusTag label="全勤" tone="success" />
          );
        },
      },
    }),
    [],
  );

  const isButtonVisible = useCallback(
    (button: TableButtonProps) => {
      if (button.key === 'lock') return lockStatus !== 'LOCKED';
      if (button.key === 'unlock') return lockStatus === 'LOCKED';
      return true;
    },
    [lockStatus],
  );

  const isButtonDisabled = useCallback(
    (_button: TableButtonProps, _keys: Key[], _rows: TeamMonthlySummaryRow[]) =>
      hasActiveOverlay || busy || !operation.selected,
    [busy, hasActiveOverlay, operation.selected],
  );

  const customButtonEvents = useMemo(
    () => ({
      lock: () => {
        if (
          !operation.current() ||
          !operation.isSelected() ||
          operation.isBusy() ||
          hasActiveOverlay
        ) {
          return;
        }
        setLockConfirmOpen(true);
      },
      unlock: () => {
        if (
          !operation.current() ||
          !operation.isSelected() ||
          operation.isBusy() ||
          hasActiveOverlay
        ) {
          return;
        }
        setDrawerMode({kind: 'unlock', yearMonth: month});
      },
      export: () => {
        void handleExportCsv();
      },
    }),
    [handleExportCsv, hasActiveOverlay, month, operation],
  );

  return (
    <div className="sp-attendance-page">
      <div className="sp-attendance-period-bar">
        <MonthPeriodBar
          month={month}
          disabled={busy}
          onChange={setMonth}
          extra={
            <Space size={8} wrap>
              <StatusTag label={`${month} · ${lockLabel}`} tone={lockMeta.tone} />
              {lockQuery.data?.lockedAt ? (
                <Typography.Text type="secondary">
                  {`锁账时间：${formatInstant(lockQuery.data.lockedAt, locale)}`}
                </Typography.Text>
              ) : null}
            </Space>
          }
        />
      </div>

      <div className="sp-attendance-table-wrap">
        <SimpleTable<TeamMonthlySummaryRow>
          baseUrl={attendancePageUrls.teamMonthly}
          name={TABLE_NAME}
          storageKey="attendance.team-monthly"
          i18nNamespaces={I18N_NAMESPACES}
          schemaStaleTime={30_000}
          queryContext={month}
          loadPage={loadPage}
          allowTabEviction={!hasActiveOverlay && !busy}
          columnOverrides={columnOverrides}
          isButtonVisible={isButtonVisible}
          isButtonDisabled={isButtonDisabled}
          customButtonEvents={customButtonEvents}
          rowSelection={{isRowSelectable: () => !hasActiveOverlay && !busy}}
          onReadAccessDenied={closeAllOverlays}
        />
      </div>

      <AttendanceDrawers
        mode={drawerMode}
        submitting={busy}
        onClose={closeAllOverlays}
        onUnlockPeriod={handleUnlockPeriod}
      />

      <Modal
        open={lockConfirmOpen && selected}
        title={t('attendance.action.lockPeriod', '锁定本月考勤')}
        destroyOnHidden
        mask={{closable: false}}
        closable={!busy}
        keyboard={!busy}
        onCancel={() => {
          if (!busy) setLockConfirmOpen(false);
        }}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'cancel',
                sort: 0,
                text: t('cancel', '取消'),
                disabled: busy,
                onClick: () => setLockConfirmOpen(false),
              },
              {
                key: 'confirmLock',
                sort: 1,
                type: 'primary',
                icon: 'LockOutlined',
                text: t('attendance.action.lockPeriod', '锁定本月考勤'),
                loading: busy,
                onClick: () => {
                  void handleConfirmLock();
                },
              },
            ]}
          />
        }
      >
        <Typography.Paragraph style={{marginBottom: 0}}>
          {`确认锁定 ${month} 考勤周期？锁账后将禁止该月打卡、排班修改及假勤重算，供薪资核算归档使用。`}
        </Typography.Paragraph>
      </Modal>
    </div>
  );
}

export default function TeamMonthlyPage() {
  return <TeamMonthlyViewPage key={JSON.stringify(useQueryScope())} />;
}
