import Table from '@simplepoint/components/DataTable';
import TableActions from '@simplepoint/components/Table/Actions';
import {get, useData} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {DEFAULT_TABLE_PAGE_SIZE, TABLE_PAGE_SIZES} from '@simplepoint/shared/types/pagination';
import {Alert, Space, Tag, Typography} from 'antd';
import type {ColumnsType} from 'antd/es/table';
import {useCallback, useEffect, useMemo} from 'react';
import {formatDateTime, resolveErrorMessage} from '../shared';
import {
  dialectBaseConfig,
  sourceTypeColorMap,
  type DialectDescriptor,
  type SourceType,
} from './shared';

const {Text} = Typography;

const LoadedDialectsSession = () => {
  const {t, ensure, locale} = useI18n();
  const dialectsQuery = useData(
    ['dna-dialects', dialectBaseConfig.baseUrl],
    ({signal}) => get<DialectDescriptor[]>(dialectBaseConfig.baseUrl, undefined, {signal}),
    {retry: false},
  );
  const loadedDialects = dialectsQuery.data ?? [];
  const loading = dialectsQuery.isFetching;
  const loadError = dialectsQuery.error;

  useEffect(() => {
    void ensure(dialectBaseConfig.i18nNamespaces);
  }, [ensure, locale]);

  const resolveSourceTypeLabel = useCallback(
    (value: SourceType) => t(`dna.dialects.page.sourceType.${value}`, value),
    [t],
  );

  const reload = useCallback(async () => {
    await dialectsQuery.refetch();
  }, [dialectsQuery.refetch]);

  const dialectColumns = useMemo<ColumnsType<DialectDescriptor>>(
    () => [
      {
        title: t('dna.dialects.page.table.dialects.name', 'Dialect'),
        dataIndex: 'name',
        key: 'name',
        width: 220,
        render: (_value, record) => (
          <div>
            <div>{record.name}</div>
            <Text type="secondary" style={{fontSize: 12}}>
              {record.code}
            </Text>
          </div>
        ),
      },
      {
        title: t('dna.dialects.page.table.dialects.source', 'Source'),
        dataIndex: 'sourceType',
        key: 'sourceType',
        width: 120,
        render: (value: SourceType) => <Tag color={sourceTypeColorMap[value]}>{resolveSourceTypeLabel(value)}</Tag>,
      },
      {
        title: t('dna.dialects.page.table.dialects.description', 'Description'),
        dataIndex: 'description',
        key: 'description',
        ellipsis: true,
        render: (value?: string | null) => value || '-',
      },
      {
        title: t('dna.dialects.page.table.dialects.version', 'Version'),
        dataIndex: 'version',
        key: 'version',
        width: 140,
        render: (value?: string | null) => value || '-',
      },
      {
        title: t('dna.dialects.page.table.dialects.boundDrivers', 'Bound Drivers'),
        dataIndex: 'boundDriverCodes',
        key: 'boundDriverCodes',
        width: 240,
        render: (value?: string[] | null) =>
          value && value.length > 0 ? (
            <Space wrap>
              {value.map((code) => (
                <Tag key={code}>{code}</Tag>
              ))}
            </Space>
          ) : (
            '-'
          ),
      },
      {
        title: t('dna.dialects.page.table.dialects.className', 'Implementation Class'),
        dataIndex: 'className',
        key: 'className',
        width: 280,
        ellipsis: true,
        render: (value?: string | null) => value || '-',
      },
      {
        title: t('dna.dialects.page.table.dialects.sourceInfo', 'Source Info'),
        dataIndex: 'sourceName',
        key: 'sourceName',
        width: 260,
        render: (_value, record) => (
          <div>
            <div>{record.sourceName || '-'}</div>
            {record.sourceUrl ? (
              <Text type="secondary" style={{fontSize: 12}}>
                {record.sourceUrl}
              </Text>
            ) : null}
            {record.localJarPath ? (
              <Text type="secondary" style={{display: 'block', fontSize: 12}}>
                {record.localJarPath}
              </Text>
            ) : null}
          </div>
        ),
      },
      {
        title: t('dna.dialects.page.table.dialects.status', 'Load Status'),
        dataIndex: 'lastLoadMessage',
        key: 'lastLoadMessage',
        width: 220,
        ellipsis: true,
        render: (value?: string | null) => value || '-',
      },
      {
        title: t('dna.dialects.page.table.dialects.loadedAt', 'Loaded At'),
        dataIndex: 'loadedAt',
        key: 'loadedAt',
        width: 180,
        render: (value?: string | null) => formatDateTime(value),
      },
    ],
    [resolveSourceTypeLabel, t],
  );

  return (
    <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column', overflow: 'hidden'}}>
      {loadError ? (
        <Alert
          type="error"
          showIcon
          style={{marginBottom: 8, flexShrink: 0}}
          title={t('table.loadFail', '加载失败')}
          description={resolveErrorMessage(loadError, t('dna.dialects.page.error.loadDialects', 'Failed to load dialects.'))}
          action={
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[{key: 'retry', sort: 1, text: t('table.retry', '重试')}]}
              onButtonEvents={{
                retry: () => {
                  void reload();
                },
              }}
            />
          }
        />
      ) : null}
      <div style={{flex: 1, minHeight: 0}}>
        <Table<DialectDescriptor>
          fitContainer
          storageKey="dna.dialects.loaded"
          refresh={() => void reload()}
          query={{
            mode: 'local',
            scope: 'complete',
            fields: {
              code: {type: 'string'},
              name: {type: 'string'},
              description: {type: 'string'},
              version: {type: 'string'},
              className: {type: 'string'},
              sourceType: {type: 'string', enum: ['CLASSPATH', 'URL', 'UPLOAD']},
              sourceName: {type: 'string'},
              enabled: {type: 'boolean'},
              lastLoadMessage: {type: 'string'},
              loadedAt: {type: 'date-time'},
            },
          }}
          rowKey={(record) => `${record.code}-${record.className}-${record.sourceId || 'classpath'}`}
          loading={loading}
          columns={dialectColumns}
          dataSource={loadedDialects}
          pagination={{
            defaultPageSize: DEFAULT_TABLE_PAGE_SIZE,
            showSizeChanger: true,
            pageSizeOptions: [...TABLE_PAGE_SIZES],
          }}
          scroll={{x: 1600}}
        />
      </div>
    </div>
  );
};

export default function ScopedJdbcDialects() {
  const scope = useQueryScope();
  return <LoadedDialectsSession key={JSON.stringify(scope)} />;
}
