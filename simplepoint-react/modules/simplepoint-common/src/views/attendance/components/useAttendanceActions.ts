import {App} from 'antd';
import {useCallback, useState} from 'react';
import {
  attendanceApi,
  type AdjustmentInput,
  type AttendanceGroupInput,
  type AttendanceGroupView,
  type BatchRosterCommand,
  type PunchType,
  type ShiftInput,
  type ShiftView,
  type TeamMonthlySummaryRow,
  type TodayAttendanceView,
} from '@/api/attendance';
import {
  buildWebPunchCommand,
  exportTeamMonthlyCsv,
  extractErrorMessage,
  monthBounds,
} from './status';

type UseAttendanceActionsParams = {
  month: string;
  onCloseDrawer: () => void;
  onReload: () => void;
};

export function useAttendanceActions({
  month,
  onCloseDrawer,
  onReload,
}: UseAttendanceActionsParams) {
  const {message, modal} = App.useApp();
  const [busy, setBusy] = useState(false);

  const handleWebPunch = useCallback(
    async (punchType: PunchType, today: TodayAttendanceView | null) => {
      if (busy) return;
      setBusy(true);
      try {
        await attendanceApi.punch(buildWebPunchCommand(punchType, today));
        message.success(punchType === 'CHECK_IN' ? '上班打卡成功' : '下班打卡成功');
        onReload();
      } catch (err: unknown) {
        message.error(extractErrorMessage(err, '打卡失败'));
      } finally {
        setBusy(false);
      }
    },
    [busy, message, onReload],
  );

  const handleRecalculate = useCallback(async () => {
    if (busy) return;
    setBusy(true);
    try {
      const {startDate, endDate} = monthBounds(month);
      const res = await attendanceApi.recalculateDaily({startDate, endDate});
      message.success(`已完成 ${month} 考勤重算，更新 ${res.recalculated} 条日明细`);
      onReload();
    } catch (err: unknown) {
      message.error(extractErrorMessage(err, '重算失败'));
    } finally {
      setBusy(false);
    }
  }, [busy, month, message, onReload]);

  const handleDispatchReminders = useCallback(async () => {
    if (busy) return;
    setBusy(true);
    try {
      const res = await attendanceApi.dispatchReminders();
      message.success(`已检查 ${res.checkedUsers} 人，发出 ${res.remindersSent} 条缺卡提醒`);
    } catch (err: unknown) {
      message.error(extractErrorMessage(err, '发送缺卡提醒失败'));
    } finally {
      setBusy(false);
    }
  }, [busy, message]);

  const handleLockPeriod = useCallback(() => {
    modal.confirm({
      title: `确认锁定 ${month} 考勤周期？`,
      content: '锁账后将禁止该月打卡、排班修改及假勤重算，供薪资核算归档使用。',
      onOk: async () => {
        setBusy(true);
        try {
          await attendanceApi.lockPeriod(month);
          message.success(`${month} 考勤已成功锁账`);
          onReload();
        } catch (err: unknown) {
          message.error(extractErrorMessage(err, '锁账失败'));
        } finally {
          setBusy(false);
        }
      },
    });
  }, [modal, month, message, onReload]);

  const handleSaveShift = useCallback(
    async (input: ShiftInput) => {
      setBusy(true);
      try {
        await attendanceApi.saveShift(input);
        message.success('班次模板已保存');
        onCloseDrawer();
        onReload();
      } catch (err: unknown) {
        message.error(extractErrorMessage(err, '保存班次失败'));
      } finally {
        setBusy(false);
      }
    },
    [message, onCloseDrawer, onReload],
  );

  const handleDeleteShift = useCallback(
    (shift: ShiftView) => {
      modal.confirm({
        title: `确认删除班次「${shift.name}」？`,
        content: '删除前请确保没有考勤组或排班记录正在引用该班次。',
        onOk: async () => {
          setBusy(true);
          try {
            await attendanceApi.deleteShift(shift.id);
            message.success('班次已删除');
            onReload();
          } catch (err: unknown) {
            message.error(extractErrorMessage(err, '删除班次失败'));
          } finally {
            setBusy(false);
          }
        },
      });
    },
    [modal, message, onReload],
  );

  const handleSaveGroup = useCallback(
    async (input: AttendanceGroupInput) => {
      setBusy(true);
      try {
        await attendanceApi.saveGroup(input);
        message.success('考勤组策略已保存');
        onCloseDrawer();
        onReload();
      } catch (err: unknown) {
        message.error(extractErrorMessage(err, '保存考勤组失败'));
      } finally {
        setBusy(false);
      }
    },
    [message, onCloseDrawer, onReload],
  );

  const handleDeleteGroup = useCallback(
    (group: AttendanceGroupView) => {
      modal.confirm({
        title: `确认删除考勤组「${group.name}」？`,
        onOk: async () => {
          setBusy(true);
          try {
            await attendanceApi.deleteGroup(group.id);
            message.success('考勤组已删除');
            onReload();
          } catch (err: unknown) {
            message.error(extractErrorMessage(err, '删除考勤组失败'));
          } finally {
            setBusy(false);
          }
        },
      });
    },
    [modal, message, onReload],
  );

  const handleSaveRosters = useCallback(
    async (command: BatchRosterCommand) => {
      setBusy(true);
      try {
        const res = await attendanceApi.saveRostersBatch(command);
        message.success(`已保存 ${res.saved} 条排班记录`);
        onCloseDrawer();
        onReload();
      } catch (err: unknown) {
        message.error(extractErrorMessage(err, '保存排班失败'));
      } finally {
        setBusy(false);
      }
    },
    [message, onCloseDrawer, onReload],
  );

  const handleUnlockPeriod = useCallback(
    async (yearMonth: string, reason: string) => {
      setBusy(true);
      try {
        await attendanceApi.unlockPeriod(yearMonth, reason);
        message.success(`${yearMonth} 考勤已解锁`);
        onCloseDrawer();
        onReload();
      } catch (err: unknown) {
        message.error(extractErrorMessage(err, '解锁失败'));
      } finally {
        setBusy(false);
      }
    },
    [message, onCloseDrawer, onReload],
  );

  const handleApplyAdjustment = useCallback(
    async (input: AdjustmentInput) => {
      setBusy(true);
      try {
        await attendanceApi.applyAdjustment(input);
        message.success('考勤调整已生效并重算相关日期');
        onCloseDrawer();
        onReload();
      } catch (err: unknown) {
        message.error(extractErrorMessage(err, '登记考勤调整失败'));
      } finally {
        setBusy(false);
      }
    },
    [message, onCloseDrawer, onReload],
  );

  const handleExportMonthlyCsv = useCallback(
    async (keyword: string, fallbackRows: ReadonlyArray<TeamMonthlySummaryRow>) => {
      setBusy(true);
      try {
        const blob = await attendanceApi.downloadTeamMonthlyCsv({
          month,
          keyword: keyword.trim() || undefined,
        });
        const url = URL.createObjectURL(blob);
        const link = document.createElement('a');
        link.href = url;
        link.download = `attendance-${month}.csv`;
        link.click();
        URL.revokeObjectURL(url);
      } catch {
        exportTeamMonthlyCsv(month, fallbackRows);
      } finally {
        setBusy(false);
      }
    },
    [month],
  );

  return {
    busy,
    handleWebPunch,
    handleRecalculate,
    handleDispatchReminders,
    handleLockPeriod,
    handleSaveShift,
    handleDeleteShift,
    handleSaveGroup,
    handleDeleteGroup,
    handleSaveRosters,
    handleUnlockPeriod,
    handleApplyAdjustment,
    handleExportMonthlyCsv,
  };
}
