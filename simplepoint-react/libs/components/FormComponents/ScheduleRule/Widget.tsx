import {useCallback, useEffect, useMemo, useState} from 'react';
import type {WidgetProps} from '@rjsf/utils';
import {Alert, Button, DatePicker, Input, InputNumber, Segmented, Select, Space, Tag, Typography} from 'antd';
import dayjs from 'dayjs';
import {get, post} from '@simplepoint/shared/api/methods';
import {useData} from '@simplepoint/shared/api/methods';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {
  buildCronFromPreset,
  formatScheduleSummary,
  normalizeScheduleRule,
  parseCronPreset,
  serializeScheduleRule,
  splitInterval,
  TIME_ZONE_OPTIONS,
  toIntervalSeconds,
  type CronPreset,
  type HolidayPolicy,
  type IntervalUnit,
  type ScheduleMode,
  type ScheduleRuleValue,
  type WorkCalendarOption,
} from './model';

type SchedulePreviewResponse = {
  timeZone: string;
  calendarCode?: string | null;
  nextFireTimes: string[];
};

type ScheduleRuleEditorProps = {
  value?: unknown;
  onChange?: (next: ScheduleRuleValue) => void;
  disabled?: boolean;
  allowedModes?: ScheduleMode[];
  defaultTimeZone?: string;
  allowHolidayPolicy?: boolean;
  minIntervalSeconds?: number;
};

const WEEKDAY_OPTIONS = [
  {value: 1, label: '周一'},
  {value: 2, label: '周二'},
  {value: 3, label: '周三'},
  {value: 4, label: '周四'},
  {value: 5, label: '周五'},
  {value: 6, label: '周六'},
  {value: 0, label: '周日'},
];

