import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import TableActions from '@simplepoint/components/Table/Actions';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {InboxOutlined} from '@simplepoint/shared/types/icon';
import {Alert, Space, theme, Typography, Upload} from 'antd';

export interface WalletUploadNotice {
  type: 'success' | 'info' | 'warning';
  title: string;
  description?: string;
}

interface WalletUploadDrawerProps {
  open: boolean;
  uploading: boolean;
  notice: WalletUploadNotice | null;
  onDismissNotice: () => void;
  onUpload: (file: File) => Promise<boolean>;
  onClose: () => void;
}

export default function WalletUploadDrawer({
  open,
  uploading,
  notice,
  onDismissNotice,
  onUpload,
  onClose,
}: WalletUploadDrawerProps) {
  const {t} = useI18n();
  const {token} = theme.useToken();

  return (
    <ResourceDrawer
      open={open}
      placement="right"
      defaultWidth={560}
      locked={uploading}
      title={t('invoice.action.upload', '上传发票')}
      onClose={onClose}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'close',
              sort: 0,
              text: t('close', '关闭'),
              disabled: uploading,
              onClick: onClose,
            },
          ]}
        />
      }
    >
      <Space orientation="vertical" size={14} style={{width: '100%'}}>
        <Upload.Dragger
          accept=".xml,.ofd,.pdf,.png,.jpg,.jpeg,.webp"
          multiple={false}
          showUploadList={false}
          disabled={uploading}
          beforeUpload={(file) => {
            void onUpload(file);
            return false;
          }}
        >
          <Space orientation="vertical" size={8} align="center" style={{padding: '12px 8px'}}>
            <InboxOutlined style={{fontSize: 32, color: token.colorPrimary}} />
            <Typography.Text strong>
              {uploading
                ? t('invoice.wallet.uploading', '正在执行三级解析、四级查重与真伪体检…')
                : t('invoice.wallet.draggerTitle', '拖入或点击上传发票原件（支持 XML / OFD / PDF / 图片）')}
            </Typography.Text>
            <Typography.Text type="secondary" style={{fontSize: 12}}>
              {t(
                'invoice.wallet.draggerHint',
                '数电票 XML/OFD/PDF 原生零成本毫秒提取全部商品明细，重复上传智能定位剩余可复用额度',
              )}
            </Typography.Text>
          </Space>
        </Upload.Dragger>

        {notice ? (
          <Alert
            type={notice.type}
            showIcon
            closable
            onClose={onDismissNotice}
            title={notice.title}
            description={notice.description}
          />
        ) : null}
      </Space>
    </ResourceDrawer>
  );
}
