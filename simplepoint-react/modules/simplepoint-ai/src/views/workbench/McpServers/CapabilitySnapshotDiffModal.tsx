import {formatDateTime} from '@simplepoint/shared/format/temporal';
import DataTable from '@simplepoint/components/DataTable';
import type {TranslateFn} from '@simplepoint/shared/i18n/translator';
import {Alert, Modal, Space, Tag, Typography} from 'antd';
import {useMemo} from 'react';
import {mcpCapabilityTypeLabel} from './labels';
import {computeSnapshotDiff, formatJsonPreview, type SnapshotComparison} from './capabilityModels';

const {Paragraph, Text} = Typography;

export type CapabilitySnapshotDiffModalProps = {
  t: TranslateFn;
  selected: boolean;
  comparison?: SnapshotComparison;
  onCancel: () => void;
};

export function CapabilitySnapshotDiffModal({
  t,
  selected,
  comparison,
  onCancel,
}: CapabilitySnapshotDiffModalProps) {
  const snapshotDiff = useMemo(() => computeSnapshotDiff(comparison), [comparison]);

  return (
    <Modal
      wrapClassName="mcp-capability-dialog mcp-snapshot-dialog"
      open={Boolean(comparison) && selected}
      destroyOnHidden={!comparison}
      title={t('ai.mcp.snapshots.compareTitle', '能力快照与上次发现差异')}
      width={960}
      footer={null}
      onCancel={onCancel}
    >
      {comparison && (
        <>
          <Alert
            showIcon
            type={comparison.previous ? 'info' : 'success'}
            style={{marginBottom: 16}}
            message={
              comparison.previous
                ? `${formatDateTime(comparison.current.discoveredAt)} ↔ ${formatDateTime(comparison.previous.discoveredAt)}`
                : t('ai.mcp.snapshots.first', '这是该 MCP Server 的第一份能力快照')
            }
            description={
              comparison.current.schemaHash === comparison.previous?.schemaHash
                ? t('ai.mcp.snapshots.schemaUnchanged', 'Schema Hash 未变化')
                : t('ai.mcp.snapshots.schemaChanged', 'Schema Hash 已变化')
            }
          />
          <DataTable
            size="small"
            rowKey="type"
            storageKey="ai.mcp.capabilities.diff"
            query={{
              mode: 'local',
              scope: 'complete',
              contextKey: comparison.current.id,
              fields: {
                type: {type: 'string'},
              },
            }}
            dataSource={snapshotDiff}
            pagination={false}
            columns={[
              {
                title: t('ai.mcp.snapshots.capability', '能力类型'),
                dataIndex: 'type',
                width: 140,
                render: (value: string) => mcpCapabilityTypeLabel(t, value),
              },
              {
                title: t('ai.mcp.snapshots.added', '新增'),
                dataIndex: 'added',
                render: (values: string[]) =>
                  values.length ? (
                    <Space wrap>
                      {values.map(value => (
                        <Tag color="green" key={value}>
                          {value}
                        </Tag>
                      ))}
                    </Space>
                  ) : (
                    '-'
                  ),
              },
              {
                title: t('ai.mcp.snapshots.removed', '移除'),
                dataIndex: 'removed',
                render: (values: string[]) =>
                  values.length ? (
                    <Space wrap>
                      {values.map(value => (
                        <Tag color="red" key={value}>
                          {value}
                        </Tag>
                      ))}
                    </Space>
                  ) : (
                    '-'
                  ),
              },
            ]}
          />
          <div style={{marginTop: 16}}>
            <Text>{t('ai.mcp.snapshots.capabilities', '协商能力')}</Text>
            <Paragraph>
              <pre
                style={{
                  whiteSpace: 'pre-wrap',
                  maxHeight: 260,
                  overflow: 'auto',
                }}
              >
                {formatJsonPreview(comparison.current.capabilities, true)}
              </pre>
            </Paragraph>
          </div>
        </>
      )}
    </Modal>
  );
}