/** Visual schedule rule editor shared by the unified Scheduler Center and APP field.schedule-rule. */
export function ScheduleRuleEditor({
  value,
  onChange,
  disabled = false,
  allowedModes,
  defaultTimeZone = 'Asia/Shanghai',
  allowHolidayPolicy = true,
  minIntervalSeconds = 60,
}: ScheduleRuleEditorProps) {
  const {t, ensure, locale} = useI18n();
  useEffect(() => {void ensure(['scheduler']);}, [ensure, locale]);

  const modes = useMemo<ScheduleMode[]>(
    () => (allowedModes && allowedModes.length > 0 ? allowedModes : ['ONCE', 'CRON', 'INTERVAL']),
    [allowedModes],
  );
  const rule = useMemo(() => {
    const normalized = normalizeScheduleRule(value, defaultTimeZone);
    if (!modes.includes(normalized.mode)) {
      return {...normalized, mode: modes[0]};
    }
    return normalized;
  }, [value, defaultTimeZone, modes]);

  const parsedCron = useMemo(() => parseCronPreset(rule.cronExpression), [rule.cronExpression]);
  const [presetMode, setPresetMode] = useState<CronPreset>(parsedCron.preset);
  useEffect(() => {
    if (parsedCron.preset !== 'CUSTOM') setPresetMode(parsedCron.preset);
  }, [parsedCron.preset]);

  const intervalParts = useMemo(() => splitInterval(rule.intervalSeconds), [rule.intervalSeconds]);
  const [intervalUnit, setIntervalUnit] = useState<IntervalUnit>(intervalParts.unit);
  const [intervalVal, setIntervalVal] = useState<number>(intervalParts.value);
  useEffect(() => {
    setIntervalUnit(intervalParts.unit);
    setIntervalVal(intervalParts.value);
  }, [intervalParts.unit, intervalParts.value]);

  const calendarsQuery = useData(
    ['scheduler', 'calendars'],
    ({signal}) => get<WorkCalendarOption[]>('/scheduler/jobs/calendars', undefined, {signal, notifyOnError: false}),
    {retry: false, staleTime: 60_000},
  );
  const calendars = calendarsQuery.data ?? [];

  const [previewLoading, setPreviewLoading] = useState(false);
  const [previewTimes, setPreviewTimes] = useState<string[] | null>(null);
  const [previewError, setPreviewError] = useState<string>('');

  const emit = useCallback((patch: Partial<ScheduleRuleValue>) => {
    const next = serializeScheduleRule({...rule, ...patch});
    onChange?.(next);
    setPreviewTimes(null);
    setPreviewError('');
  }, [onChange, rule]);

  const runPreview = useCallback(async () => {
    setPreviewLoading(true);
    setPreviewError('');
    try {
      const result = await post<SchedulePreviewResponse>(
        '/scheduler/jobs/preview',
        {schedule: serializeScheduleRule(rule), count: 5},
        {notifyOnError: false},
      );
      setPreviewTimes(result?.nextFireTimes ?? []);
    } catch (cause) {
      setPreviewTimes(null);
      setPreviewError(resolveApiErrorMessage(cause, t('scheduler.preview.failed', '调度规则预览失败，请检查配置')));
    } finally {
      setPreviewLoading(false);
    }
  }, [rule, t]);

  const modeLabel = (mode: ScheduleMode) =>
    mode === 'ONCE'
      ? t('scheduler.mode.ONCE', '单次触发')
      : mode === 'CRON'
        ? t('scheduler.mode.CRON', '周期调度')
        : t('scheduler.mode.INTERVAL', '固定间隔');

  if (disabled) {
    return (
      <div style={{padding: '8px 12px', borderRadius: 6, background: 'rgba(0,0,0,0.03)', border: '1px solid rgba(0,0,0,0.08)'}}>
        <Space wrap size={6}>
          <Tag color="blue">{modeLabel(rule.mode)}</Tag>
          <Typography.Text>{formatScheduleSummary(rule, iso => formatDateTime(iso, locale))}</Typography.Text>
          <Tag>{rule.timeZone}</Tag>
        </Space>
      </div>
    );
  }

  return (
    <div style={{
      display: 'flex', flexDirection: 'column', gap: 10, padding: 12,
      borderRadius: 8, border: '1px solid rgba(0,0,0,0.1)', background: 'rgba(0,0,0,0.015)',
    }}>
      <Space wrap align="center" style={{justifyContent: 'space-between', width: '100%'}}>
        <Segmented
          value={rule.mode}
          onChange={nextMode => {
            const mode = nextMode as ScheduleMode;
            emit({
              mode,
              fireAt: mode === 'ONCE' ? (rule.fireAt || dayjs().add(10, 'minute').toISOString()) : null,
              cronExpression: mode === 'CRON' ? (rule.cronExpression || '0 9 * * *') : null,
              intervalSeconds: mode === 'INTERVAL' ? (rule.intervalSeconds || Math.max(minIntervalSeconds, 300)) : null,
            });
          }}
          options={modes.map(m => ({
            value: m,
            label: m === 'ONCE'
              ? t('scheduler.mode.ONCE', '单次触发')
              : m === 'CRON'
                ? t('scheduler.mode.CRON', '周期调度')
                : t('scheduler.mode.INTERVAL', '固定间隔'),
          }))}
        />
        <Button size="small" loading={previewLoading} onClick={() => void runPreview()}>
          {t('scheduler.action.preview', '预览触发时间')}
        </Button>
      </Space>

      {rule.mode === 'ONCE' && (
        <Space wrap align="center">
          <Typography.Text type="secondary">{t('scheduler.field.fireAt', '触发时间')}：</Typography.Text>
          <DatePicker
            showTime
            value={rule.fireAt ? dayjs(rule.fireAt) : null}
            onChange={dt => emit({fireAt: dt ? dt.toISOString() : null})}
            style={{minWidth: 220}}
          />
        </Space>
      )}

      {rule.mode === 'CRON' && (
        <Space direction="vertical" size={8} style={{width: '100%'}}>
          <Space wrap align="center">
            <Typography.Text type="secondary">{t('scheduler.field.cronPreset', '周期预设')}：</Typography.Text>
            <Select<CronPreset>
              value={presetMode}
              style={{width: 140}}
              options={[
                {value: 'DAILY', label: t('scheduler.preset.DAILY', '每天')},
                {value: 'WEEKLY', label: t('scheduler.preset.WEEKLY', '每周')},
                {value: 'MONTHLY', label: t('scheduler.preset.MONTHLY', '每月')},
                {value: 'CUSTOM', label: t('scheduler.preset.CUSTOM', '自定义 Cron')},
              ]}
              onChange={nextPreset => {
                setPresetMode(nextPreset);
                if (nextPreset !== 'CUSTOM') {
                  emit({cronExpression: buildCronFromPreset({...parsedCron, preset: nextPreset}, rule.cronExpression)});
                }
              }}
            />
            {presetMode === 'WEEKLY' && (
              <Select<number>
                value={parsedCron.dayOfWeek}
                style={{width: 96}}
                options={WEEKDAY_OPTIONS}
                onChange={dayOfWeek => emit({cronExpression: buildCronFromPreset({...parsedCron, preset: 'WEEKLY', dayOfWeek})})}
              />
            )}
            {presetMode === 'MONTHLY' && (
              <Space size={4}>
                <InputNumber
                  min={1}
                  max={31}
                  value={parsedCron.dayOfMonth}
                  style={{width: 72}}
                  onChange={v => emit({cronExpression: buildCronFromPreset({...parsedCron, preset: 'MONTHLY', dayOfMonth: Number(v || 1)})})}
                />
                <Typography.Text type="secondary">日</Typography.Text>
              </Space>
            )}
            {presetMode !== 'CUSTOM' && (
              <Space size={4}>
                <InputNumber
                  min={0}
                  max={23}
                  value={parsedCron.hour}
                  style={{width: 64}}
                  onChange={v => emit({cronExpression: buildCronFromPreset({...parsedCron, preset: presetMode, hour: Number(v ?? 0)})})}
                />
                <Typography.Text>:</Typography.Text>
                <InputNumber
                  min={0}
                  max={59}
                  value={parsedCron.minute}
                  style={{width: 64}}
                  onChange={v => emit({cronExpression: buildCronFromPreset({...parsedCron, preset: presetMode, minute: Number(v ?? 0)})})}
                />
              </Space>
            )}
          </Space>
          <Space wrap align="center" style={{width: '100%'}}>
            <Typography.Text type="secondary">{t('scheduler.field.cronExpression', 'Cron 表达式')}：</Typography.Text>
            <Input
              value={rule.cronExpression ?? ''}
              placeholder="0 9 * * 1-5"
              style={{width: 240, fontFamily: 'monospace'}}
              onChange={event => {
                setPresetMode('CUSTOM');
                emit({cronExpression: event.target.value});
              }}
            />
          </Space>
        </Space>
      )}

      {rule.mode === 'INTERVAL' && (
        <Space wrap align="center">
          <Typography.Text type="secondary">{t('scheduler.field.intervalValue', '间隔周期')}：</Typography.Text>
          <InputNumber
            min={1}
            max={999999}
            value={intervalVal}
            style={{width: 110}}
            onChange={v => {
              const nextVal = Math.max(1, Number(v || 1));
              setIntervalVal(nextVal);
              emit({intervalSeconds: toIntervalSeconds(nextVal, intervalUnit)});
            }}
          />
          <Select<IntervalUnit>
            value={intervalUnit}
            style={{width: 96}}
            options={[
              {value: 'seconds', label: t('scheduler.unit.seconds', '秒')},
              {value: 'minutes', label: t('scheduler.unit.minutes', '分钟')},
              {value: 'hours', label: t('scheduler.unit.hours', '小时')},
              {value: 'days', label: t('scheduler.unit.days', '天')},
            ]}
            onChange={nextUnit => {
              setIntervalUnit(nextUnit);
              emit({intervalSeconds: toIntervalSeconds(intervalVal, nextUnit)});
            }}
          />
          <Typography.Text type="secondary" style={{fontSize: 12}}>
            ({rule.intervalSeconds ?? 300}s)
          </Typography.Text>
        </Space>
      )}

      <Space wrap size={12}>
        <Space size={6}>
          <Typography.Text type="secondary">{t('scheduler.field.timeZone', '时区')}：</Typography.Text>
          <Select<string>
            value={rule.timeZone}
            style={{width: 200}}
            options={[...TIME_ZONE_OPTIONS]}
            onChange={timeZone => emit({timeZone})}
          />
        </Space>
        {allowHolidayPolicy && (
          <>
            <Space size={6}>
              <Typography.Text type="secondary">{t('scheduler.field.calendarCode', '工作日历')}：</Typography.Text>
              <Select<string>
                value={rule.calendarCode ?? ''}
                style={{width: 190}}
                options={[
                  {value: '', label: t('scheduler.calendar.none', '不绑定工作日历')},
                  ...calendars.map(c => ({value: c.code, label: `${c.name} (${c.code})`})),
                ]}
                onChange={cal => emit({calendarCode: cal || null})}
              />
            </Space>
            {rule.calendarCode && (
              <Space size={6}>
                <Typography.Text type="secondary">{t('scheduler.field.holidayPolicy', '节假日策略')}：</Typography.Text>
                <Select<HolidayPolicy>
                  value={rule.holidayPolicy}
                  style={{width: 170}}
                  options={[
                    {value: 'RUN', label: t('scheduler.holiday.RUN', '照常执行')},
                    {value: 'SKIP', label: t('scheduler.holiday.SKIP', '节假日跳过')},
                    {value: 'NEXT_WORKDAY', label: t('scheduler.holiday.NEXT_WORKDAY', '顺延至下一工作日')},
                  ]}
                  onChange={holidayPolicy => emit({holidayPolicy})}
                />
              </Space>
            )}
          </>
        )}
      </Space>

      {previewError && <Alert type="error" showIcon title={previewError}/>}
      {previewTimes && (
        <div style={{padding: '8px 10px', borderRadius: 6, background: 'rgba(22,119,255,0.05)', border: '1px solid rgba(22,119,255,0.2)'}}>
          <Typography.Text strong style={{fontSize: 12, display: 'block', marginBottom: 4}}>
            {t('scheduler.preview.title', '未来 5 次预计触发时间')}
          </Typography.Text>
          {previewTimes.length === 0 ? (
            <Typography.Text type="secondary" style={{fontSize: 12}}>
              {t('scheduler.preview.empty', '当前规则在有效期内无待触发时间')}
            </Typography.Text>
          ) : (
            <Space wrap size={6}>
              {previewTimes.map((iso, index) => (
                <Tag key={`${iso}-${index}`} color="processing">
                  #{index + 1} {formatDateTime(iso, locale)}
                </Tag>
              ))}
            </Space>
          )}
        </div>
      )}
    </div>
  );
}

