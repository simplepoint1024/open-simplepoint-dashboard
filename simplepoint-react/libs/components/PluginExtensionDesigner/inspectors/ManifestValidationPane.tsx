import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {Alert, Space, Tag, Typography, theme} from 'antd';
import {useMemo} from 'react';
import DataTable, {type ColumnsType, type LocalFields} from '../../DataTable';
import StatusTag from '../../StatusTag';
import {buildLocalManifestPreviewJson, type LowCodeManifestPreviewResponse, type PackDraft} from '../types';

interface ChecksumRow {
  path: string;
  sha256: string;
}

const CHECKSUM_QUERY_FIELDS: LocalFields = {
  path: {type: 'string'},
  sha256: {type: 'string'},
};

export interface ManifestValidationPaneProps {
  draft: PackDraft;
  previewResult: LowCodeManifestPreviewResponse | null;
  previewStale: boolean;
  errorCount: number;
}

export default function ManifestValidationPane({
  draft,
  previewResult,
  previewStale,
  errorCount,
}: ManifestValidationPaneProps) {
  const {t} = useI18n();
  const {token} = theme.useToken();

  const checksumRows = useMemo<ChecksumRow[]>(() => {
    if (!previewResult?.fileChecksums) return [];
    return Object.entries(previewResult.fileChecksums).map(([path, sha256]) => ({path, sha256}));
  }, [previewResult]);

  const checksumColumns = useMemo<ColumnsType<ChecksumRow>>(
    () => [
      {
        key: 'path',
        title: t('plugins.designer.manifest.file', '归档文件'),
        dataIndex: 'path',
        width: 170,
        render: (value: string) => (
          <Typography.Text code style={{fontSize: 11}}>
            {value}
          </Typography.Text>
        ),
      },
      {
        key: 'sha256',
        title: 'SHA-256',
        dataIndex: 'sha256',
        render: (value: string) => (
          <Typography.Text code copyable={{text: value}} style={{fontSize: 11}}>
            {value.slice(0, 16)}…
          </Typography.Text>
        ),
      },
    ],
    [t],
  );

  const manifestJsonText = useMemo(
    () => (previewResult && !previewStale ? previewResult.canonicalManifestJson : buildLocalManifestPreviewJson(draft)),
    [draft, previewResult, previewStale],
  );

  return (
    <Space orientation="vertical" size={12} style={{width: '100%'}}>
      <div
        style={{
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'space-between',
          gap: 8,
        }}
      >
        <Typography.Text strong style={{fontSize: 13}}>
          {t('plugins.designer.manifest.statusTitle', '服务端实时校验状态')}
        </Typography.Text>
        {!previewResult ? (
          <StatusTag label="待校验" tone="neutral" />
        ) : previewStale ? (
          <StatusTag label="草稿已修改，请重新校验" tone="warning" />
        ) : previewResult.valid ? (
          <StatusTag label="校验通过" tone="success" />
        ) : (
          <StatusTag label={`存在 ${errorCount} 项错误`} tone="error" />
        )}
      </div>

      {previewResult && previewResult.issues.length > 0 ? (
        <Space orientation="vertical" size={8} style={{width: '100%'}}>
          {previewResult.issues.map((issue, idx) => (
            <Alert
              key={`${issue.code}-${issue.field}-${idx}`}
              type={issue.severity === 'ERROR' ? 'error' : 'warning'}
              showIcon
              title={
                <Space size={6} wrap>
                  <Tag color={issue.severity === 'ERROR' ? 'error' : 'warning'} style={{marginInlineEnd: 0}}>
                    {issue.severity}
                  </Tag>
                  <Typography.Text code style={{fontSize: 11}}>
                    {issue.code}
                  </Typography.Text>
                  {issue.field ? (
                    <Typography.Text type="secondary" style={{fontSize: 11}}>
                      ({issue.field})
                    </Typography.Text>
                  ) : null}
                </Space>
              }
              description={issue.message}
            />
          ))}
        </Space>
      ) : previewResult && !previewStale ? (
        <Alert
          type="success"
          showIcon
          title="sepp/v1 清单与冲突校验全部通过"
          description="可直接导出带 SHA-256 校验的 .sppkg 插件包或一键发布安装。"
        />
      ) : (
        <Alert type="info" showIcon title="点击顶部「校验清单」可执行实时冲突检测与摘要计算" />
      )}

      {checksumRows.length > 0 ? (
        <div>
          <Typography.Text strong style={{display: 'block', marginBottom: 6, fontSize: 12}}>
            {t('plugins.designer.manifest.checksums', 'CHECKSUMS.sha256 摘要表')}
          </Typography.Text>
          <DataTable<ChecksumRow>
            storageKey="plugin-extension-designer.checksums"
            rowKey="path"
            size="small"
            selectable={false}
            settings={false}
            cards={false}
            pagination={false}
            defaultOrder="provided"
            query={{mode: 'local', scope: 'complete', fields: CHECKSUM_QUERY_FIELDS}}
            scroll={{y: 140}}
            dataSource={checksumRows}
            columns={checksumColumns}
          />
        </div>
      ) : null}

      <div>
        <div
          style={{
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            marginBottom: 6,
          }}
        >
          <Typography.Text strong style={{fontSize: 12}}>
            plugin-manifest.json (sepp/v1)
          </Typography.Text>
          <Typography.Text copyable={{text: manifestJsonText}} style={{fontSize: 12}}>
            复制 JSON
          </Typography.Text>
        </div>
        <pre
          data-testid="canonical-manifest-json"
          style={{
            margin: 0,
            padding: 12,
            borderRadius: token.borderRadius,
            border: `1px solid ${token.colorBorderSecondary}`,
            background: token.colorFillAlter,
            fontSize: 11,
            lineHeight: 1.5,
            overflow: 'auto',
            maxHeight: 280,
            fontFamily: 'ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace',
          }}
        >
          {manifestJsonText}
        </pre>
      </div>
    </Space>
  );
}
