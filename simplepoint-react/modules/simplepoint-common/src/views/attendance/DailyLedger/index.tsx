import ReferenceLabel from '@simplepoint/components/ReferenceLabel';
import SimpleTable from '@simplepoint/components/SimpleTable';
import type {
  SimpleTableColumnOverride,
  SimpleTablePageRequest,
} from '@simplepoint/components/SimpleTable/types';
import StatusTag from '@simplepoint/components/StatusTag';
import type {TableButtonProps} from '@simplepoint/components/Table';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {scopedQueryKey} from '@simplepoint/shared/api/queryScope';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import type {TableSchema} from '@simplepoint/shared/hooks/useSchema';
import {usePageRetention} from '@simplepoint/shared/page/hooks';
import {useQueryClient} from '@tanstack/react-query';
import {App} from 'antd';
import {type Key, useCallback, useEffect, useMemo, useState} from 'react';
import {
  attendanceApi,
  attendancePageUrls,
  type AdjustmentInput,
  type DailyLedgerView,
  type DailyStatus,
  type DayType,
} from '@/api/attendance';
import AttendanceDrawers, {type AttendanceDrawerMode} from '../components/AttendanceDrawers';
import MonthPeriodBar from '../components/MonthPeriodBar';
import {
  currentYearMonth,
  dailyStatusMeta,
  dayTypeLabel,
  enrichDailyLedgerTableSchema,
  formatInstant,
  formatMinutesToHours,
  monthBounds,
} from '../components/status';
import '../components/attendance.css';

const TABLE_NAME = 'attendance-daily';
const I18N_NAMESPACES = ['attendance', 'table', 'common'];

