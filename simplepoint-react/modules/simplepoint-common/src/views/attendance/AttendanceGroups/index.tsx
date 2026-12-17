import SimpleTable from '@simplepoint/components/SimpleTable';
import {hasRecordIdentity} from '@simplepoint/components/SimpleTable/recordIdentity';
import type {SimpleTableColumnOverride} from '@simplepoint/components/SimpleTable/types';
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
  type AttendanceGroupInput,
  type AttendanceGroupView,
  type SchedulingMode,
  type ShiftView,
} from '@/api/attendance';
import AttendanceDrawers, {type AttendanceDrawerMode} from '../components/AttendanceDrawers';
import {enrichGroupTableSchema, formatInstant} from '../components/status';
import '../components/attendance.css';

const TABLE_NAME = 'attendance-groups';
const I18N_NAMESPACES = ['attendance', 'table', 'common'];
const EMPTY_SHIFTS: ShiftView[] = [];

function AttendanceGroupsViewPage() {
  const {t, ensure, locale} = useI18n();
  const {message} = App.useApp();
  const queryClient = useQueryClient();
  const queryScope = useQueryScope();
  const selected = usePageSelected();
  const operation = useOperationScope(attendancePageUrls.groups);

  useEffect(() => {
    void ensure(I18N_NAMESPACES);
  }, [ensure, locale]);

  const [drawerMode, setDrawerMode] = useState<AttendanceDrawerMode>(null);
  const [deleting, setDeleting] = useState<AttendanceGroupView | null>(null);

  const hasActiveOverlay = Boolean(drawerMode) || Boolean(deleting);
  const busy = operation.busy;
  usePageRetention(!hasActiveOverlay && !busy, hasActiveOverlay || busy);

  // Fetch shift options lazily only when the user opens the create/edit group drawer.
  const shiftsQuery = useOwnedData(
    ['attendance', 'group-shifts'],
    ({signal}) => attendanceApi.shifts(signal),
    {enabled: drawerMode?.kind === 'group', retry: false},
  );

  const closeAllOverlays = useCallback(() => {
    setDrawerMode(null);
    setDeleting(null);
  }, []);

  const refreshTable = useCallback(async () => {
    await queryClient.invalidateQueries({
      queryKey: scopedQueryKey(queryScope, [attendancePageUrls.groups, TABLE_NAME]),
    });
  }, [queryClient, queryScope]);

  const handleSaveGroup = useCallback(
    async (input: AttendanceGroupInput) => {
      const req = operation.begin();
      if (!req) return;
      try {
        await attendanceApi.saveGroup(input, req.signal);
        if (!operation.current(req.signal)) return;
        if (operation.isSelected()) {
          message.success('考勤组策略已保存');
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

  const handleConfirmDelete = useCallback(async () => {
    if (!deleting) return;
    const target = deleting;
    const req = operation.begin();
    if (!req) return;
    try {
      await attendanceApi.deleteGroup(target.id, req.signal);
      if (!operation.current(req.signal)) return;
      if (operation.isSelected()) {
        message.success(t('table.deleteSuccess', '删除成功'));
      }
      setDeleting(null);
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
  }, [deleting, message, operation, refreshTable, t]);

  const columnOverrides = useMemo<Record<string, SimpleTableColumnOverride<AttendanceGroupView>>>(
    () => ({
      name: {
        width: 200,
        render: (value: unknown, record) => (
          <Space size={6}>
            <span>{typeof value === 'string' ? value : record.name}</span>
            {record.defaultGroup ? <StatusTag label="默认组" tone="processing" /> : null}
          </Space>
        ),
      },
      defaultShiftName: {
        width: 135,
        render: (value: unknown) => (typeof value === 'string' && value ? value : '—'),
      },
      schedulingMode: {
        width: 120,
        render: (value: unknown) => {
          const mode = value as SchedulingMode;
          return (
            <StatusTag
              label={mode === 'ROSTER' ? '多班排班制' : '固定班制'}
              tone={mode === 'ROSTER' ? 'processing' : 'neutral'}
            />
          );
        },
      },
      workCalendarCode: {
        width: 125,
        render: (value: unknown) => (typeof value === 'string' && value ? value : '默认周末'),
      },
      timeZone: {width: 135},
      shiftStartTime: {width: 96},
      shiftEndTime: {width: 96},
      graceMinutes: {width: 110},
      allowFieldWork: {
        width: 105,
        render: (value: unknown) =>
          value === true ? (
            <StatusTag label="允许外勤" tone="success" />
          ) : (
            <StatusTag label="禁止外勤" tone="neutral" />
          ),
      },
      requireFieldWorkPhoto: {
        width: 96,
        render: (value: unknown) =>
          value === true ? (
            <StatusTag label={t('common.yes', '是')} tone="processing" />
          ) : (
            <StatusTag label={t('common.no', '否')} tone="neutral" />
          ),
      },
      rejectMockLocation: {
        width: 105,
        render: (value: unknown) =>
          value === true ? (
            <StatusTag label="防作弊" tone="processing" />
          ) : (
            <StatusTag label="宽松" tone="neutral" />
          ),
      },
      geofences: {
        width: 105,
        render: (value: unknown) => (Array.isArray(value) ? `${value.length} 个` : '0 个'),
      },
      wifiWhitelist: {
        width: 105,
        render: (value: unknown) => (Array.isArray(value) ? `${value.length} 个` : '0 个'),
      },
      departmentIds: {
        width: 100,
        render: (value: unknown) => (Array.isArray(value) ? `${value.length} 个` : '0 个'),
      },
      memberUserIds: {
        width: 100,
        render: (value: unknown) => (Array.isArray(value) ? `${value.length} 人` : '0 人'),
      },
      defaultGroup: {
        width: 90,
        render: (value: unknown) =>
          value === true ? (
            <StatusTag label={t('common.yes', '是')} tone="processing" />
          ) : (
            <StatusTag label={t('common.no', '否')} tone="neutral" />
          ),
      },
      createdAt: {
        width: 170,
        render: (value: unknown) =>
          formatInstant(typeof value === 'string' ? value : null, locale),
      },
      updatedAt: {
        width: 170,
        render: (value: unknown) =>
          formatInstant(typeof value === 'string' ? value : null, locale),
      },
    }),
    [locale, t],
  );

  const isButtonDisabled = useCallback(
    (button: TableButtonProps, _keys: Key[], rows: AttendanceGroupView[]) => {
      if (hasActiveOverlay || busy || !operation.selected) {
        return true;
      }
      if (button.key === 'edit' || button.key === 'delete') {
        return rows.length !== 1 || !hasRecordIdentity(rows[0]);
      }
      return false;
    },
    [busy, hasActiveOverlay, operation.selected],
  );

  const customButtonEvents = useMemo(
    () => ({
      add: () => {
        if (
          !operation.current() ||
          !operation.isSelected() ||
          operation.isBusy() ||
          hasActiveOverlay
        ) {
          return;
        }
        setDrawerMode({kind: 'group', editing: null});
      },
      edit: (_keys: Key[], rows: AttendanceGroupView[]) => {
        if (
          operation.current() &&
          operation.isSelected() &&
          !operation.isBusy() &&
          !hasActiveOverlay &&
          rows.length === 1 &&
          hasRecordIdentity(rows[0])
        ) {
          setDrawerMode({kind: 'group', editing: structuredClone(rows[0])});
        }
      },
      delete: (_keys: Key[], rows: AttendanceGroupView[]) => {
        if (
          operation.current() &&
          operation.isSelected() &&
          !operation.isBusy() &&
          !hasActiveOverlay &&
          rows.length === 1 &&
          hasRecordIdentity(rows[0])
        ) {
          setDeleting(structuredClone(rows[0]));
        }
      },
    }),
    [hasActiveOverlay, operation],
  );

  return (
    <div className="sp-attendance-page">
      <div className="sp-attendance-table-wrap">
        <SimpleTable<AttendanceGroupView>
          baseUrl={attendancePageUrls.groups}
          name={TABLE_NAME}
          storageKey="attendance.groups"
          i18nNamespaces={I18N_NAMESPACES}
          schemaStaleTime={30_000}
          rowActions
          allowTabEviction={!hasActiveOverlay && !busy}
          schemaTransform={enrichGroupTableSchema}
          columnOverrides={columnOverrides}
          customButtonEvents={customButtonEvents}
          isButtonDisabled={isButtonDisabled}
          rowSelection={{isRowSelectable: () => !hasActiveOverlay && !busy}}
          onReadAccessDenied={closeAllOverlays}
        />
      </div>

      <AttendanceDrawers
        mode={drawerMode}
        shifts={shiftsQuery.data ?? EMPTY_SHIFTS}
        submitting={busy}
        onClose={closeAllOverlays}
        onSaveGroup={handleSaveGroup}
      />

      <Modal
        open={Boolean(deleting) && selected}
        title={t('table.confirmDeleteTitle', '确认删除')}
        destroyOnHidden
        mask={{closable: false}}
        closable={!busy}
        keyboard={!busy}
        onCancel={() => {
          if (!busy) setDeleting(null);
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
                onClick: () => setDeleting(null),
              },
              {
                key: 'confirmDelete',
                sort: 1,
                type: 'primary',
                danger: true,
                icon: 'DeleteOutlined',
                text: t('attendance.action.deleteGroup', '删除考勤组'),
                loading: busy,
                onClick: () => {
                  void handleConfirmDelete();
                },
              },
            ]}
          />
        }
      >
        {deleting ? (
          <Typography.Paragraph style={{marginBottom: 0}}>
            {`确认删除考勤组「${deleting.name}」？`}
          </Typography.Paragraph>
        ) : null}
      </Modal>
    </div>
  );
}

export default function AttendanceGroupsPage() {
  return <AttendanceGroupsViewPage key={JSON.stringify(useQueryScope())} />;
}
