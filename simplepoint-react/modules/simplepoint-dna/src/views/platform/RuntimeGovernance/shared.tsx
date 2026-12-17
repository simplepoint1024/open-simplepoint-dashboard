import api from '@/api';
import DataTable from '@simplepoint/components/DataTable';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import type {SimpleTablePageRequest} from '@simplepoint/components/SimpleTable/types';
import StatusTag from '@simplepoint/components/StatusTag';
import {get} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {normalizePage, type RawPage} from '@simplepoint/shared/types/request';
import {Descriptions, Spin} from 'antd';
import {useMemo} from 'react';
import {formatDateTime} from '../shared';
import {runtimeStatus} from './status';

export const runtimeConfig = api['platform.dna-runtime'];
export const runtimeEndpoint = runtimeConfig.baseUrl;

export type RuntimeModel = {
  id: string;
  displayName: string;
  appId: string;
  formId: string;
  status: string;
  latestVersion: number;
  activeVersion?: number;
  lockVersion: number;
  updatedAt: string;
};

export type RuntimeModelDetail = {
  model: RuntimeModel;
  createdAt?: string;
  schemaJson?: string;
};

export type RuntimeVersion = {
  id: string;
  physicalModelId: string;
  versionNumber: number;
  contractVersion: string;
  schemaChecksum: string;
  createdAt: string;
};

export type RuntimeMigration = {
  id: string;
  physicalModelId: string;
  fromVersion?: number;
  targetVersion: number;
  status: string;
  risk?: string;
  dialectId?: string;
  errorCode?: string;
  expectedModelVersion: number;
  startedAt: string;
  finishedAt?: string;
};

export type RuntimeAudit = {
  id: string;
  eventType: string;
  occurredAt: string;
  actorId: string;
  physicalModelId: string;
  dataSourceId: string;
  affectedRows?: number;
  durationMillis: number;
  outcome: string;
  errorCode?: string;
};

export type RuntimeStep = {
  sequence: number;
  operation: string;
  logicalObject: string;
  risk: string;
  status?: string;
  attempts?: number;
  errorCode?: string;
};

export type RuntimePlan = {
  physicalModelId: string;
  targetVersion: number;
  dialectId: string;
  actualChecksum: string;
  targetChecksum: string;
  risk: string;
  steps: RuntimeStep[];
};

export type RuntimeReview = {
  plan: RuntimePlan;
  expectedVersion: number;
  canPublish: boolean;
};

export type RuntimePublication = {
  migrationId: string;
  physicalModelId: string;
  fromVersion?: number;
  targetVersion: number;
  status: string;
  risk?: string;
  dialectId?: string;
  errorCode?: string;
  steps: RuntimeStep[];
};

export const recoverableStatuses = new Set(['VALIDATING', 'READY', 'MIGRATING', 'VERIFYING']);

export const runtimePageLoader =
  <T,>(path: string) =>
  async ({page, size, filters, sort, signal}: SimpleTablePageRequest) =>
    normalizePage(
      await get<RawPage<T>>(
        runtimeEndpoint + path,
        {
          ...filters,
          page,
          size,
          ...(sort ? {sort} : {}),
        },
        {signal, notifyOnError: false},
      ),
    );

export const runtimeStepColumns = (t: (key: string, fallback?: string) => string) => [
  {title: t('dna.runtime.column.sequence', '序号'), dataIndex: 'sequence', width: 80},
  {title: t('dna.runtime.column.operation', '操作'), dataIndex: 'operation', width: 180},
  {title: t('dna.runtime.column.logicalObject', '逻辑对象'), dataIndex: 'logicalObject', width: 220},
  {
    title: t('dna.runtime.column.risk', '风险'),
    dataIndex: 'risk',
    width: 130,
    render: (value: string) => <StatusTag {...runtimeStatus(value, t)} />,
  },
  {
    title: t('dna.runtime.column.status', '状态'),
    dataIndex: 'status',
    width: 130,
    render: (value?: string) => (value ? <StatusTag {...runtimeStatus(value, t)} /> : '—'),
  },
  {title: t('dna.runtime.column.attempts', '尝试次数'), dataIndex: 'attempts', width: 110},
  {
    title: t('dna.runtime.column.errorCode', '错误码'),
    dataIndex: 'errorCode',
    width: 260,
    render: (value?: string) => value || '—',
  },
];

export const useRuntimeColumns = () => {
  const {t} = useI18n();
  const commonDateColumns = useMemo(
    () => ({
      updatedAt: {width: 180, render: (value?: string) => formatDateTime(value)},
      createdAt: {width: 180, render: (value?: string) => formatDateTime(value)},
      startedAt: {width: 180, render: (value?: string) => formatDateTime(value)},
      finishedAt: {width: 180, render: (value?: string) => formatDateTime(value)},
      occurredAt: {width: 180, render: (value?: string) => formatDateTime(value)},
    }),
    [],
  );
  const statusColumns = useMemo(
    () => ({
      status: {width: 130, render: (value: string) => <StatusTag {...runtimeStatus(value, t)} />},
      risk: {
        width: 130,
        render: (value?: string) => (value ? <StatusTag {...runtimeStatus(value, t)} /> : '—'),
      },
      outcome: {width: 130, render: (value: string) => <StatusTag {...runtimeStatus(value, t)} />},
    }),
    [t],
  );
  const detailColumns = useMemo(() => runtimeStepColumns(t), [t]);
  return {commonDateColumns, statusColumns, detailColumns};
};

type MigrationDetailDrawerProps = {
  publication?: RuntimePublication;
  loading: boolean;
  onClose: () => void;
};

export function MigrationDetailDrawer({publication, loading, onClose}: MigrationDetailDrawerProps) {
  const {t} = useI18n();
  const detailColumns = useMemo(() => runtimeStepColumns(t), [t]);

  return (
    <ResourceDrawer
      placement="right"
      defaultWidth={960}
      title={t('dna.runtime.migration.title', '迁移详情')}
      open={Boolean(publication)}
      onClose={onClose}
    >
      <Spin spinning={loading}>
        {publication ? (
          <>
            <Descriptions size="small" column={2} style={{marginBottom: 16}}>
              <Descriptions.Item label={t('dna.runtime.column.status', '状态')}>
                <StatusTag {...runtimeStatus(publication.status, t)} />
              </Descriptions.Item>
              <Descriptions.Item label={t('dna.runtime.column.risk', '风险')}>
                {publication.risk ? <StatusTag {...runtimeStatus(publication.risk, t)} /> : '—'}
              </Descriptions.Item>
              <Descriptions.Item label={t('dna.runtime.column.fromVersion', '源版本')}>
                {publication.fromVersion ?? '—'}
              </Descriptions.Item>
              <Descriptions.Item label={t('dna.runtime.column.targetVersion', '目标版本')}>
                {publication.targetVersion}
              </Descriptions.Item>
            </Descriptions>
            <DataTable<RuntimeStep>
              storageKey="dna.runtime.migration.steps"
              rowKey="sequence"
              query={{
                mode: 'local',
                scope: 'complete',
                fields: {
                  sequence: {type: 'number'},
                  operation: {type: 'string'},
                  logicalObject: {type: 'string'},
                  risk: {type: 'string'},
                  status: {type: 'string'},
                  attempts: {type: 'number'},
                  errorCode: {type: 'string'},
                },
              }}
              columns={detailColumns}
              dataSource={publication.steps}
              pagination={false}
            />
          </>
        ) : null}
      </Spin>
    </ResourceDrawer>
  );
}
