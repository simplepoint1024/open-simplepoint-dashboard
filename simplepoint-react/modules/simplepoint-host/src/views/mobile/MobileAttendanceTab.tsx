import {useI18n} from '@/layouts/i18n/useI18n';
import StatusTag, {type StatusTone} from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {AimOutlined, CheckCircleOutlined, ClockCircleOutlined, CompassOutlined} from '@simplepoint/shared/types/icon';
import {Alert, App as AntdApp, Empty, Input, Spin, Switch, Tag} from 'antd';
import React, {useCallback, useEffect, useRef, useState} from 'react';
import {
  type MobilePunchRecord,
  type MobileTodayAttendance,
  type PunchResultStatus,
  type PunchType,
  createClientIdempotencyKey,
  isEnglishLocale,
  onKeyActivate,
  submitAttendancePunch,
} from './api';

export interface MobileAttendanceTabProps {
  today: MobileTodayAttendance | null;
  loading: boolean;
  error?: string | null;
  onRefresh: () => void;
}

interface GeoSnapshot {
  status: 'idle' | 'locating' | 'ready' | 'unavailable';
  latitude?: number;
  longitude?: number;
  accuracyMeters?: number;
  errorMessage?: string;
}

function punchStatusPresentation(status: PunchResultStatus, isEn: boolean): {label: string; tone: StatusTone} {
  switch (status) {
    case 'NORMAL':
      return {label: isEn ? 'Normal' : '正常', tone: 'success'};
    case 'LATE':
      return {label: isEn ? 'Late' : '迟到', tone: 'warning'};
    case 'EARLY_LEAVE':
      return {label: isEn ? 'Early' : '早退', tone: 'warning'};
    case 'OUTSIDE_FIELD':
      return {label: isEn ? 'Field' : '外勤', tone: 'processing'};
    case 'SUSPECTED_MOCK':
      return {label: isEn ? 'Flagged' : '定位异常', tone: 'error'};
    default:
      return {label: status, tone: 'neutral'};
  }
}

