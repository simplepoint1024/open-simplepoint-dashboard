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
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {usePageRetention, usePageSelected} from '@simplepoint/shared/page/hooks';
import {useQueryClient} from '@tanstack/react-query';
import {App, Modal, Typography} from 'antd';
import {type Key, useCallback, useEffect, useMemo, useState} from 'react';
import {
  attendanceApi,
  attendancePageUrls,
  type ShiftInput,
  type ShiftType,
  type ShiftView,
} from '@/api/attendance';
import AttendanceDrawers, {type AttendanceDrawerMode} from '../components/AttendanceDrawers';
import {
  enrichShiftTableSchema,
  formatInstant,
  formatMinutesToHours,
  shiftTypeLabel,
} from '../components/status';
import '../components/attendance.css';

const TABLE_NAME = 'attendance-shifts';
const I18N_NAMESPACES = ['attendance', 'table', 'common'];

function ShiftsViewPage() {
  const {t, ensure, locale} = useI18n();
  const {message} = App.useApp();
  const queryClient = useQueryClient();
  const queryScope = useQueryScope();
  const selected = usePageSelected();
  const operation = useOperationScope(attendancePageUrls.shifts);

  useEffect(() => {
    void ensure(I18N_NAMESPACES);
  }, [ensure, locale]);

  const [drawerMode, setDrawerMode] = useState<AttendanceDrawerMode>(null);
  const [deleting, setDeleting] = useState<ShiftView | null>(null);

  const hasActiveOverlay = Boolean(drawerMode) || Boolean(deleting);
  const busy = operation.busy;
  usePageRetention(!hasActiveOverlay && !busy, hasActiveOverlay || busy);

  const closeAllOverlays = useCallback(() => {
    setDrawerMode(null);
    setDeleting(null);
  }, []);

  const refreshTable = useCallback(async () => {
    await queryClient.invalidateQueries({
      queryKey: scopedQueryKey(queryScope, [attendancePageUrls.shifts, TABLE_NAME]),
    });
  }, [queryClient, queryScope]);

  const handleSaveShift = useCallback(
    async (input: ShiftInput) => {
      const req = operation.begin();
      if (!req) return;
      try {
        await attendanceApi.saveShift(input, req.signal);
        if (!operation.current(req.signal)) return;
        if (operation.isSelected()) {
          message.success('班次模板已保存');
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
      await attendanceApi.deleteShift(target.id, req.signal);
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

  const columnOverrides = useMemo<Record<string, SimpleTableColumnOverride<ShiftView>>>(
    () => ({
      code: {width: 125},
      name: {
        width: 180,
        render: (value: unknown, record) => (
          <span>
            <span
              className="sp-attendance-shift-dot"
              style={{backgroundColor: record.color || '#1677ff'}}
            />
            {typeof value === 'string' ? value : record.name}
          </span>
        ),
      },
      shiftType: {
        width: 115,
        render: (value: unknown) => shiftTypeLabel(value as ShiftType),
      },
      startTime: {width: 96},
      endTime: {width: 96},
      crossDay: {
        width: 82,
        render: (value: unknown) =>
          value === true ? (
            <StatusTag label={t('common.yes', '是')} tone="processing" />
          ) : (
            <StatusTag label={t('common.no', '否')} tone="neutral" />
          ),
      },
      breakMinutes: {width: 95},
      standardWorkMinutes: {
        width: 105,
        render: (value: unknown) =>
          formatMinutesToHours(typeof value === 'number' ? value : null),
      },
      graceMinutes: {width: 110},
      earlyGraceMinutes: {width: 110},
      flexMinutes: {width: 110},
      enabled: {
        width: 92,
        render: (value: unknown) =>
          value === true ? (
            <StatusTag label={t('common.enabled', '启用')} tone="success" />
          ) : (
            <StatusTag label={t('common.disabled', '停用')} tone="neutral" />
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
    (button: TableButtonProps, _keys: Key[], rows: ShiftView[]) => {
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
        setDrawerMode({kind: 'shift', editing: null});
      },
      edit: (_keys: Key[], rows: ShiftView[]) => {
        if (
          operation.current() &&
          operation.isSelected() &&
          !operation.isBusy() &&
          !hasActiveOverlay &&
          rows.length === 1 &&
          hasRecordIdentity(rows[0])
        ) {
          setDrawerMode({kind: 'shift', editing: structuredClone(rows[0])});
        }
      },
      delete: (_keys: Key[], rows: ShiftView[]) => {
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
        <SimpleTable<ShiftView>
          baseUrl={attendancePageUrls.shifts}
          name={TABLE_NAME}
          storageKey="attendance.shifts"
          i18nNamespaces={I18N_NAMESPACES}
          schemaStaleTime={30_000}
          rowActions
          allowTabEviction={!hasActiveOverlay && !busy}
          schemaTransform={enrichShiftTableSchema}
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
        onSaveShift={handleSaveShift}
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
                text: t('attendance.action.deleteShift', '删除班次'),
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
            {`确认删除班次「${deleting.name}」？删除前请确保没有考勤组或排班记录正在引用该班次。`}
          </Typography.Paragraph>
        ) : null}
      </Modal>
    </div>
  );
}

export default function ShiftsPage() {
  return <ShiftsViewPage key={JSON.stringify(useQueryScope())} />;
}
