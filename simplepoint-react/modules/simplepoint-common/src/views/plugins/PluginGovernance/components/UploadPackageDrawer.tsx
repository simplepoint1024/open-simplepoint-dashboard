import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {CloudUploadOutlined, InboxOutlined} from '@simplepoint/shared/types/icon';
import {Alert, Card, Descriptions, Space, Tag, Typography, Upload} from 'antd';
import {
  formatByteSize,
  getPlatformStatusPresentation,
  getPluginTierMeta,
  resolvePluginText,
  type PluginCatalogView,
} from '@/api/plugins';

export interface UploadPackageDrawerProps {
  open: boolean;
  uploading: boolean;
  uploadResult: PluginCatalogView | null;
  uploadError: string | null;
  togglingPluginId: string | null;
  canManagePlatform: boolean;
  onClose: () => void;
  onUploadFile: (file: File) => void;
  onEnableUploaded: (plugin: PluginCatalogView) => void;
  onViewUploadedDetail: (pluginId: string) => void;
}

export default function UploadPackageDrawer({
  open,
  uploading,
  uploadResult,
  uploadError,
  togglingPluginId,
  canManagePlatform,
  onClose,
  onUploadFile,
  onEnableUploaded,
  onViewUploadedDetail,
}: UploadPackageDrawerProps) {
  const {t, locale} = useI18n();
  const uploadedLatestVersion = uploadResult?.versions.find((v) => v.active);

  return (
    <ResourceDrawer
      rootClassName="plugin-upload-package-drawer"
      placement="right"
      defaultWidth={640}
      open={open}
      locked={uploading}
      title={t('plugins.governance.uploadModalTitle', '上传并校验插件包 (.sppkg)')}
      onClose={onClose}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            ...(canManagePlatform && uploadResult && uploadResult.platformStatus === 'INSTALLED'
              ? [
                  {
                    key: 'enableUploaded',
                    sort: 1,
                    type: 'primary' as const,
                    icon: 'PlayCircleOutlined',
                    text: t('plugins.governance.action.enableNow', '立即启用插件'),
                    loading: togglingPluginId === uploadResult.pluginId,
                    disabled: uploading,
                    onClick: () => onEnableUploaded(uploadResult),
                  },
                ]
              : []),
            ...(uploadResult
              ? [
                  {
                    key: 'viewUploaded',
                    sort: 2,
                    icon: 'EyeOutlined',
                    text: t('plugins.governance.action.viewDetail', '查看详情与扩展点'),
                    disabled: uploading,
                    onClick: () => onViewUploadedDetail(uploadResult.pluginId),
                  },
                ]
              : []),
            {
              key: 'closeUpload',
              sort: 3,
              text: uploadResult ? t('plugins.action.done', '完成') : t('close', '关闭'),
              disabled: uploading,
              onClick: onClose,
            },
          ]}
        />
      }
    >
      <Space orientation="vertical" size={14} style={{width: '100%'}}>
        <Upload.Dragger
          accept=".sppkg"
          showUploadList={false}
          disabled={uploading || !canManagePlatform}
          beforeUpload={(file) => {
            onUploadFile(file as File);
            return Upload.LIST_IGNORE;
          }}
        >
          <p className="ant-upload-drag-icon">{uploading ? <CloudUploadOutlined /> : <InboxOutlined />}</p>
          <p className="ant-upload-text">
            {uploading ? '正在解压校验 manifest.json 与 SHA-256 摘要...' : '点击或拖拽 .sppkg 插件包至此区域'}
          </p>
          <p className="ant-upload-hint">
            支持标准 sepp/v1 插件归档包（最大 32 MiB），平台将自动防路径穿越、防压缩炸弹并校验 CHECKSUMS.sha256。
          </p>
        </Upload.Dragger>

        {uploadError ? <Alert type="error" showIcon title="插件包校验未通过" description={uploadError} /> : null}

        {uploadResult ? (
          <Card size="small" title="实时校验与安装结果">
            <Space orientation="vertical" size={10} style={{width: '100%'}}>
              <Alert
                type="success"
                showIcon
                title={`已通过安全校验：${resolvePluginText(uploadResult.nameLocalization, uploadResult.name, locale)} (v${uploadResult.currentVersion})`}
                description={
                  uploadResult.platformStatus === 'ENABLED'
                    ? '插件版本已升级并保持平台启用状态，扩展点索引已同步刷新。'
                    : '插件包已登记为「已安装」状态，确认扩展点无误后可点击下方按钮在平台启用。'
                }
              />
              <Descriptions size="small" column={2} bordered>
                <Descriptions.Item label="插件标识">
                  <Typography.Text code>{uploadResult.pluginId}</Typography.Text>
                </Descriptions.Item>
                <Descriptions.Item label="运行层级">
                  <Tag color={getPluginTierMeta(uploadResult.tier).color}>
                    {getPluginTierMeta(uploadResult.tier).label}
                  </Tag>
                </Descriptions.Item>
                <Descriptions.Item label="平台状态">
                  <StatusTag {...getPlatformStatusPresentation(uploadResult.platformStatus)} />
                </Descriptions.Item>
                <Descriptions.Item label="索引扩展点">{uploadResult.extensions.length} 个</Descriptions.Item>
                <Descriptions.Item label="归档校验">
                  <StatusTag
                    label={uploadedLatestVersion?.checksumVerified ? 'CHECKSUMS.sha256 通过' : '无校验清单'}
                    tone={uploadedLatestVersion?.checksumVerified ? 'success' : 'processing'}
                  />
                </Descriptions.Item>
                <Descriptions.Item label="文件大小">
                  {formatByteSize(uploadedLatestVersion?.packageSizeBytes)}
                </Descriptions.Item>
                {uploadedLatestVersion?.packageSha256 ? (
                  <Descriptions.Item label="SHA-256" span={2}>
                    <Typography.Text code copyable style={{fontSize: 12}}>
                      {uploadedLatestVersion.packageSha256}
                    </Typography.Text>
                  </Descriptions.Item>
                ) : null}
              </Descriptions>
            </Space>
          </Card>
        ) : null}
      </Space>
    </ResourceDrawer>
  );
}
