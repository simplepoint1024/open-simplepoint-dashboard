import {
  Alert,
  App,
  Card,
  Descriptions,
  Input,
  Segmented,
  Space,
  Spin,
  Statistic,
  Switch,
  Tabs,
  Tag,
  Tooltip,
  Typography,
} from 'antd';
import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import type {TableButtonProps} from '@simplepoint/components/Table';
import {
  EMPTY_QUERY_SCOPE,
  getQueryScopeSnapshot,
  subscribeQueryScope,
} from '@simplepoint/shared/api/queryScope';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {DEFAULT_TABLE_PAGE_SIZE} from '@simplepoint/shared/types/pagination';
import {useCallback, useEffect, useMemo, useState, useSyncExternalStore} from 'react';
import {
  attendanceApi,
  type AdjustmentInput,
  type AttendanceCapabilities,
  type AttendanceGroupInput,
  type AttendanceGroupView,
  type BatchRosterCommand,
  type DailyLedgerView,
  type DailyStatus,
  type MonthlyRosterView,
  type MonthlySummaryView,
  type PunchAuditView,
  type PunchType,
  type RosterRowView,
  type ShiftInput,
  type ShiftView,
  type TeamMonthlySummaryRow,
  type TeamMonthlySummaryView,
  type TodayAttendanceView,
} from '@/api/attendance';
import AttendanceDrawers, {type AttendanceDrawerMode} from '../components/AttendanceDrawers';
import {
  currentYearMonth,
  dailyStatusMeta,
  dayTypeLabel,
  exportTeamMonthlyCsv,
  formatInstant,
  formatMinutesToHours,
  monthBounds,
  periodLockMeta,
  punchStatusMeta,
  shiftTypeLabel,
  shiftYearMonth,
} from '../components/status';
import '../components/attendance.css';

type TabKey = 'my' | 'daily' | 'punches' | 'monthly' | 'shiftsRoster' | 'groups';

const AttendancePage = () => {
  const scope = useSyncExternalStore(
    subscribeQueryScope,
    getQueryScopeSnapshot,
    () => EMPTY_QUERY_SCOPE,
  );
  return <AttendanceWorkspace key={scope} scope={scope} />;
};

