import React, {useMemo, useState} from 'react';
import {useNavigate} from 'react-router';
import {App as AntdApp, Modal, QRCode, Space, Tooltip, Typography} from 'antd';
import TableActions from '@simplepoint/components/Table/Actions';
import {useI18n} from '@/layouts/i18n/useI18n';

/**
 * Displays a scannable server-connect QR code (`simplepoint://connect?server=...`) so employees
 * can connect the native SimplePoint Mobile app to this self-hosted deployment with one scan.
 */
export const MobileConnectButton: React.FC<{type?: 'text' | 'default'}> = React.memo(({type = 'text'}) => {
  const {t, locale} = useI18n();
  const navigate = useNavigate();
  const {message} = AntdApp.useApp();
  const [open, setOpen] = useState(false);
  const isEn = locale?.toLowerCase().startsWith('en') ?? false;

  const serverOrigin = useMemo(() => {
    try {
      return window.location.origin.replace(/\/+$/, '');
    } catch {
      return '';
    }
  }, []);

  const connectUri = useMemo(
    () => (serverOrigin ? `simplepoint://connect?server=${encodeURIComponent(serverOrigin)}` : ''),
    [serverOrigin],
  );

  const label = t('nav.mobileConnect', '手机扫码连接');

  const copyServerUrl = async () => {
    if (!serverOrigin) return;
    try {
      await navigator.clipboard?.writeText(serverOrigin);
      message.success(t('nav.mobileConnectCopied', '服务器地址已复制'));
    } catch {
      message.warning(t('nav.mobileConnectCopyFailed', '复制失败，请手动复制地址'));
    }
  };

  return (
    <>
      <Tooltip title={label}>
        <span style={{display: 'inline-flex'}}>
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[{
              key: 'mobileConnect',
              sort: 0,
              type,
              size: 'small',
              icon: 'MobileOutlined',
              iconOnly: true,
              text: label,
              onClick: () => setOpen(true),
              style: {width: 28, height: 28, padding: 0, borderRadius: 4, margin: type === 'text' ? 0 : '0 4px'},
            }]}
          />
        </span>
      </Tooltip>
      <Modal
        open={open}
        onCancel={() => setOpen(false)}
        footer={null}
        width={380}
        centered
        destroyOnHidden
        title={t('nav.mobileConnectTitle', '扫码连接 SimplePoint 移动端')}
      >
        <Space orientation="vertical" align="center" size={14} style={{width: '100%', padding: '12px 0 4px'}}>
          {connectUri && (
            <QRCode
              value={connectUri}
              size={212}
              bordered
              errorLevel="M"
              status="active"
            />
          )}
          <Typography.Text type="secondary" style={{textAlign: 'center', fontSize: 13}}>
            {t('nav.mobileConnectHint', '打开 SimplePoint 移动端 App，点击“扫码连接”扫描此二维码即可自动填入当前服务器并登录。')}
          </Typography.Text>
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'openMobileH5',
                sort: 0,
                type: 'primary',
                size: 'middle',
                icon: 'MobileOutlined',
                text: isEn ? 'Open Mobile Workbench (H5)' : '打开移动工作台 (H5)',
                onClick: () => {
                  setOpen(false);
                  void navigate('/m');
                },
              },
            ]}
          />
          {serverOrigin && (
            <Space orientation="vertical" align="center" size={6} style={{width: '100%'}}>
              <Typography.Text code style={{wordBreak: 'break-all', textAlign: 'center'}}>
                {serverOrigin}
              </Typography.Text>
              <TableActions
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[{
                  key: 'copyServerUrl',
                  sort: 0,
                  type: 'link',
                  size: 'small',
                  icon: 'CopyOutlined',
                  text: t('nav.mobileConnectCopy', '复制服务器地址'),
                  onClick: () => {void copyServerUrl();},
                }]}
              />
            </Space>
          )}
        </Space>
      </Modal>
    </>
  );
});