/** RJSF SForm widget supporting both structured object values and JSON-string APP form values. */
export default function ScheduleRuleWidget({value, onChange, disabled, readonly, schema, options}: WidgetProps) {
  const isJsonString = schema.type === 'string' || schema['x-json-value'] === true || options.jsonString === true;
  const compProps = (options.componentProperties ?? {}) as Record<string, {value?: string | null} | undefined>;
  const allowedModesRaw = (options.allowedModes as string[] | undefined)
    ?? (compProps.allowedModes?.value ? compProps.allowedModes.value.split(',').map(s => s.trim()).filter(Boolean) : undefined);
  const allowedModes = allowedModesRaw?.filter((m): m is ScheduleMode => m === 'ONCE' || m === 'CRON' || m === 'INTERVAL');
  const defaultTimeZone = (typeof options.defaultTimeZone === 'string' ? options.defaultTimeZone : compProps.defaultTimeZone?.value) || 'Asia/Shanghai';
  const allowHolidayPolicy = options.allowHolidayPolicy !== false && compProps.allowHolidayPolicy?.value !== 'false';
  const minIntervalSeconds = typeof options.minIntervalSeconds === 'number' ? options.minIntervalSeconds : 60;

  const handleChange = useCallback((next: ScheduleRuleValue) => {
    onChange(isJsonString ? JSON.stringify(next) : next);
  }, [isJsonString, onChange]);

  return (
    <ScheduleRuleEditor
      value={value}
      onChange={handleChange}
      disabled={Boolean(disabled || readonly)}
      allowedModes={allowedModes}
      defaultTimeZone={defaultTimeZone}
      allowHolidayPolicy={allowHolidayPolicy}
      minIntervalSeconds={minIntervalSeconds}
    />
  );
}