function DailyLedgerViewPage() {
  const {t, ensure, locale} = useI18n();
  const {message} = App.useApp();
  const queryClient = useQueryClient();
  const queryScope = useQueryScope();
  const operation = useOperationScope(attendancePageUrls.daily);

  useEffect(() => {
    void ensure(I18N_NAMESPACES);
  }, [ensure, locale]);

  const [month, setMonth] = useState<string>(currentYearMonth);
  const [drawerMode, setDrawerMode] = useState<AttendanceDrawerMode>(null);

  const hasActiveOverlay = Boolean(drawerMode);
  const busy = operation.busy;
  usePageRetention(!hasActiveOverlay && !busy, hasActiveOverlay || busy);

  const closeAllOverlays = useCallback(() => {
    setDrawerMode(null);
  }, []);

  const refreshTable = useCallback(async () => {
    await queryClient.invalidateQueries({
      queryKey: scopedQueryKey(queryScope, [attendancePageUrls.daily, TABLE_NAME]),
    });
  }, [queryClient, queryScope]);

  const loadPage = useCallback(
    (request: SimpleTablePageRequest) =>
      attendanceApi.queryDailyPage(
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

  const schemaTransform = useCallback(
    (schema: TableSchema) => enrichDailyLedgerTableSchema(schema, statusLabels),
    [statusLabels],
  );

  const handleRecalculate = useCallback(async () => {
    const req = operation.begin();
    if (!req) return;
    try {
      const {startDate, endDate} = monthBounds(month);
      const res = await attendanceApi.recalculateDaily({startDate, endDate}, req.signal);
      if (!operation.current(req.signal)) return;
      if (operation.isSelected()) {
        message.success(`已完成 ${month} 考勤重算，更新 ${res.recalculated} 条日明细`);
      }
      await refreshTable();
    } catch (reason: unknown) {
      if (operation.current(req.signal) && operation.isSelected()) {
        message.error(
          resolveApiErrorMessage(reason, t('error.operationFailed', '操作失败，请重试')),
        );
      }
    } finally {
      operation.finish(req);
    }
  }, [message, month, operation, refreshTable, t]);

  const handleDispatchReminders = useCallback(async () => {
    const req = operation.begin();
    if (!req) return;
    try {
      const res = await attendanceApi.dispatchReminders(undefined, req.signal);
      if (!operation.current(req.signal)) return;
      if (operation.isSelected()) {
        message.success(`已检查 ${res.checkedUsers} 人，发出 ${res.remindersSent} 条缺卡提醒`);
      }
    } catch (reason: unknown) {
      if (operation.current(req.signal) && operation.isSelected()) {
        message.error(
          resolveApiErrorMessage(reason, t('error.operationFailed', '操作失败，请重试')),
        );
      }
    } finally {
      operation.finish(req);
    }
  }, [message, operation, t]);

  const handleApplyAdjustment = useCallback(
    async (input: AdjustmentInput) => {
      const req = operation.begin();
      if (!req) return;
      try {
        await attendanceApi.applyAdjustment(input, req.signal);
        if (!operation.current(req.signal)) return;
        if (operation.isSelected()) {
          message.success('考勤调整已生效并重算相关日期');
        }
        setDrawerMode(null);
        await refreshTable();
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
    [message, operation, refreshTable, t],
  );

  const columnOverrides = useMemo<Record<string, SimpleTableColumnOverride<DailyLedgerView>>>(
    () => ({
      workDate: {width: 112, fixed: 'left'},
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
        width: 120,
        render: (value: unknown) => (typeof value === 'string' && value ? value : '—'),
      },
      groupName: {
        width: 130,
        render: (value: unknown) => (typeof value === 'string' && value ? value : '—'),
      },
      shiftName: {
        width: 125,
        render: (value: unknown) => (typeof value === 'string' && value ? value : '—'),
      },
      dayType: {
        width: 100,
        render: (value: unknown) => dayTypeLabel(value as DayType),
      },
      status: {
        width: 112,
        render: (value: unknown) => {
          const code = value as DailyStatus;
          const meta = dailyStatusMeta(code);
          return <StatusTag label={statusLabels[code] ?? meta.label} tone={meta.tone} />;
        },
      },
      abnormal: {
        width: 90,
        render: (value: unknown) =>
          value === true ? (
            <StatusTag label={t('common.yes', '是')} tone="warning" />
          ) : (
            <StatusTag label={t('common.no', '否')} tone="success" />
          ),
      },
      checkInAt: {
        width: 165,
        render: (value: unknown) =>
          formatInstant(typeof value === 'string' ? value : null, locale),
      },
      checkOutAt: {
        width: 165,
        render: (value: unknown) =>
          formatInstant(typeof value === 'string' ? value : null, locale),
      },
      lateMinutes: {width: 85},
      earlyLeaveMinutes: {width: 85},
      workMinutes: {
        width: 88,
        render: (value: unknown) =>
          formatMinutesToHours(typeof value === 'number' ? value : null),
      },
      overtimeMinutes: {
        width: 88,
        render: (value: unknown) =>
          formatMinutesToHours(typeof value === 'number' ? value : null),
      },
      leaveDays: {width: 85},
      tripDays: {width: 85},
      fieldWorkCount: {width: 85},
      missingPunchCount: {width: 85},
      summaryNote: {
        width: 180,
        ellipsis: true,
        render: (value: unknown) => (typeof value === 'string' && value ? value : '—'),
      },
      recalculatedAt: {
        width: 165,
        render: (value: unknown) =>
          formatInstant(typeof value === 'string' ? value : null, locale),
      },
    }),
    [locale, statusLabels, t],
  );

  const customButtonEvents = useMemo(
    () => ({
      recalculate: () => {
        void handleRecalculate();
      },
      adjustment: (_keys: Key[], rows: DailyLedgerView[]) => {
        if (
          !operation.current() ||
          !operation.isSelected() ||
          operation.isBusy() ||
          hasActiveOverlay
        ) {
          return;
        }
        const selectedRow = rows[0];
        setDrawerMode({
          kind: 'adjustment',
          defaultUserId: selectedRow?.userId,
          defaultDate: selectedRow?.workDate,
        });
      },
      dispatchReminders: () => {
        void handleDispatchReminders();
      },
    }),
    [handleDispatchReminders, handleRecalculate, hasActiveOverlay, operation],
  );

  const isButtonDisabled = useCallback(
    (_button: TableButtonProps, _keys: Key[], _rows: DailyLedgerView[]) =>
      hasActiveOverlay || busy || !operation.selected,
    [busy, hasActiveOverlay, operation.selected],
  );

  return (
    <div className="sp-attendance-page">
      <div className="sp-attendance-period-bar">
        <MonthPeriodBar month={month} disabled={busy} onChange={setMonth} />
      </div>

      <div className="sp-attendance-table-wrap">
        <SimpleTable<DailyLedgerView>
          baseUrl={attendancePageUrls.daily}
          name={TABLE_NAME}
          storageKey="attendance.daily"
          i18nNamespaces={I18N_NAMESPACES}
          schemaStaleTime={30_000}
          queryContext={month}
          loadPage={loadPage}
          allowTabEviction={!hasActiveOverlay && !busy}
          schemaTransform={schemaTransform}
          columnOverrides={columnOverrides}
          customButtonEvents={customButtonEvents}
          isButtonDisabled={isButtonDisabled}
          rowSelection={{isRowSelectable: () => !hasActiveOverlay && !busy}}
          onReadAccessDenied={closeAllOverlays}
        />
      </div>

      <AttendanceDrawers
        mode={drawerMode}
        submitting={busy}
        onClose={closeAllOverlays}
        onApplyAdjustment={handleApplyAdjustment}
      />
    </div>
  );
}

export default function DailyLedgerPage() {
  return <DailyLedgerViewPage key={JSON.stringify(useQueryScope())} />;
}
