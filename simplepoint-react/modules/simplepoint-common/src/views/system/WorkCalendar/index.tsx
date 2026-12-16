import api from '@/api/index';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import SimpleTable from '@simplepoint/components/SimpleTable';
import {hasRecordIdentity} from '@simplepoint/components/SimpleTable/recordIdentity';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {post} from '@simplepoint/shared/api/methods';
import {scopedQueryKey} from '@simplepoint/shared/api/queryScope';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {useSchema, type TableSchema} from '@simplepoint/shared/hooks/useSchema';
import {useQueryClient} from '@tanstack/react-query';
import {App, Space, Tag} from 'antd';
import {useCallback, useEffect, useMemo, useRef, useState, type Key} from 'react';
import DaysConfig from './config/days';
import {
  formatWeekendDays,
  parseWeekendDays,
  workCalendarFormSchema,
  type WeekdayKey,
} from './model';

const baseConfig = api['system.work-calendars'];

type WorkCalendarRow = {
  id: string;
  tenantId?: string | null;
  code?: string;
  name?: string;
  weekendDays?: string | WeekdayKey[];
  builtIn?: boolean;
  enabled?: boolean;
  sort?: number;
  description?: string;
};

const WorkCalendarSession = () => {
  const operation = useOperationScope();
  const queryScope = useQueryScope();
  const inTenantScope = Boolean(queryScope[0] && queryScope[0] !== '__platform__' && queryScope[0] !== '__system__');
  const queryClient = useQueryClient();
  const {message} = App.useApp();
  const [selectedCalendar, setSelectedCalendar] = useState<WorkCalendarRow>();
  const [formOpen, setFormOpen] = useState(false);
  const [copying, setCopying] = useState(false);
  const [childLocked, setChildLocked] = useState(false);
  const childLock = useRef(false);

  const interactionLock = useCallback((locked: boolean) => {
    childLock.current = locked;
    setChildLocked(locked);
  }, []);

  const {t, ensure, locale} = useI18n();
  const permissions = useSchema(baseConfig.baseUrl, {staleTime: 30_000, retry: false});

  useEffect(() => {
    void ensure([...baseConfig.i18nNamespaces, 'table', 'common']);
  }, [ensure, locale]);

  const closeDrawer = useCallback(() => {
    if (!operation.current() || !operation.isSelected() || childLock.current) return;
    setSelectedCalendar(undefined);
    setChildLocked(false);
  }, [operation.current, operation.isSelected]);

  const handleCopyToTenant = useCallback(
    async (row: WorkCalendarRow) => {
      if (!inTenantScope || row.tenantId || copying) return;
      setCopying(true);
      try {
        await post(`${baseConfig.baseUrl}/${encodeURIComponent(row.id)}/copy-to-tenant`, {});
        message.success(
          t(
            'workCalendars.notice.copySuccess',
            '已成功复制到本组织，所有引用该日历编码的公式将自动生效组织自定义安排。',
          ),
        );
        await queryClient.invalidateQueries({
          queryKey: scopedQueryKey(queryScope, [baseConfig.baseUrl, baseConfig.name]),
        });
      } catch (error) {
        message.error(
          resolveApiErrorMessage(
            error,
            t('workCalendars.notice.copyFailed', '复制到本组织失败，请稍后重试。'),
          ),
        );
      } finally {
        setCopying(false);
      }
    },
    [copying, inTenantScope, message, queryClient, queryScope, t],
  );

  const customButtonEvents = useMemo(
    () => ({
      'config.days': (_keys: Key[], rows: WorkCalendarRow[]) => {
        if (
          !operation.current() ||
          !operation.isSelected() ||
          selectedCalendar ||
          formOpen ||
          childLocked ||
          permissions.error ||
          !permissions.data?.buttons.some((button) => button.key === 'config.days') ||
          rows.length !== 1 ||
          !hasRecordIdentity(rows[0])
        ) {
          return;
        }
        setSelectedCalendar(structuredClone(rows[0]));
      },
      'copy.tenant': (_keys: Key[], rows: WorkCalendarRow[]) => {
        if (
          !operation.current() ||
          !operation.isSelected() ||
          selectedCalendar ||
          formOpen ||
          childLocked ||
          copying ||
          !inTenantScope ||
          rows.length !== 1 ||
          !hasRecordIdentity(rows[0]) ||
          rows[0].tenantId
        ) {
          return;
        }
        void handleCopyToTenant(rows[0]);
      },
    }),
    [
      childLocked,
      copying,
      formOpen,
      handleCopyToTenant,
      inTenantScope,
      operation.current,
      operation.isSelected,
      permissions.data,
      permissions.error,
      selectedCalendar,
    ],
  );

  const weekdayLabels = useMemo<Record<WeekdayKey, string>>(
    () => ({
      MONDAY: t('workCalendars.weekday.MONDAY', '周一'),
      TUESDAY: t('workCalendars.weekday.TUESDAY', '周二'),
      WEDNESDAY: t('workCalendars.weekday.WEDNESDAY', '周三'),
      THURSDAY: t('workCalendars.weekday.THURSDAY', '周四'),
      FRIDAY: t('workCalendars.weekday.FRIDAY', '周五'),
      SATURDAY: t('workCalendars.weekday.SATURDAY', '周六'),
      SUNDAY: t('workCalendars.weekday.SUNDAY', '周日'),
    }),
    [t],
  );

  const formSchemaTransform = useCallback(
    (schema: TableSchema) => workCalendarFormSchema(schema, weekdayLabels),
    [weekdayLabels],
  );

  const loadEditingRecord = useCallback(
    async (record: WorkCalendarRow): Promise<WorkCalendarRow> => ({
      ...record,
      weekendDays: parseWeekendDays(record.weekendDays),
    }),
    [],
  );

  const columnOverrides = useMemo(
    () => ({
      builtIn: {
        render: (_value: unknown, record: WorkCalendarRow) =>
          record.tenantId ? (
            <Tag color="green">{t('workCalendars.scope.tenant', '组织专属')}</Tag>
          ) : (
            <Tag color="blue">{t('workCalendars.scope.platform', '平台模板')}</Tag>
          ),
      },
      weekendDays: {
        render: (value: unknown) => {
          const days = parseWeekendDays(value);
          if (days.length === 0) {
            return <Tag>{t('workCalendars.weekendDays.none', '无固定休息日')}</Tag>;
          }
          return (
            <Space size={[4, 4]} wrap>
              {days.map((day) => (
                <Tag key={day}>{weekdayLabels[day]}</Tag>
              ))}
            </Space>
          );
        },
      },
    }),
    [t, weekdayLabels],
  );

  const isButtonVisible = useCallback(
    (button: {key?: string}) => {
      if (button.key === 'copy.tenant') {
        return inTenantScope;
      }
      return true;
    },
    [inTenantScope],
  );

  const isButtonDisabled = useCallback(
    (button: {key?: string}, _keys: Key[], rows: WorkCalendarRow[]) => {
      if (
        selectedCalendar ||
        childLocked ||
        copying ||
        !operation.selected ||
        permissions.error ||
        !permissions.data
      ) {
        return true;
      }
      if (button.key === 'config.days') {
        return rows.length !== 1 || !hasRecordIdentity(rows[0]);
      }
      if (button.key === 'copy.tenant') {
        return (
          !inTenantScope ||
          rows.length !== 1 ||
          !hasRecordIdentity(rows[0]) ||
          Boolean(rows[0].tenantId)
        );
      }
      if (button.key === 'edit') {
        return (
          rows.length !== 1 ||
          !hasRecordIdentity(rows[0]) ||
          (inTenantScope && !rows[0].tenantId)
        );
      }
      if (button.key === 'delete') {
        return (
          rows.length === 0 ||
          rows.some((row) => Boolean(row.builtIn) || (inTenantScope && !row.tenantId))
        );
      }
      return false;
    },
    [
      childLocked,
      copying,
      inTenantScope,
      operation.selected,
      permissions.data,
      permissions.error,
      selectedCalendar,
    ],
  );

  const drawerReadOnly = Boolean(inTenantScope && selectedCalendar && !selectedCalendar.tenantId);

  return (
    <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column'}}>
      <SimpleTable<WorkCalendarRow>
        {...baseConfig}
        schemaStaleTime={30_000}
        initialValues={{weekendDays: ['SATURDAY', 'SUNDAY'], enabled: true, sort: 0}}
        formSchemaTransform={formSchemaTransform}
        loadEditingRecord={loadEditingRecord}
        beforeSubmit={({formData}) => ({
          ...formData,
          weekendDays: formatWeekendDays(formData?.weekendDays),
        })}
        columnOverrides={columnOverrides}
        customButtonEvents={customButtonEvents}
        drawerOpen={formOpen}
        onDrawerOpenChange={setFormOpen}
        confirmDiscard
        isButtonVisible={isButtonVisible}
        isButtonDisabled={isButtonDisabled}
        rowSelection={{isRowSelectable: () => !selectedCalendar}}
      />
      <ResourceDrawer
        rootClassName="work-calendar-days-config"
        title={
          selectedCalendar?.name
            ? `${t('workCalendars.button.configDays', '配置节假日')} · ${selectedCalendar.name} (${selectedCalendar.code ?? ''})`
            : t('workCalendars.button.configDays', '配置节假日')
        }
        open={Boolean(selectedCalendar)}
        locked={childLocked}
        onClose={closeDrawer}
      >
        {selectedCalendar?.id && (
          <DaysConfig
            calendarId={selectedCalendar.id}
            readOnly={drawerReadOnly}
            onInteractionLockChange={interactionLock}
          />
        )}
      </ResourceDrawer>
    </div>
  );
};

export default function WorkCalendar() {
  return <WorkCalendarSession key={JSON.stringify(useQueryScope())} />;
}
