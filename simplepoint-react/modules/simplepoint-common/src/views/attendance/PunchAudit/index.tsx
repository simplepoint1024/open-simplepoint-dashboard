import ReferenceLabel from '@simplepoint/components/ReferenceLabel';
import SimpleTable from '@simplepoint/components/SimpleTable';
import type {
  SimpleTableColumnOverride,
  SimpleTablePageRequest,
} from '@simplepoint/components/SimpleTable/types';
import StatusTag from '@simplepoint/components/StatusTag';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import type {TableSchema} from '@simplepoint/shared/hooks/useSchema';
import {Space} from 'antd';
import {useCallback, useEffect, useMemo, useState} from 'react';
import {
  attendanceApi,
  attendancePageUrls,
  type PunchAuditView,
  type PunchResultStatus,
} from '@/api/attendance';
import MonthPeriodBar from '../components/MonthPeriodBar';
import {
  currentYearMonth,
  enrichPunchAuditTableSchema,
  formatInstant,
  formatPunchLocation,
  punchStatusMeta,
} from '../components/status';
import '../components/attendance.css';

const TABLE_NAME = 'attendance-punches';
const I18N_NAMESPACES = ['attendance', 'table', 'common'];

function PunchAuditViewPage() {
  const {t, ensure, locale} = useI18n();

  useEffect(() => {
    void ensure(I18N_NAMESPACES);
  }, [ensure, locale]);

  const [month, setMonth] = useState<string>(currentYearMonth);

  const loadPage = useCallback(
    (request: SimpleTablePageRequest) =>
      attendanceApi.queryPunchesPage(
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

  const schemaTransform = useCallback(
    (schema: TableSchema) =>
      enrichPunchAuditTableSchema(schema, {
        checkIn: t('attendance.punch.checkIn', '上班卡'),
        checkOut: t('attendance.punch.checkOut', '下班卡'),
      }),
    [t],
  );

  const columnOverrides = useMemo<Record<string, SimpleTableColumnOverride<PunchAuditView>>>(
    () => ({
      workDate: {width: 112, fixed: 'left'},
      userName: {
        width: 125,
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
      punchType: {
        width: 96,
        render: (value: unknown) =>
          value === 'CHECK_IN'
            ? t('attendance.punch.checkIn', '上班卡')
            : t('attendance.punch.checkOut', '下班卡'),
      },
      status: {
        width: 118,
        render: (value: unknown) => {
          const meta = punchStatusMeta(value as PunchResultStatus);
          return <StatusTag label={meta.label} tone={meta.tone} />;
        },
      },
      punchedAt: {
        width: 175,
        render: (value: unknown) =>
          formatInstant(typeof value === 'string' ? value : null, locale),
      },
      address: {
        width: 240,
        ellipsis: true,
        render: (_value: unknown, record) => formatPunchLocation(record),
      },
      distanceMeters: {
        width: 100,
        render: (value: unknown) =>
          typeof value === 'number' && Number.isFinite(value) ? `${Math.round(value)}m` : '—',
      },
      outOfRange: {
        width: 165,
        render: (_value: unknown, record) => (
          <Space size={4}>
            {record.fieldWork ? (
              <StatusTag label={t('attendance.flag.fieldWork', '外勤')} tone="warning" />
            ) : null}
            {record.mockDetected ? (
              <StatusTag label={t('attendance.flag.mock', '疑似模拟定位')} tone="error" />
            ) : null}
            {!record.fieldWork && !record.mockDetected ? (
              <StatusTag label={t('attendance.flag.clean', '正常校验')} tone="success" />
            ) : null}
          </Space>
        ),
      },
      fieldWork: {
        width: 90,
        render: (value: unknown) =>
          value === true ? (
            <StatusTag label={t('common.yes', '是')} tone="warning" />
          ) : (
            <StatusTag label={t('common.no', '否')} tone="neutral" />
          ),
      },
      mockDetected: {
        width: 115,
        render: (value: unknown) =>
          value === true ? (
            <StatusTag label={t('attendance.flag.mock', '疑似模拟定位')} tone="error" />
          ) : (
            <StatusTag label={t('common.no', '否')} tone="success" />
          ),
      },
      deviceId: {
        width: 150,
        ellipsis: true,
        render: (value: unknown) => (typeof value === 'string' && value ? value : '—'),
      },
      matchedSiteName: {
        width: 140,
        render: (value: unknown) => (typeof value === 'string' && value ? value : '—'),
      },
      matchedWifiSsid: {
        width: 140,
        render: (value: unknown) => (typeof value === 'string' && value ? value : '—'),
      },
      fieldWorkReason: {
        width: 180,
        ellipsis: true,
        render: (value: unknown) => (typeof value === 'string' && value ? value : '—'),
      },
    }),
    [locale, t],
  );

  return (
    <div className="sp-attendance-page">
      <div className="sp-attendance-period-bar">
        <MonthPeriodBar month={month} onChange={setMonth} />
      </div>

      <div className="sp-attendance-table-wrap">
        <SimpleTable<PunchAuditView>
          baseUrl={attendancePageUrls.punches}
          name={TABLE_NAME}
          storageKey="attendance.punches"
          i18nNamespaces={I18N_NAMESPACES}
          schemaStaleTime={30_000}
          queryContext={month}
          loadPage={loadPage}
          allowTabEviction
          schemaTransform={schemaTransform}
          columnOverrides={columnOverrides}
        />
      </div>
    </div>
  );
}

export default function PunchAuditPage() {
  return <PunchAuditViewPage key={JSON.stringify(useQueryScope())} />;
}
