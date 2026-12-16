import {Alert, Input, Space, Spin, Tabs, Typography} from 'antd';
import TableActions from '@simplepoint/components/Table/Actions';
import type {TableButtonProps} from '@simplepoint/components/Table';
import {
  EMPTY_QUERY_SCOPE,
  getQueryScopeSnapshot,
  subscribeQueryScope,
} from '@simplepoint/shared/api/queryScope';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useCallback, useEffect, useMemo, useState, useSyncExternalStore} from 'react';
import {
  attendanceApi,
  type AttendanceCapabilities,
  type AttendanceGroupView,
  type PeriodLockStatus,
  type RosterCellView,
  type RosterRowView,
  type ShiftView,
} from '@/api/attendance';
import AttendanceDrawers, {type AttendanceDrawerMode} from '../components/AttendanceDrawers';
import AttendanceGroupsTab from '../components/AttendanceGroupsTab';
import DailyLedgerTab from '../components/DailyLedgerTab';
import MyAttendanceTab from '../components/MyAttendanceTab';
import PunchAuditTab from '../components/PunchAuditTab';
import ShiftsRosterTab from '../components/ShiftsRosterTab';
import TeamMonthlyTab from '../components/TeamMonthlyTab';
import {useAttendanceActions} from '../components/useAttendanceActions';
import {currentYearMonth, extractErrorMessage, shiftYearMonth} from '../components/status';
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
  const {t, ensure} = useI18n();

  useEffect(() => {
    void ensure(['attendance', 'table', 'common']);
  }, [ensure]);

  const [capabilities, setCapabilities] = useState<AttendanceCapabilities | null>(null);
  const [capLoading, setCapLoading] = useState(true);
  const [capError, setCapError] = useState<string | null>(null);
  const [activeTab, setActiveTab] = useState<TabKey>('my');
  const [month, setMonth] = useState<string>(currentYearMonth);
  const [reloadNonce, setReloadNonce] = useState(0);
  const [drawerMode, setDrawerMode] = useState<AttendanceDrawerMode>(null);
  const [shifts, setShifts] = useState<ShiftView[]>([]);
  const [groups, setGroups] = useState<AttendanceGroupView[]>([]);
  const [fallbackLockStatus, setFallbackLockStatus] = useState<PeriodLockStatus>('OPEN');

  const triggerReload = useCallback(() => setReloadNonce(n => n + 1), []);
  const closeDrawer = useCallback(() => setDrawerMode(null), []);

  const {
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
  } = useAttendanceActions({
    month,
    onCloseDrawer: closeDrawer,
    onReload: triggerReload,
  });

  // Load capabilities for the active workspace scope
  useEffect(() => {
    const controller = new AbortController();
    setCapLoading(true);
    setCapError(null);
    attendanceApi
      .capabilities(controller.signal)
      .then(data => {
        if (!controller.signal.aborted) setCapabilities(data);
      })
      .catch((err: unknown) => {
        if (!controller.signal.aborted) {
          setCapError(
            extractErrorMessage(err, '无法加载考勤能力配置，请确认已切换到企业组织工作空间。'),
          );
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setCapLoading(false);
      });
    return () => controller.abort();
  }, [scope]);

  // Preload shifts & groups baseline whenever admin/team capabilities are available
  useEffect(() => {
    if (!capabilities || (!capabilities.canManageGroups && !capabilities.canViewTeam)) return;
    const controller = new AbortController();
    void Promise.all([
      attendanceApi.shifts(controller.signal).catch(() => []),
      attendanceApi.groups(controller.signal).catch(() => []),
    ]).then(([shiftList, groupList]) => {
      if (controller.signal.aborted) return;
      setShifts(shiftList);
      setGroups(groupList);
    });
    return () => controller.abort();
  }, [capabilities, reloadNonce]);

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
      'prev-month': () => setMonth(m => shiftYearMonth(m, -1)),
      'curr-month': () => setMonth(currentYearMonth()),
      'next-month': () => setMonth(m => shiftYearMonth(m, 1)),
      refresh: triggerReload,
    }),
    [triggerReload],
  );

  const openAdjustmentDrawer = useCallback(() => setDrawerMode({kind: 'adjustment'}), []);
  const openUnlockDrawer = useCallback(
    (yearMonth: string) => setDrawerMode({kind: 'unlock', yearMonth}),
    [],
  );
  const openNewShiftDrawer = useCallback(() => setDrawerMode({kind: 'shift', editing: null}), []);
  const openEditShiftDrawer = useCallback(
    (shift: ShiftView) => setDrawerMode({kind: 'shift', editing: shift}),
    [],
  );
  const openRosterCellDrawer = useCallback(
    (row: RosterRowView, cell: RosterCellView) => setDrawerMode({kind: 'rosterCell', row, cell}),
    [],
  );
  const openBatchRosterDrawer = useCallback(
    (yearMonth: string, rows: RosterRowView[]) =>
      setDrawerMode({kind: 'batchRoster', yearMonth, rows}),
    [],
  );
  const openNewGroupDrawer = useCallback(() => setDrawerMode({kind: 'group', editing: null}), []);
  const openEditGroupDrawer = useCallback(
    (group: AttendanceGroupView) => setDrawerMode({kind: 'group', editing: group}),
    [],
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

  const tabItems = [
    {
      key: 'my',
      label: t('attendance.tab.my', '我的考勤'),
      children: (
        <MyAttendanceTab
          active={activeTab === 'my'}
          month={month}
          reloadNonce={reloadNonce}
          busy={busy}
          onWebPunch={handleWebPunch}
          onPeriodLockStatusChange={setFallbackLockStatus}
        />
      ),
    },
    ...(canSeeTeam
      ? [
          {
            key: 'daily',
            label: t('attendance.tab.daily', '每日明细台账'),
            children: (
              <DailyLedgerTab
                active={activeTab === 'daily'}
                month={month}
                reloadNonce={reloadNonce}
                canManageGroups={capabilities.canManageGroups}
                busy={busy}
                onRecalculate={handleRecalculate}
                onOpenAdjustment={openAdjustmentDrawer}
                onDispatchReminders={handleDispatchReminders}
              />
            ),
          },
          {
            key: 'punches',
            label: t('attendance.tab.punches', '原始打卡审计'),
            children: (
              <PunchAuditTab
                active={activeTab === 'punches'}
                month={month}
                reloadNonce={reloadNonce}
              />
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
              <TeamMonthlyTab
                active={activeTab === 'monthly'}
                month={month}
                reloadNonce={reloadNonce}
                canLockPeriod={capabilities.canLockPeriod}
                fallbackLockStatus={fallbackLockStatus}
                busy={busy}
                onLockPeriod={handleLockPeriod}
                onOpenUnlockDrawer={openUnlockDrawer}
                onExportCsv={handleExportMonthlyCsv}
              />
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
              <ShiftsRosterTab
                active={activeTab === 'shiftsRoster'}
                month={month}
                reloadNonce={reloadNonce}
                canManageGroups={capabilities.canManageGroups}
                shifts={shifts}
                onShiftsLoaded={setShifts}
                onNewShift={openNewShiftDrawer}
                onEditShift={openEditShiftDrawer}
                onDeleteShift={handleDeleteShift}
                onOpenRosterCell={openRosterCellDrawer}
                onOpenBatchRoster={openBatchRosterDrawer}
              />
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
              <AttendanceGroupsTab
                active={activeTab === 'groups'}
                reloadNonce={reloadNonce}
                groups={groups}
                onGroupsLoaded={setGroups}
                onNewGroup={openNewGroupDrawer}
                onEditGroup={openEditGroupDrawer}
                onDeleteGroup={handleDeleteGroup}
              />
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
        onClose={closeDrawer}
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