const AttendanceWorkspace = ({scope}: {scope: string}) => {
  const {t, locale, ensure} = useI18n();
  const {message, modal} = App.useApp();

  useEffect(() => {
    void ensure(['attendance', 'table', 'common']);
  }, [ensure]);

  const [capabilities, setCapabilities] = useState<AttendanceCapabilities | null>(null);
  const [capLoading, setCapLoading] = useState(true);
  const [capError, setCapError] = useState<string | null>(null);
  const [activeTab, setActiveTab] = useState<TabKey>('my');
  const [month, setMonth] = useState<string>(currentYearMonth);
  const [reloadNonce, setReloadNonce] = useState(0);
  const [busy, setBusy] = useState(false);
  const [drawerMode, setDrawerMode] = useState<AttendanceDrawerMode>(null);

  // My Attendance
  const [today, setToday] = useState<TodayAttendanceView | null>(null);
  const [myMonthly, setMyMonthly] = useState<MonthlySummaryView | null>(null);
  const [myLoading, setMyLoading] = useState(false);

  // Daily Ledger
  const [dailyStatusFilter, setDailyStatusFilter] = useState<'ALL' | DailyStatus>('ALL');
  const [abnormalOnly, setAbnormalOnly] = useState(false);
  const [dailyPage, setDailyPage] = useState(0);
  const [dailySize, setDailySize] = useState(DEFAULT_TABLE_PAGE_SIZE);
  const [dailyRows, setDailyRows] = useState<DailyLedgerView[]>([]);
  const [dailyTotal, setDailyTotal] = useState(0);
  const [dailyLoading, setDailyLoading] = useState(false);

  // Raw Punch Audit
  const [punchOutOfRangeOnly, setPunchOutOfRangeOnly] = useState(false);
  const [punchPage, setPunchPage] = useState(0);
  const [punchSize, setPunchSize] = useState(DEFAULT_TABLE_PAGE_SIZE);
  const [punchRows, setPunchRows] = useState<PunchAuditView[]>([]);
  const [punchTotal, setPunchTotal] = useState(0);
  const [punchLoading, setPunchLoading] = useState(false);

  // Team Monthly
  const [teamKeyword, setTeamKeyword] = useState('');
  const [teamMonthly, setTeamMonthly] = useState<TeamMonthlySummaryView | null>(null);
  const [teamLoading, setTeamLoading] = useState(false);

  // Shifts & Roster
  const [shifts, setShifts] = useState<ShiftView[]>([]);
  const [roster, setRoster] = useState<MonthlyRosterView | null>(null);
  const [rosterLoading, setRosterLoading] = useState(false);

  // Groups
  const [groups, setGroups] = useState<AttendanceGroupView[]>([]);
  const [groupsLoading, setGroupsLoading] = useState(false);

  const triggerReload = useCallback(() => setReloadNonce(n => n + 1), []);

  // Load capabilities
  useEffect(() => {
    const controller = new AbortController();
    setCapLoading(true);
    setCapError(null);
    attendanceApi
      .capabilities(controller.signal)
      .then(data => {
        if (!controller.signal.aborted) setCapabilities(data);
      })
      .catch(err => {
        if (!controller.signal.aborted) {
          setCapError(err?.message || '无法加载考勤能力配置，请确认已切换到企业组织工作空间。');
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setCapLoading(false);
      });
    return () => controller.abort();
  }, [scope]);

  // Load shifts & groups baseline whenever admin capabilities available
  useEffect(() => {
    if (!capabilities || (!capabilities.canManageGroups && !capabilities.canViewTeam)) return;
    const controller = new AbortController();
    Promise.all([
      attendanceApi.shifts(controller.signal).catch(() => []),
      attendanceApi.groups(controller.signal).catch(() => []),
    ]).then(([shiftList, groupList]) => {
      if (controller.signal.aborted) return;
      setShifts(shiftList);
      setGroups(groupList);
    });
    return () => controller.abort();
  }, [capabilities, reloadNonce]);

  // Tab 1: My attendance
  useEffect(() => {
    if (!capabilities || activeTab !== 'my') return;
    const controller = new AbortController();
    setMyLoading(true);
    Promise.all([
      attendanceApi.today(controller.signal),
      attendanceApi.monthly(month, controller.signal),
    ])
      .then(([todayData, monthlyData]) => {
        if (controller.signal.aborted) return;
        setToday(todayData);
        setMyMonthly(monthlyData);
      })
      .catch(err => {
        if (!controller.signal.aborted) {
          message.error(err?.message || '加载个人考勤失败');
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setMyLoading(false);
      });
    return () => controller.abort();
  }, [capabilities, activeTab, month, reloadNonce, message]);

  // Tab 2: Daily ledger
  useEffect(() => {
    if (!capabilities || (!capabilities.canViewTeam && !capabilities.canManageGroups) || activeTab !== 'daily') {
      return;
    }
    const controller = new AbortController();
    const {startDate, endDate} = monthBounds(month);
    setDailyLoading(true);
    attendanceApi
      .listDaily(
        {
          startDate,
          endDate,
          status: dailyStatusFilter === 'ALL' ? undefined : dailyStatusFilter,
          abnormalOnly,
          page: dailyPage,
          size: dailySize,
        },
        controller.signal,
      )
      .then(pageData => {
        if (controller.signal.aborted) return;
        setDailyRows(pageData.content ?? []);
        setDailyTotal(pageData.totalElements ?? 0);
      })
      .catch(err => {
        if (!controller.signal.aborted) {
          setDailyRows([]);
          setDailyTotal(0);
          message.error(err?.message || '加载每日明细台账失败');
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setDailyLoading(false);
      });
    return () => controller.abort();
  }, [capabilities, activeTab, month, dailyStatusFilter, abnormalOnly, dailyPage, dailySize, reloadNonce, message]);

  // Tab 2B: Raw Punch Audit
  useEffect(() => {
    if (!capabilities || (!capabilities.canViewTeam && !capabilities.canManageGroups) || activeTab !== 'punches') {
      return;
    }
    const controller = new AbortController();
    const {startDate, endDate} = monthBounds(month);
    setPunchLoading(true);
    attendanceApi
      .listPunchesAudit(
        {
          startDate,
          endDate,
          outOfRangeOnly: punchOutOfRangeOnly,
          page: punchPage,
          size: punchSize,
        },
        controller.signal,
      )
      .then(pageData => {
        if (controller.signal.aborted) return;
        setPunchRows(pageData.content ?? []);
        setPunchTotal(pageData.totalElements ?? 0);
      })
      .catch(err => {
        if (!controller.signal.aborted) {
          setPunchRows([]);
          setPunchTotal(0);
          message.error(err?.message || t('attendance.error.loadPunchesFailed', '加载打卡审计流水失败'));
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setPunchLoading(false);
      });
    return () => controller.abort();
  }, [capabilities, activeTab, month, punchOutOfRangeOnly, punchPage, punchSize, reloadNonce, message, t]);

  const handleServerExportMonthlyCsv = useCallback(async () => {
    setBusy(true);
    try {
      const blob = await attendanceApi.downloadTeamMonthlyCsv({
        month,
        keyword: teamKeyword.trim() || undefined,
      });
      const url = URL.createObjectURL(blob);
      const link = document.createElement('a');
      link.href = url;
      link.download = `attendance-${month}.csv`;
      link.click();
      URL.revokeObjectURL(url);
    } catch {
      exportTeamMonthlyCsv(
        month,
        (teamMonthly?.rows ?? []) as unknown as Array<Record<string, unknown>>,
      );
    } finally {
      setBusy(false);
    }
  }, [month, teamKeyword, teamMonthly?.rows]);

  // Tab 3: Team monthly
  useEffect(() => {
    if (
      !capabilities ||
      (!capabilities.canViewTeam && !capabilities.canManageGroups && !capabilities.canLockPeriod) ||
      activeTab !== 'monthly'
    ) {
      return;
    }
    const controller = new AbortController();
    setTeamLoading(true);
    attendanceApi
      .teamMonthlySummary({month, keyword: teamKeyword.trim() || undefined}, controller.signal)
      .then(data => {
        if (!controller.signal.aborted) setTeamMonthly(data);
      })
      .catch(err => {
        if (!controller.signal.aborted) {
          setTeamMonthly(null);
          message.error(err?.message || '加载团队月报失败');
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setTeamLoading(false);
      });
    return () => controller.abort();
  }, [capabilities, activeTab, month, teamKeyword, reloadNonce, message]);

  // Tab 4: Shifts & Roster
  useEffect(() => {
    if (
      !capabilities ||
      (!capabilities.canViewTeam && !capabilities.canManageGroups) ||
      activeTab !== 'shiftsRoster'
    ) {
      return;
    }
    const controller = new AbortController();
    setRosterLoading(true);
    Promise.all([
      attendanceApi.shifts(controller.signal),
      attendanceApi.monthlyRoster({month}, controller.signal),
    ])
      .then(([shiftList, rosterData]) => {
        if (controller.signal.aborted) return;
        setShifts(shiftList);
        setRoster(rosterData);
      })
      .catch(err => {
        if (!controller.signal.aborted) {
          message.error(err?.message || '加载班次与排班表失败');
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setRosterLoading(false);
      });
    return () => controller.abort();
  }, [capabilities, activeTab, month, reloadNonce, message]);

  // Tab 5: Groups
  useEffect(() => {
    if (!capabilities?.canManageGroups || activeTab !== 'groups') return;
    const controller = new AbortController();
    setGroupsLoading(true);
    attendanceApi
      .groups(controller.signal)
      .then(list => {
        if (!controller.signal.aborted) setGroups(list);
      })
      .catch(err => {
        if (!controller.signal.aborted) message.error(err?.message || '加载考勤组失败');
      })
      .finally(() => {
        if (!controller.signal.aborted) setGroupsLoading(false);
      });
    return () => controller.abort();
  }, [capabilities, activeTab, reloadNonce, message]);

  // Actions
  const handleWebPunch = useCallback(
    async (punchType: PunchType) => {
      if (busy) return;
      setBusy(true);
      try {
        const site = today?.group?.geofences?.[0];
        const key = `web-${punchType}-${Date.now()}`;
        await attendanceApi.punch({
          idempotencyKey: key,
          nonce: key,
          punchType,
          latitude: site?.latitude ?? null,
          longitude: site?.longitude ?? null,
          coordinateSystem: site?.coordinateSystem ?? 'GCJ02',
          address: site ? `${site.name} (Web端打卡)` : 'Web端办公打卡',
          fieldWork: !site,
          fieldWorkReason: !site ? 'Web端考勤打卡' : undefined,
          deviceId: 'web-browser',
        });
        message.success(punchType === 'CHECK_IN' ? '上班打卡成功' : '下班打卡成功');
        triggerReload();
      } catch (err: any) {
        message.error(err?.message || '打卡失败');
      } finally {
        setBusy(false);
      }
    },
    [busy, today, message, triggerReload],
  );

  const handleRecalculate = useCallback(async () => {
    if (busy) return;
    setBusy(true);
    try {
      const {startDate, endDate} = monthBounds(month);
      const res = await attendanceApi.recalculateDaily({startDate, endDate});
      message.success(`已完成 ${month} 考勤重算，更新 ${res.recalculated} 条日明细`);
      triggerReload();
    } catch (err: any) {
      message.error(err?.message || '重算失败');
    } finally {
      setBusy(false);
    }
  }, [busy, month, message, triggerReload]);

  const handleDispatchReminders = useCallback(async () => {
    if (busy) return;
    setBusy(true);
    try {
      const res = await attendanceApi.dispatchReminders();
      message.success(`已检查 ${res.checkedUsers} 人，发出 ${res.remindersSent} 条缺卡提醒`);
    } catch (err: any) {
      message.error(err?.message || '发送缺卡提醒失败');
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
          triggerReload();
        } catch (err: any) {
          message.error(err?.message || '锁账失败');
        } finally {
          setBusy(false);
        }
      },
    });
  }, [modal, month, message, triggerReload]);

  const handleSaveShift = useCallback(
    async (input: ShiftInput) => {
      setBusy(true);
      try {
        await attendanceApi.saveShift(input);
        message.success('班次模板已保存');
        setDrawerMode(null);
        triggerReload();
      } catch (err: any) {
        message.error(err?.message || '保存班次失败');
      } finally {
        setBusy(false);
      }
    },
    [message, triggerReload],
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
            triggerReload();
          } catch (err: any) {
            message.error(err?.message || '删除班次失败');
          } finally {
            setBusy(false);
          }
        },
      });
    },
    [modal, message, triggerReload],
  );

  const handleSaveGroup = useCallback(
    async (input: AttendanceGroupInput) => {
      setBusy(true);
      try {
        await attendanceApi.saveGroup(input);
        message.success('考勤组策略已保存');
        setDrawerMode(null);
        triggerReload();
      } catch (err: any) {
        message.error(err?.message || '保存考勤组失败');
      } finally {
        setBusy(false);
      }
    },
    [message, triggerReload],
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
            triggerReload();
          } catch (err: any) {
            message.error(err?.message || '删除考勤组失败');
          } finally {
            setBusy(false);
          }
        },
      });
    },
    [modal, message, triggerReload],
  );

  const handleSaveRosters = useCallback(
    async (command: BatchRosterCommand) => {
      setBusy(true);
      try {
        const res = await attendanceApi.saveRostersBatch(command);
        message.success(`已保存 ${res.saved} 条排班记录`);
        setDrawerMode(null);
        triggerReload();
      } catch (err: any) {
        message.error(err?.message || '保存排班失败');
      } finally {
        setBusy(false);
      }
    },
    [message, triggerReload],
  );

  const handleUnlockPeriod = useCallback(
    async (yearMonth: string, reason: string) => {
      setBusy(true);
      try {
        await attendanceApi.unlockPeriod(yearMonth, reason);
        message.success(`${yearMonth} 考勤已解锁`);
        setDrawerMode(null);
        triggerReload();
      } catch (err: any) {
        message.error(err?.message || '解锁失败');
      } finally {
        setBusy(false);
      }
    },
    [message, triggerReload],
  );

  const handleApplyAdjustment = useCallback(
    async (input: AdjustmentInput) => {
      setBusy(true);
      try {
        await attendanceApi.applyAdjustment(input);
        message.success('考勤调整已生效并重算相关日期');
        setDrawerMode(null);
        triggerReload();
      } catch (err: any) {
        message.error(err?.message || '登记考勤调整失败');
      } finally {
        setBusy(false);
      }
    },
    [message, triggerReload],
  );

  // Month switcher toolbar actions
  const monthNavActions = useMemo<TableButtonProps[]>(
    () => [
      {key: 'prev-month', sort: 0, text: '上月', icon: 'LeftOutlined'},
      {key: 'curr-month', sort: 1, text: '本月'},
      {key: 'next-month', sort: 2, text: '下月', icon: 'RightOutlined'},
      {key: 'refresh', sort: 3, text: t('attendance.action.refresh', '刷新'), icon: 'ReloadOutlined'},
    ],
    [t],
  );
  const monthNavEvents = useMemo(
    () => ({
      'prev-month': () => {
        setMonth(m => shiftYearMonth(m, -1));
        setDailyPage(0);
      },
      'curr-month': () => {
        setMonth(currentYearMonth());
        setDailyPage(0);
      },
      'next-month': () => {
        setMonth(m => shiftYearMonth(m, 1));
        setDailyPage(0);
      },
      refresh: triggerReload,
    }),
    [triggerReload],
  );

  // Columns: My Monthly Daily Ledger
  const myDailyColumns = useMemo<ColumnsType<DailyLedgerView>>(
    () => [
      {title: '日期', dataIndex: 'workDate', width: 115},
      {title: '班次', dataIndex: 'shiftName', width: 130, render: v => v || '—'},
      {title: '日类型', dataIndex: 'dayType', width: 100, render: v => dayTypeLabel(v)},
      {
        title: '出勤状态',
        dataIndex: 'status',
        width: 115,
        render: v => {
          const meta = dailyStatusMeta(v);
          return <StatusTag label={meta.label} tone={meta.tone} />;
        },
      },
      {title: '上班打卡', dataIndex: 'checkInAt', width: 170, render: v => formatInstant(v, locale)},
      {title: '下班打卡', dataIndex: 'checkOutAt', width: 170, render: v => formatInstant(v, locale)},
      {title: '实出工时', dataIndex: 'workMinutes', width: 95, render: v => formatMinutesToHours(v)},
      {title: '迟到(分)', dataIndex: 'lateMinutes', width: 85},
      {title: '加班(h)', dataIndex: 'overtimeMinutes', width: 85, render: v => formatMinutesToHours(v)},
      {title: '请假(天)', dataIndex: 'leaveDays', width: 85},
      {title: '说明', dataIndex: 'summaryNote', ellipsis: true, render: v => v || '—'},
    ],
    [locale],
  );

  // Columns: Team Daily Ledger
  const teamDailyColumns = useMemo<ColumnsType<DailyLedgerView>>(
    () => [
      {title: '日期', dataIndex: 'workDate', width: 110, fixed: 'left'},
      {title: '员工', dataIndex: 'userName', width: 120, fixed: 'left', render: (v, r) => v || r.userId},
      {title: '部门', dataIndex: 'orgName', width: 120, render: v => v || '—'},
      {title: '考勤组', dataIndex: 'groupName', width: 130, render: v => v || '—'},
      {title: '班次', dataIndex: 'shiftName', width: 125, render: v => v || '—'},
      {
        title: '状态',
        dataIndex: 'status',
        width: 110,
        render: v => {
          const meta = dailyStatusMeta(v);
          return <StatusTag label={meta.label} tone={meta.tone} />;
        },
      },
      {title: '上班打卡', dataIndex: 'checkInAt', width: 165, render: v => formatInstant(v, locale)},
      {title: '下班打卡', dataIndex: 'checkOutAt', width: 165, render: v => formatInstant(v, locale)},
      {title: '迟到(分)', dataIndex: 'lateMinutes', width: 85},
      {title: '早退(分)', dataIndex: 'earlyLeaveMinutes', width: 85},
      {title: '工时', dataIndex: 'workMinutes', width: 85, render: v => formatMinutesToHours(v)},
      {title: '加班', dataIndex: 'overtimeMinutes', width: 85, render: v => formatMinutesToHours(v)},
      {title: '请假(天)', dataIndex: 'leaveDays', width: 85},
      {title: '出差(天)', dataIndex: 'tripDays', width: 85},
      {title: '备注', dataIndex: 'summaryNote', width: 180, ellipsis: true, render: v => v || '—'},
    ],
    [locale],
  );

  // Columns: Team Monthly Rollup
  const teamMonthlyColumns = useMemo<ColumnsType<TeamMonthlySummaryRow>>(
    () => [
      {title: '员工', dataIndex: 'userName', width: 120, fixed: 'left', render: (v, r) => v || r.userId},
      {title: '部门', dataIndex: 'orgName', width: 125, render: v => v || '—'},
      {title: '考勤组', dataIndex: 'groupName', width: 130, render: v => v || '—'},
      {title: '应出勤', dataIndex: 'scheduledWorkDays', width: 85},
      {title: '实出勤', dataIndex: 'actualWorkDays', width: 85},
      {title: '正常天数', dataIndex: 'normalDays', width: 90},
      {title: '迟到(次/分)', width: 105, render: (_, r) => `${r.lateCount} / ${r.lateMinutes}m`},
      {title: '早退(次/分)', width: 105, render: (_, r) => `${r.earlyLeaveCount} / ${r.earlyLeaveMinutes}m`},
      {title: '缺卡', dataIndex: 'missingPunchCount', width: 75},
      {title: '旷工', dataIndex: 'absentDays', width: 75},
      {title: '请假(天)', dataIndex: 'leaveDays', width: 85},
      {title: '出差(天)', dataIndex: 'tripDays', width: 85},
      {title: '外勤(次)', dataIndex: 'fieldWorkCount', width: 85},
      {title: '总工时(h)', dataIndex: 'workHours', width: 95},
      {title: '加班(h)', dataIndex: 'overtimeHours', width: 90},
      {
        title: '异常天数',
        dataIndex: 'abnormalDays',
        width: 95,
        render: v => (v > 0 ? <StatusTag label={`${v} 天异常`} tone="warning" /> : <StatusTag label="全勤" tone="success" />),
      },
    ],
    [],
  );

  // Columns: Shift Templates
  const shiftColumns = useMemo<ColumnsType<ShiftView>>(
    () => [
      {
        title: '班次名称',
        dataIndex: 'name',
        width: 170,
        render: (name, record) => (
          <span>
            <span className="sp-attendance-shift-dot" style={{backgroundColor: record.color || '#1677ff'}} />
            {name}
          </span>
        ),
      },
      {title: '编码', dataIndex: 'code', width: 120},
      {title: '类型', dataIndex: 'shiftType', width: 110, render: v => shiftTypeLabel(v)},
      {
        title: '上下班时段',
        width: 150,
        render: (_, r) => `${r.startTime} - ${r.endTime}${r.crossDay ? ' (次日)' : ''}`,
      },
      {
        title: '午休 / 标准工时',
        width: 160,
        render: (_, r) => `${r.breakMinutes}m / ${formatMinutesToHours(r.standardWorkMinutes)}`,
      },
      {
        title: '宽限 / 弹性',
        width: 150,
        render: (_, r) => `迟到${r.graceMinutes}m · 弹性${r.flexMinutes}m`,
      },
      {
        title: '状态',
        dataIndex: 'enabled',
        width: 90,
        render: v => <StatusTag label={v ? '启用' : '停用'} tone={v ? 'success' : 'neutral'} />,
      },
      ...(capabilities?.canManageGroups
        ? [
            {
              title: '操作',
              key: 'actions',
              width: 150,
              render: (_: unknown, record: ShiftView) => (
                <TableActions
                  appearance="row"
                  selectedKeys={[]}
                  selectedRows={[]}
                  buttons={[
                    {key: 'edit', sort: 0, text: '编辑', icon: 'EditOutlined'},
                    {key: 'delete', sort: 1, text: '删除', icon: 'DeleteOutlined', danger: true},
                  ]}
                  onButtonEvents={{
                    edit: () => setDrawerMode({kind: 'shift', editing: record}),
                    delete: () => handleDeleteShift(record),
                  }}
                />
              ),
            },
          ]
        : []),
    ],
    [capabilities?.canManageGroups, handleDeleteShift],
  );

  // Columns: Monthly Per-Day Multi-Shift Roster Matrix
  const rosterColumns = useMemo<ColumnsType<RosterRowView>>(() => {
    const baseCols: ColumnsType<RosterRowView> = [
      {
        title: '员工',
        dataIndex: 'userName',
        width: 120,
        fixed: 'left',
        render: (v, r) => v || r.userId,
      },
      {title: '部门', dataIndex: 'orgName', width: 115, fixed: 'left', render: v => v || '—'},
      {title: '考勤组', dataIndex: 'groupName', width: 120, render: v => v || '—'},
    ];
    const dates = roster?.dates ?? [];
    const editable = Boolean(capabilities?.canManageGroups && roster?.lockStatus !== 'LOCKED');
    const dayCols: ColumnsType<RosterRowView> = dates.map((dateStr, idx) => {
      const dayNum = dateStr.slice(8, 10);
      const weekdayNames = ['日', '一', '二', '三', '四', '五', '六'];
      const weekday = weekdayNames[new Date(`${dateStr}T00:00:00Z`).getUTCDay()];
      return {
        title: (
          <div style={{textAlign: 'center', lineHeight: 1.2}}>
            <div>{dayNum}</div>
            <div style={{fontSize: 11, opacity: 0.65}}>周{weekday}</div>
          </div>
        ),
        key: dateStr,
        width: 78,
        align: 'center' as const,
        render: (_: unknown, row: RosterRowView) => {
          const cell = row.days[idx];
          if (!cell) return '—';
          const isHoliday = cell.calendarDayType === 'HOLIDAY';
          const label = cell.restDay
            ? isHoliday
              ? '节休'
              : '休'
            : cell.shiftCode || cell.shiftName?.slice(0, 3) || '班';
          const color = cell.shiftColor || '#1677ff';
          const classNames = [
            'sp-attendance-roster-cell',
            editable ? 'sp-attendance-roster-cell--editable' : '',
            cell.restDay ? (isHoliday ? 'sp-attendance-roster-cell--holiday' : 'sp-attendance-roster-cell--rest') : '',
            cell.explicitOverride ? 'sp-attendance-roster-cell--override' : '',
          ]
            .filter(Boolean)
            .join(' ');
          const style = cell.restDay
            ? undefined
            : {backgroundColor: `${color}1f`, color, borderColor: `${color}66`};
          const openCell = () => {
            if (!editable) return;
            setDrawerMode({kind: 'rosterCell', row, cell});
          };
          return (
            <Tooltip
              title={`${dateStr} · ${dayTypeLabel(cell.calendarDayType)} · ${
                cell.restDay ? '公休' : cell.shiftName || '默认班次'
              }${cell.explicitOverride ? ' (手动排班)' : ''}${cell.remark ? ` · ${cell.remark}` : ''}`}
            >
              <div
                role={editable ? 'button' : undefined}
                tabIndex={editable ? 0 : undefined}
                className={classNames}
                style={style}
                onClick={openCell}
                onKeyDown={e => {
                  if (editable && (e.key === 'Enter' || e.key === ' ')) {
                    e.preventDefault();
                    openCell();
                  }
                }}
              >
                {label}
              </div>
            </Tooltip>
          );
        },
      };
    });
    return [...baseCols, ...dayCols];
  }, [roster, capabilities?.canManageGroups]);

  // Columns: Raw Punch Audit
  const punchAuditColumns = useMemo<ColumnsType<PunchAuditView>>(
    () => [
      {title: t('attendance.field.workDate', '考勤日期'), dataIndex: 'workDate', width: 115},
      {title: t('attendance.field.employee', '员工'), dataIndex: 'userName', width: 130, render: (v, r) => v || r.userId},
      {title: t('attendance.field.department', '部门'), dataIndex: 'orgName', width: 130, render: v => v || '—'},
      {
        title: t('attendance.field.punchType', '打卡类型'),
        dataIndex: 'punchType',
        width: 100,
        render: v => (v === 'CHECK_IN' ? t('attendance.punch.checkIn', '上班卡') : t('attendance.punch.checkOut', '下班卡')),
      },
      {
        title: t('attendance.field.punchStatus', '打卡状态'),
        dataIndex: 'status',
        width: 120,
        render: v => {
          const m = punchStatusMeta(v);
          return <StatusTag label={m.label} tone={m.tone} />;
        },
      },
      {
        title: t('attendance.field.punchedAt', '打卡时间'),
        dataIndex: 'punchedAt',
        width: 180,
        render: v => formatInstant(v, locale),
      },
      {
        title: t('attendance.field.location', '围栏 / Wi-Fi / 定位'),
        key: 'loc',
        width: 240,
        ellipsis: true,
        render: (_, r) =>
          r.matchedSiteName ||
          (r.matchedWifiSsid ? `Wi-Fi: ${r.matchedWifiSsid}` : null) ||
          r.address ||
          (r.latitude != null && r.longitude != null ? `${r.latitude.toFixed(5)}, ${r.longitude.toFixed(5)}` : '—'),
      },
      {
        title: t('attendance.field.distance', '围栏距离'),
        dataIndex: 'distanceMeters',
        width: 100,
        render: (v?: number | null) => (v != null ? `${Math.round(v)}m` : '—'),
      },
      {
        title: t('attendance.field.riskFlags', '外勤 / 反作弊'),
        key: 'flags',
        width: 160,
        render: (_, r) => (
          <Space size={4}>
            {r.fieldWork && <StatusTag label={t('attendance.flag.fieldWork', '外勤')} tone="warning" />}
            {r.mockDetected && <StatusTag label={t('attendance.flag.mock', '疑似模拟定位')} tone="error" />}
            {!r.fieldWork && !r.mockDetected && <StatusTag label={t('attendance.flag.clean', '正常校验')} tone="success" />}
          </Space>
        ),
      },
      {title: t('attendance.field.deviceId', '设备标识'), dataIndex: 'deviceId', width: 150, ellipsis: true, render: v => v || '—'},
    ],
    [locale, t],
  );

  // Columns: Attendance Groups
  const groupColumns = useMemo<ColumnsType<AttendanceGroupView>>(
    () => [
      {
        title: '考勤组名称',
        dataIndex: 'name',
        width: 190,
        render: (name, r) => (
          <Space size={6}>
            <span>{name}</span>
            {r.defaultGroup && <StatusTag label="默认组" tone="processing" />}
          </Space>
        ),
      },
      {
        title: '排班模式',
        dataIndex: 'schedulingMode',
        width: 120,
        render: v => (
          <StatusTag
            label={v === 'ROSTER' ? '多班排班制' : '固定班制'}
            tone={v === 'ROSTER' ? 'processing' : 'neutral'}
          />
        ),
      },
      {title: '工作日历', dataIndex: 'workCalendarCode', width: 120, render: v => v || '默认周末'},
      {
        title: '班次时间',
        width: 135,
        render: (_, r) => `${r.shiftStartTime} - ${r.shiftEndTime}`,
      },
      {
        title: '打卡围栏 / Wi-Fi',
        width: 160,
        render: (_, r) => `围栏 ${r.geofences?.length ?? 0} 个 · Wi-Fi ${r.wifiWhitelist?.length ?? 0} 个`,
      },
      {
        title: '适用范围',
        width: 155,
        render: (_, r) => `部门 ${r.departmentIds?.length ?? 0} · 人员 ${r.memberUserIds?.length ?? 0}`,
      },
      {
        title: '外勤与反作弊',
        width: 170,
        render: (_, r) => (
          <Space size={4}>
            <Tag>{r.allowFieldWork ? '允许外勤' : '禁止外勤'}</Tag>
            <Tag color={r.rejectMockLocation ? 'blue' : 'default'}>
              {r.rejectMockLocation ? '防作弊' : '宽松'}
            </Tag>
          </Space>
        ),
      },
      {
        title: '操作',
        key: 'actions',
        width: 150,
        render: (_, record) => (
          <TableActions
            appearance="row"
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {key: 'edit', sort: 0, text: '编辑', icon: 'EditOutlined'},
              {key: 'delete', sort: 1, text: '删除', icon: 'DeleteOutlined', danger: true},
            ]}
            onButtonEvents={{
              edit: () => setDrawerMode({kind: 'group', editing: record}),
              delete: () => handleDeleteGroup(record),
            }}
          />
        ),
      },
    ],
    [handleDeleteGroup],
  );

  if (capLoading) {
    return (
      <div style={{display: 'flex', justifyContent: 'center', padding: 64}}>
        <Spin />
      </div>
    );
  }

  if (capError || !capabilities) {
    return <Alert type="warning" showIcon title={capError || '当前工作空间暂不支持企业考勤'} />;
  }

  const canSeeTeam = capabilities.canViewTeam || capabilities.canManageGroups;
  const canSeeMonthly = canSeeTeam || capabilities.canLockPeriod;
  const lockStatus = teamMonthly?.lock?.status ?? myMonthly?.periodLockStatus ?? 'OPEN';
  const lockMeta = periodLockMeta(lockStatus);

  const tabItems = [
    {
      key: 'my',
      label: t('attendance.tab.my', '我的考勤'),
      children: (
        <Spin spinning={myLoading}>
          <div className="sp-attendance-split">
            <Card size="small" className="sp-attendance-card">
              <div className="sp-attendance-toolbar">
                <Space wrap size={12}>
                  <Typography.Text strong>
                    今日：{today?.workDate ?? '—'} ({dayTypeLabel(today?.dayType)})
                  </Typography.Text>
                  <Tag color="blue">
                    考勤组：{today?.group?.name ?? '未分配'}
                  </Tag>
                  <Tag color="cyan">
                    班次：
                    {today?.effectiveShift
                      ? `${today.effectiveShift.name} (${today.effectiveShift.startTime}-${today.effectiveShift.endTime})`
                      : today?.group
                        ? `${today.group.shiftStartTime}-${today.group.shiftEndTime}`
                        : '—'}
                  </Tag>
                  {today?.dailySummary && (
                    <StatusTag
                      label={dailyStatusMeta(today.dailySummary.status).label}
                      tone={dailyStatusMeta(today.dailySummary.status).tone}
                    />
                  )}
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
                      disabled: busy || myMonthly?.periodLockStatus === 'LOCKED',
                    },
                    {
                      key: 'check-out',
                      sort: 1,
                      text: t('attendance.action.checkOut', '下班打卡'),
                      icon: 'LogoutOutlined',
                      disabled: busy || myMonthly?.periodLockStatus === 'LOCKED',
                    },
                  ]}
                  onButtonEvents={{
                    'check-in': () => void handleWebPunch('CHECK_IN'),
                    'check-out': () => void handleWebPunch('CHECK_OUT'),
                  }}
                />
              </div>
              <Descriptions size="small" column={3} style={{marginTop: 12}}>
                <Descriptions.Item label="上班打卡时间">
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
                <Descriptions.Item label="下班打卡时间">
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
                  <StatusTag
                    label={periodLockMeta(myMonthly?.periodLockStatus).label}
                    tone={periodLockMeta(myMonthly?.periodLockStatus).tone}
                  />
                </Descriptions.Item>
              </Descriptions>
            </Card>

            <div className="sp-attendance-cards">
              <Card size="small" className="sp-attendance-card">
                <Statistic title={`${month} 打卡天数`} value={myMonthly?.punchedDays ?? 0} suffix="天" />
              </Card>
              <Card size="small" className="sp-attendance-card">
                <Statistic title="正常打卡" value={myMonthly?.normalCount ?? 0} suffix="次" />
              </Card>
              <Card size="small" className="sp-attendance-card">
                <Statistic title="迟到" value={myMonthly?.lateCount ?? 0} suffix="次" />
              </Card>
              <Card size="small" className="sp-attendance-card">
                <Statistic title="早退" value={myMonthly?.earlyLeaveCount ?? 0} suffix="次" />
              </Card>
              <Card size="small" className="sp-attendance-card">
                <Statistic title="外勤打卡" value={myMonthly?.fieldWorkCount ?? 0} suffix="次" />
              </Card>
            </div>

            <div className="sp-attendance-table-wrap">
              <DataTable<DailyLedgerView>
                rowKey="id"
                columns={myDailyColumns}
                dataSource={myMonthly?.dailyLedgers ?? []}
                loading={myLoading}
                pagination={false}
                scroll={{x: 1180}}
              />
            </div>
          </div>
        </Spin>
      ),
    },
    ...(canSeeTeam
      ? [
          {
            key: 'daily',
            label: t('attendance.tab.daily', '每日明细台账'),
            children: (
              <div className="sp-attendance-split">
                <div className="sp-attendance-toolbar">
                  <div className="sp-attendance-filters">
                    <Segmented
                      value={dailyStatusFilter}
                      onChange={v => {
                        setDailyStatusFilter(v as 'ALL' | DailyStatus);
                        setDailyPage(0);
                      }}
                      options={[
                        {label: '全部', value: 'ALL'},
                        {label: '正常', value: 'NORMAL'},
                        {label: '迟到', value: 'LATE'},
                        {label: '缺卡', value: 'MISSING_OUT'},
                        {label: '请假', value: 'LEAVE'},
                        {label: '出差', value: 'BUSINESS_TRIP'},
                        {label: '加班', value: 'OVERTIME'},
                        {label: '旷工', value: 'ABSENT'},
                      ]}
                    />
                    <Space size={6}>
                      <Switch
                        checked={abnormalOnly}
                        onChange={v => {
                          setAbnormalOnly(v);
                          setDailyPage(0);
                        }}
                      />
                      <Typography.Text>仅看异常</Typography.Text>
                    </Space>
                  </div>
                  {capabilities.canManageGroups && (
                    <TableActions
                      appearance="toolbar"
                      selectedKeys={[]}
                      selectedRows={[]}
                      buttons={[
                        {
                          key: 'recalc',
                          sort: 0,
                          text: t('attendance.action.recalculate', '重算每日台账'),
                          icon: 'SyncOutlined',
                          type: 'primary',
                          disabled: busy,
                        },
                        {
                          key: 'adj',
                          sort: 1,
                          text: '登记调整',
                          icon: 'PlusCircleOutlined',
                          disabled: busy,
                        },
                        {
                          key: 'remind',
                          sort: 2,
                          text: t('attendance.action.dispatchReminders', '发送缺卡提醒'),
                          icon: 'BellOutlined',
                          disabled: busy,
                        },
                      ]}
                      onButtonEvents={{
                        recalc: () => void handleRecalculate(),
                        adj: () => setDrawerMode({kind: 'adjustment'}),
                        remind: () => void handleDispatchReminders(),
                      }}
                    />
                  )}
                </div>
                <div className="sp-attendance-table-wrap">
                  <DataTable<DailyLedgerView>
                    rowKey="id"
                    columns={teamDailyColumns}
                    dataSource={dailyRows}
                    loading={dailyLoading}
                    pagination={{
                      current: dailyPage + 1,
                      pageSize: dailySize,
                      total: dailyTotal,
                      showSizeChanger: true,
                      onChange: (page, size) => {
                        setDailyPage(page - 1);
                        setDailySize(size);
                      },
                    }}
                    scroll={{x: 1580}}
                  />
                </div>
              </div>
            ),
          },
          {
            key: 'punches',
            label: t('attendance.tab.punches', '原始打卡审计'),
            children: (
              <div className="sp-attendance-split">
                <div className="sp-attendance-toolbar">
                  <div className="sp-attendance-filters">
                    <Space size={6}>
                      <Switch
                        checked={punchOutOfRangeOnly}
                        onChange={v => {
                          setPunchOutOfRangeOnly(v);
                          setPunchPage(0);
                        }}
                      />
                      <Typography.Text>
                        {t('attendance.filter.outOfRangeOnly', '仅看外勤 / 超围栏 / 疑似模拟定位')}
                      </Typography.Text>
                    </Space>
                  </div>
                </div>
                <div className="sp-attendance-table-wrap">
                  <DataTable<PunchAuditView>
                    rowKey="id"
                    columns={punchAuditColumns}
                    dataSource={punchRows}
                    loading={punchLoading}
                    pagination={{
                      current: punchPage + 1,
                      pageSize: punchSize,
                      total: punchTotal,
                      showSizeChanger: true,
                      onChange: (page, size) => {
                        setPunchPage(page - 1);
                        setPunchSize(size);
                      },
                    }}
                    scroll={{x: 1460}}
                  />
                </div>
              </div>
            ),
          },
        ]
      : []),
    ...(canSeeMonthly
      ? [
          {
            key: 'monthly',
            label: t('attendance.tab.monthly', '团队月报与锁账'),
            children: (
              <div className="sp-attendance-split">
                <div className="sp-attendance-toolbar">
                  <div className="sp-attendance-filters">
                    <Input.Search
                      allowClear
                      placeholder="按员工姓名 / 部门搜索"
                      value={teamKeyword}
                      onChange={e => setTeamKeyword(e.target.value)}
                      style={{width: 240}}
                    />
                    <StatusTag label={`${month} · ${lockMeta.label}`} tone={lockMeta.tone} />
                    {teamMonthly?.lock?.lockedAt && (
                      <Typography.Text type="secondary">
                        锁账时间：{formatInstant(teamMonthly.lock.lockedAt, locale)}
                      </Typography.Text>
                    )}
                  </div>
                  <TableActions
                    appearance="toolbar"
                    selectedKeys={[]}
                    selectedRows={[]}
                    buttons={[
                      ...(capabilities.canLockPeriod
                        ? lockStatus === 'LOCKED'
                          ? [
                              {
                                key: 'unlock',
                                sort: 0,
                                text: t('attendance.action.unlockPeriod', '解锁本月考勤'),
                                icon: 'UnlockOutlined',
                                danger: true,
                                disabled: busy,
                              },
                            ]
                          : [
                              {
                                key: 'lock',
                                sort: 0,
                                text: t('attendance.action.lockPeriod', '锁定本月考勤'),
                                icon: 'LockOutlined',
                                type: 'primary' as const,
                                disabled: busy,
                              },
                            ]
                        : []),
                      {
                        key: 'export',
                        sort: 1,
                        text: t('attendance.action.exportCsv', '导出月报 CSV'),
                        icon: 'DownloadOutlined',
                        disabled: !(teamMonthly?.rows?.length),
                      },
                    ]}
                    onButtonEvents={{
                      unlock: () => setDrawerMode({kind: 'unlock', yearMonth: month}),
                      lock: handleLockPeriod,
                      export: () => void handleServerExportMonthlyCsv(),
                    }}
                  />
                </div>
                <div className="sp-attendance-table-wrap">
                  <DataTable<TeamMonthlySummaryRow>
                    rowKey="userId"
                    columns={teamMonthlyColumns}
                    dataSource={teamMonthly?.rows ?? []}
                    loading={teamLoading}
                    pagination={{pageSize: DEFAULT_TABLE_PAGE_SIZE, showSizeChanger: true}}
                    scroll={{x: 1620}}
                  />
                </div>
              </div>
            ),
          },
        ]
      : []),
    ...(canSeeTeam
      ? [
          {
            key: 'shiftsRoster',
            label: t('attendance.tab.shiftsRoster', '多班次与按天排班'),
            children: (
              <div className="sp-attendance-split">
                <Card
                  size="small"
                  title="可复用班次模板（支持固定班 / 弹性班 / 跨天夜班）"
                  extra={
                    capabilities.canManageGroups && (
                      <TableActions
                        appearance="toolbar"
                        selectedKeys={[]}
                        selectedRows={[]}
                        buttons={[
                          {
                            key: 'new-shift',
                            sort: 0,
                            text: t('attendance.action.newShift', '新建班次模板'),
                            icon: 'PlusCircleOutlined',
                            type: 'primary',
                          },
                        ]}
                        onButtonEvents={{
                          'new-shift': () => setDrawerMode({kind: 'shift', editing: null}),
                        }}
                      />
                    )
                  }
                >
                  <DataTable<ShiftView>
                    rowKey="id"
                    columns={shiftColumns}
                    dataSource={shifts}
                    loading={rosterLoading}
                    pagination={false}
                    scroll={{x: 980}}
                  />
                </Card>

                <Card
                  size="small"
                  title={
                    <Space>
                      <span>{month} 月度按天多班排班表</span>
                      <StatusTag
                        label={periodLockMeta(roster?.lockStatus).label}
                        tone={periodLockMeta(roster?.lockStatus).tone}
                      />
                      {capabilities.canManageGroups && roster?.lockStatus !== 'LOCKED' && (
                        <Typography.Text type="secondary" style={{fontSize: 12}}>
                          点击任意单元格可直接切换当日班次或公休
                        </Typography.Text>
                      )}
                    </Space>
                  }
                  extra={
                    capabilities.canManageGroups && (
                      <TableActions
                        appearance="toolbar"
                        selectedKeys={[]}
                        selectedRows={[]}
                        buttons={[
                          {
                            key: 'batch-roster',
                            sort: 0,
                            text: t('attendance.action.batchRoster', '批量排班'),
                            icon: 'CalendarOutlined',
                            type: 'primary',
                            disabled: roster?.lockStatus === 'LOCKED' || !(roster?.rows?.length),
                          },
                        ]}
                        onButtonEvents={{
                          'batch-roster': () =>
                            setDrawerMode({
                              kind: 'batchRoster',
                              yearMonth: month,
                              rows: roster?.rows ?? [],
                            }),
                        }}
                      />
                    )
                  }
                >
                  <DataTable<RosterRowView>
                    rowKey="userId"
                    columns={rosterColumns}
                    dataSource={roster?.rows ?? []}
                    loading={rosterLoading}
                    pagination={{pageSize: DEFAULT_TABLE_PAGE_SIZE, showSizeChanger: true}}
                    scroll={{x: 355 + (roster?.dates?.length ?? 31) * 78}}
                  />
                </Card>
              </div>
            ),
          },
        ]
      : []),
    ...(capabilities.canManageGroups
      ? [
          {
            key: 'groups',
            label: t('attendance.tab.groups', '考勤组与围栏策略'),
            children: (
              <div className="sp-attendance-split">
                <div className="sp-attendance-toolbar">
                  <Typography.Text type="secondary">
                    配置部门/人员考勤组、工作日历、电子围栏、企业 Wi-Fi、外勤拍照与模拟定位拦截规则。
                  </Typography.Text>
                  <TableActions
                    appearance="toolbar"
                    selectedKeys={[]}
                    selectedRows={[]}
                    buttons={[
                      {
                        key: 'new-group',
                        sort: 0,
                        text: t('attendance.action.newGroup', '新建考勤组'),
                        icon: 'PlusCircleOutlined',
                        type: 'primary',
                      },
                    ]}
                    onButtonEvents={{
                      'new-group': () => setDrawerMode({kind: 'group', editing: null}),
                    }}
                  />
                </div>
                <div className="sp-attendance-table-wrap">
                  <DataTable<AttendanceGroupView>
                    rowKey="id"
                    columns={groupColumns}
                    dataSource={groups}
                    loading={groupsLoading}
                    pagination={false}
                    scroll={{x: 1180}}
                  />
                </div>
              </div>
            ),
          },
        ]
      : []),
  ];

  return (
    <div className="sp-attendance-page">
      <div className="sp-attendance-header">
        <Space size={10} wrap>
          <Typography.Title level={4} style={{margin: 0}}>
            {t('attendance.title', '考勤管理')}
          </Typography.Title>
          <Input
            type="month"
            value={month}
            onChange={e => {
              if (e.target.value) {
                setMonth(e.target.value);
                setDailyPage(0);
              }
            }}
            style={{width: 150}}
          />
        </Space>
        <TableActions
          appearance="toolbar"
          selectedKeys={[]}
          selectedRows={[]}
          buttons={monthNavActions}
          onButtonEvents={monthNavEvents}
        />
      </div>

      <Tabs
        activeKey={activeTab}
        onChange={key => setActiveTab(key as TabKey)}
        items={tabItems}
      />

      <AttendanceDrawers
        mode={drawerMode}
        shifts={shifts}
        groups={groups}
        submitting={busy}
        onClose={() => setDrawerMode(null)}
        onSaveShift={handleSaveShift}
        onSaveGroup={handleSaveGroup}
        onSaveRosters={handleSaveRosters}
        onUnlockPeriod={handleUnlockPeriod}
        onApplyAdjustment={handleApplyAdjustment}
      />
    </div>
  );
};

export default AttendancePage;