function formatClock(nowMs: number): string {
  const date = new Date(nowMs);
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`;
}

export const MobileAttendanceTab: React.FC<MobileAttendanceTabProps> = ({today, loading, error, onRefresh}) => {
  const {locale} = useI18n();
  const {message} = AntdApp.useApp();
  const isEn = isEnglishLocale(locale);
  const pick = (zh: string, en: string) => (isEn ? en : zh);

  const [clockOffsetMs, setClockOffsetMs] = useState(0);
  const [clockText, setClockText] = useState(() => formatClock(Date.now()));
  const [punchType, setPunchType] = useState<PunchType>('CHECK_IN');
  const [fieldWork, setFieldWork] = useState(false);
  const [fieldWorkReason, setFieldWorkReason] = useState('');
  const [geo, setGeo] = useState<GeoSnapshot>({status: 'idle'});
  const [punching, setPunching] = useState(false);
  const [lastPunch, setLastPunch] = useState<MobilePunchRecord | null>(null);
  const punchLockRef = useRef(false);

  useEffect(() => {
    if (today?.serverNow) {
      const serverMs = Date.parse(today.serverNow);
      if (Number.isFinite(serverMs)) {
        setClockOffsetMs(serverMs - Date.now());
      }
    }
    if (today) {
      setPunchType(today.checkIn && !today.checkOut ? 'CHECK_OUT' : 'CHECK_IN');
    }
  }, [today]);

  useEffect(() => {
    setClockText(formatClock(Date.now() + clockOffsetMs));
    const timer = window.setInterval(() => {
      setClockText(formatClock(Date.now() + clockOffsetMs));
    }, 1000);
    return () => window.clearInterval(timer);
  }, [clockOffsetMs]);

  const requestLocation = useCallback(() => {
    if (typeof navigator === 'undefined' || !navigator.geolocation) {
      setGeo({
        status: 'unavailable',
        errorMessage: isEn ? 'Geolocation is not supported by this browser' : '当前浏览器不支持定位服务',
      });
      return;
    }
    setGeo(prev => ({...prev, status: 'locating', errorMessage: undefined}));
    navigator.geolocation.getCurrentPosition(
      pos => {
        setGeo({
          status: 'ready',
          latitude: Number(pos.coords.latitude.toFixed(6)),
          longitude: Number(pos.coords.longitude.toFixed(6)),
          accuracyMeters: Math.round(pos.coords.accuracy),
        });
      },
      err => {
        setGeo({
          status: 'unavailable',
          errorMessage:
            err.code === err.PERMISSION_DENIED
              ? isEn
                ? 'Location permission denied'
                : '未授予定位权限'
              : isEn
                ? 'Unable to acquire GPS fix'
                : '定位获取超时或不可用',
        });
      },
      {enableHighAccuracy: true, timeout: 8000, maximumAge: 30_000},
    );
  }, [isEn]);

  useEffect(() => {
    requestLocation();
  }, [requestLocation]);

  const handlePunch = useCallback(async () => {
    if (punchLockRef.current) return;
    punchLockRef.current = true;
    setPunching(true);
    try {
      const key = createClientIdempotencyKey(`h5-${punchType.toLowerCase()}`);
      const record = await submitAttendancePunch({
        idempotencyKey: key,
        nonce: createClientIdempotencyKey('nonce'),
        punchType,
        latitude: geo.status === 'ready' ? (geo.latitude ?? null) : null,
        longitude: geo.status === 'ready' ? (geo.longitude ?? null) : null,
        accuracyMeters: geo.status === 'ready' ? (geo.accuracyMeters ?? null) : null,
        coordinateSystem: 'WGS84',
        fieldWork,
        fieldWorkReason: fieldWork ? fieldWorkReason.trim() || null : null,
        deviceId: 'h5-pwa',
      });
      setLastPunch(record);
      const statusInfo = punchStatusPresentation(record.status, isEn);
      message.success(
        `${punchType === 'CHECK_IN' ? pick('上班打卡成功', 'Checked in') : pick('下班打卡成功', 'Checked out')} · ${statusInfo.label}`,
      );
      setFieldWorkReason('');
      onRefresh();
    } catch (err) {
      message.error(resolveApiErrorMessage(err, pick('打卡提交失败，请检查考勤规则或定位', 'Punch failed')));
    } finally {
      punchLockRef.current = false;
      setPunching(false);
    }
  }, [fieldWork, fieldWorkReason, geo, isEn, message, onRefresh, punchType]);

  const shiftLabel = today?.effectiveShift
    ? `${today.effectiveShift.name} (${today.effectiveShift.startTime} - ${today.effectiveShift.endTime})`
    : today?.group
      ? `${today.group.name} (${today.group.shiftStartTime} - ${today.group.shiftEndTime})`
      : pick('默认班次', 'Default Shift');

  const punches = today?.punches ?? [];

  return (
    <div>
      <div className="sp-m-section-head">
        <span className="sp-m-section-title">{pick('移动定位打卡', 'Mobile Attendance')}</span>
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'refreshAttendance',
              sort: 0,
              type: 'text',
              size: 'small',
              icon: 'ReloadOutlined',
              text: pick('刷新', 'Refresh'),
              loading,
              disabled: loading || punching,
              onClick: onRefresh,
            },
          ]}
        />
      </div>

      {error ? <Alert type="error" showIcon title={error} style={{marginBottom: 12}} /> : null}

      {loading && !today ? (
        <div className="sp-m-center-state">
          <Spin />
        </div>
      ) : (
        <>
          <div className="sp-m-card sp-m-punch-panel">
            <div className="sp-m-clock-time">{clockText}</div>
            <div className="sp-m-clock-sub">
              {today?.workDate ?? '—'} · {shiftLabel}
            </div>

            <div className="sp-m-mode-switch" role="tablist" aria-label={pick('打卡类型', 'Punch Type')}>
              <div
                role="tab"
                tabIndex={0}
                aria-selected={punchType === 'CHECK_IN'}
                className={`sp-m-mode-pill${punchType === 'CHECK_IN' ? ' sp-m-mode-pill-active' : ''}`}
                onClick={() => setPunchType('CHECK_IN')}
                onKeyDown={onKeyActivate(() => setPunchType('CHECK_IN'))}
              >
                {pick('上班签到', 'Check In')}
              </div>
              <div
                role="tab"
                tabIndex={0}
                aria-selected={punchType === 'CHECK_OUT'}
                className={`sp-m-mode-pill${punchType === 'CHECK_OUT' ? ' sp-m-mode-pill-active' : ''}`}
                onClick={() => setPunchType('CHECK_OUT')}
                onKeyDown={onKeyActivate(() => setPunchType('CHECK_OUT'))}
              >
                {pick('下班签退', 'Check Out')}
              </div>
            </div>

            <div
              role="button"
              tabIndex={0}
              aria-busy={punching}
              className={`sp-m-punch-circle${punchType === 'CHECK_OUT' ? ' checkout' : ''}${punching ? ' busy' : ''}`}
              onClick={() => void handlePunch()}
              onKeyDown={onKeyActivate(() => void handlePunch())}
            >
              <AimOutlined style={{fontSize: 24}} />
              <span className="sp-m-punch-circle-title">
                {punching
                  ? pick('提交中...', 'Submitting...')
                  : punchType === 'CHECK_IN'
                    ? pick('上班打卡', 'Check In')
                    : pick('下班打卡', 'Check Out')}
              </span>
              <span className="sp-m-punch-circle-time">{clockText}</span>
            </div>

            <div className="sp-m-geo-bar">
              <div style={{display: 'flex', alignItems: 'center', gap: 6, minWidth: 0, flex: 1}}>
                <CompassOutlined style={{color: geo.status === 'ready' ? '#10b981' : '#f59e0b', flexShrink: 0}} />
                <span style={{overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap'}}>
                  {geo.status === 'locating'
                    ? pick('正在获取 GPS 定位...', 'Acquiring GPS location...')
                    : geo.status === 'ready'
                      ? `${geo.latitude}, ${geo.longitude}${geo.accuracyMeters ? ` (±${geo.accuracyMeters}m)` : ''}`
                      : geo.errorMessage || pick('未获取定位坐标', 'Location unavailable')}
                </span>
              </div>
              <TableActions
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[
                  {
                    key: 'relocate',
                    sort: 0,
                    type: 'link',
                    size: 'small',
                    icon: 'AimOutlined',
                    text: pick('重新定位', 'Locate'),
                    disabled: geo.status === 'locating' || punching,
                    onClick: requestLocation,
                  },
                ]}
              />
            </div>

            {today?.group?.allowFieldWork !== false ? (
              <div style={{width: '100%', marginTop: 10, textAlign: 'left'}}>
                <div style={{display: 'flex', alignItems: 'center', justifyContent: 'space-between', fontSize: 12.5}}>
                  <span>{pick('外勤打卡模式', 'Field Work Mode')}</span>
                  <Switch size="small" checked={fieldWork} disabled={punching} onChange={setFieldWork} />
                </div>
                {fieldWork ? (
                  <Input
                    style={{marginTop: 8}}
                    maxLength={200}
                    disabled={punching}
                    value={fieldWorkReason}
                    onChange={event => setFieldWorkReason(event.target.value)}
                    placeholder={pick('请输入外勤说明或拜访地点...', 'Enter field work note or location...')}
                  />
                ) : null}
              </div>
            ) : null}
          </div>

          {lastPunch ? (
            <Alert
              type="success"
              showIcon
              icon={<CheckCircleOutlined />}
              style={{marginBottom: 12}}
              title={
                `${lastPunch.punchType === 'CHECK_IN' ? pick('最近上班打卡', 'Latest Check-In') : pick('最近下班打卡', 'Latest Check-Out')} · ${formatDateTime(lastPunch.punchedAt, locale)}`
              }
              description={
                lastPunch.matchedSiteName
                  ? `${pick('匹配地点', 'Site')}: ${lastPunch.matchedSiteName}`
                  : lastPunch.distanceMeters != null
                    ? `${pick('距围栏', 'Distance')}: ${Math.round(lastPunch.distanceMeters)}m`
                    : undefined
              }
            />
          ) : null}

          <div className="sp-m-card">
            <div className="sp-m-card-header">
              <span className="sp-m-card-title">
                <ClockCircleOutlined style={{marginRight: 6}} />
                {pick('今日打卡记录', "Today's Punches")} ({punches.length})
              </span>
            </div>
            {punches.length === 0 ? (
              <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={pick('今日尚无打卡记录', 'No punches recorded today')} />
            ) : (
              <div className="sp-m-list">
                {punches.map(item => {
                  const presentation = punchStatusPresentation(item.status, isEn);
                  return (
                    <div key={item.id} className="sp-m-item-card" style={{padding: '10px 12px'}}>
                      <div className="sp-m-item-head">
                        <div style={{display: 'flex', alignItems: 'center', gap: 6}}>
                          <Tag color={item.punchType === 'CHECK_IN' ? 'blue' : 'green'} variant="filled" style={{marginInlineEnd: 0}}>
                            {item.punchType === 'CHECK_IN' ? pick('上班', 'In') : pick('下班', 'Out')}
                          </Tag>
                          <span className="sp-m-item-title">{formatDateTime(item.punchedAt, locale)}</span>
                        </div>
                        <StatusTag label={presentation.label} tone={presentation.tone} />
                      </div>
                      <div className="sp-m-item-meta">
                        {item.matchedSiteName ? <span>{item.matchedSiteName}</span> : null}
                        {item.matchedWifiSsid ? <span>Wi-Fi: {item.matchedWifiSsid}</span> : null}
                        {item.latitude != null && item.longitude != null ? (
                          <span>
                            ({item.latitude.toFixed(4)}, {item.longitude.toFixed(4)})
                          </span>
                        ) : null}
                        {item.fieldWorkReason ? <span>{item.fieldWorkReason}</span> : null}
                      </div>
                    </div>
                  );
                })}
              </div>
            )}
          </div>
        </>
      )}
    </div>
  );
};

export default MobileAttendanceTab;
