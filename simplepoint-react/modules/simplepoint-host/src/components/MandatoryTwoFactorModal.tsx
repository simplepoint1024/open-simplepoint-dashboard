import TableActions from '@simplepoint/components/Table/Actions';
import type {TableButtonProps} from '@simplepoint/components/Table';
import {isHttpError, resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {get, post} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {Alert, App, Divider, Input, Modal, Space, Spin, Typography} from 'antd';
import React, {useCallback, useEffect, useMemo, useRef, useState} from 'react';

type TwoFactorStatus = {
  twoFactorEnabled: boolean;
  twoFactorEnforced: boolean;
  twoFactorSetupRequired: boolean;
  pending: boolean;
};

type TwoFactorSetup = {
  secret: string;
  otpauthUrl: string;
  qrCodeSvg: string;
  expiresInSeconds: number;
};

type TwoFactorConfirmResult = {
  twoFactorEnabled: boolean;
  requiresRelogin: boolean;
};

type SecurityLinks = {
  twoFactor?: string | null;
  externalIdentities?: string | null;
};

export type MandatoryTwoFactorModalProps = {
  open: boolean;
  onCompleted: () => void;
  onLogout: () => void;
};

function isAbortError(error: unknown): boolean {
  if (isHttpError(error) && error.kind === 'abort') {
    return true;
  }
  return error instanceof Error && error.name === 'AbortError';
}

export const MandatoryTwoFactorModal: React.FC<MandatoryTwoFactorModalProps> = ({
  open,
  onCompleted,
  onLogout,
}) => {
  const {t, ensure, locale} = useI18n();
  const {message} = App.useApp();

  const [setup, setSetup] = useState<TwoFactorSetup | null>(null);
  const [setupLoading, setSetupLoading] = useState(false);
  const [setupError, setSetupError] = useState<string | null>(null);
  const [securityLinks, setSecurityLinks] = useState<SecurityLinks | null>(null);
  const [code, setCode] = useState('');
  const [confirming, setConfirming] = useState(false);
  const [refreshing, setRefreshing] = useState(false);

  const openSeqRef = useRef(0);
  const setupControllerRef = useRef<AbortController | null>(null);
  const linksControllerRef = useRef<AbortController | null>(null);
  const mountedRef = useRef(true);

  useEffect(() => {
    mountedRef.current = true;
    return () => {
      mountedRef.current = false;
      openSeqRef.current += 1;
      setupControllerRef.current?.abort();
      linksControllerRef.current?.abort();
    };
  }, []);

  const loadSetup = useCallback(async (seq: number) => {
    setupControllerRef.current?.abort();
    const controller = new AbortController();
    setupControllerRef.current = controller;
    setSetupLoading(true);
    setSetupError(null);
    try {
      const result = await post<TwoFactorSetup>('/common/users/me/2fa/setup', {}, {signal: controller.signal});
      if (!mountedRef.current || controller.signal.aborted || openSeqRef.current !== seq) {
        return;
      }
      setSetup(result);
    } catch (error) {
      if (!mountedRef.current || controller.signal.aborted || openSeqRef.current !== seq || isAbortError(error)) {
        return;
      }
      setSetup(null);
      setSetupError(resolveApiErrorMessage(error, t('profile.twoFactor.setupFailed', '初始化两步验证失败')));
    } finally {
      if (mountedRef.current && !controller.signal.aborted && openSeqRef.current === seq) {
        setSetupLoading(false);
      }
    }
  }, [t]);

  useEffect(() => {
    if (!open) {
      openSeqRef.current += 1;
      setupControllerRef.current?.abort();
      setupControllerRef.current = null;
      linksControllerRef.current?.abort();
      linksControllerRef.current = null;
      setSetup(null);
      setSetupLoading(false);
      setSetupError(null);
      setSecurityLinks(null);
      setCode('');
      setConfirming(false);
      setRefreshing(false);
      return;
    }

    const seq = ++openSeqRef.current;
    void loadSetup(seq);

    const linksController = new AbortController();
    linksControllerRef.current = linksController;
    void get<SecurityLinks>('/account/security-links', undefined, {
      skipTenantContext: true,
      signal: linksController.signal,
      handleUnauthorized: false,
      recoverUnauthorized: false,
    })
      .then((links) => {
        if (!mountedRef.current || linksController.signal.aborted || openSeqRef.current !== seq) {
          return;
        }
        setSecurityLinks(links);
      })
      .catch(() => {
        if (!mountedRef.current || linksController.signal.aborted || openSeqRef.current !== seq) {
          return;
        }
        setSecurityLinks(null);
      });

    return () => {
      openSeqRef.current += 1;
      setupControllerRef.current?.abort();
      setupControllerRef.current = null;
      linksController.abort();
      linksControllerRef.current = null;
    };
  }, [open, loadSetup]);

  useEffect(() => {
    if (!open) return;
    void ensure(['profile']);
  }, [open, ensure, locale]);

  const normalizedCode = code.trim();
  const canConfirm = Boolean(
    !setupLoading
    && setup
    && !confirming
    && !refreshing
    && normalizedCode.length === 6,
  );

  const handleCopySecret = useCallback(async () => {
    if (!setup?.secret) return;
    try {
      await navigator.clipboard.writeText(setup.secret);
      message.success(t('profile.twoFactor.secretCopied', '密钥已复制'));
    } catch {
      message.error(t('error.operationFailed', '操作失败，请重试'));
    }
  }, [message, setup?.secret, t]);

  const handleRefreshStatus = useCallback(async () => {
    if (confirming || refreshing) return;
    const seq = openSeqRef.current;
    setRefreshing(true);
    try {
      const result = await get<TwoFactorStatus>('/common/users/me/2fa/status');
      if (!mountedRef.current || openSeqRef.current !== seq) return;
      if (result?.twoFactorEnabled) {
        message.success(t('profile.twoFactor.enabledSuccess', '两步验证（2FA）已开启'));
        onCompleted();
        return;
      }
      message.info(
        t(
          'profile.twoFactor.mandatoryDesc',
          '系统安全策略要求所有用户必须开启两步验证（2FA）后方可继续使用系统，请先完成绑定。',
        ),
      );
    } catch (error) {
      if (!mountedRef.current || openSeqRef.current !== seq || isAbortError(error)) return;
      message.error(resolveApiErrorMessage(error, t('error.requestFailed', '请求失败')));
    } finally {
      if (mountedRef.current && openSeqRef.current === seq) {
        setRefreshing(false);
      }
    }
  }, [confirming, message, onCompleted, refreshing, t]);

  const handleConfirm = useCallback(async () => {
    if (!canConfirm) return;
    const seq = openSeqRef.current;
    setConfirming(true);
    try {
      const result = await post<TwoFactorConfirmResult>('/common/users/me/2fa/confirm', {
        code: normalizedCode,
      });
      if (!mountedRef.current || openSeqRef.current !== seq) return;
      if (result?.twoFactorEnabled) {
        message.success(t('profile.twoFactor.enabledSuccess', '两步验证（2FA）已开启'));
        onCompleted();
        return;
      }
      message.error(t('profile.twoFactor.confirmFailed', '动态验证码无效或已过期'));
    } catch (error) {
      if (!mountedRef.current || openSeqRef.current !== seq || isAbortError(error)) return;
      message.error(resolveApiErrorMessage(error, t('profile.twoFactor.confirmFailed', '动态验证码无效或已过期')));
    } finally {
      if (mountedRef.current && openSeqRef.current === seq) {
        setConfirming(false);
      }
    }
  }, [canConfirm, message, normalizedCode, onCompleted, t]);

  const qrCodeSrc = useMemo(
    () => (setup?.qrCodeSvg ? `data:image/svg+xml;charset=utf-8,${encodeURIComponent(setup.qrCodeSvg)}` : undefined),
    [setup?.qrCodeSvg],
  );

  const fullPageUrl = typeof securityLinks?.twoFactor === 'string' && securityLinks.twoFactor.trim()
    ? securityLinks.twoFactor.trim()
    : undefined;

  const footerButtons = useMemo<TableButtonProps[]>(() => {
    const buttons: TableButtonProps[] = [
      {
        key: 'logout',
        sort: 0,
        icon: 'LogoutOutlined',
        text: t('menu.logout', '退出登录'),
        disabled: confirming || refreshing,
        onClick: onLogout,
      },
    ];

    if (fullPageUrl) {
      buttons.push({
        key: 'openFullPage',
        sort: 1,
        type: 'link',
        icon: 'RightOutlined',
        iconPosition: 'end',
        href: fullPageUrl,
        target: '_blank',
        rel: 'noopener noreferrer',
        text: t('profile.twoFactor.openFullPage', '前往完整设置页'),
        onClick: () => {},
      });
    }

    buttons.push(
      {
        key: 'refreshStatus',
        sort: 2,
        icon: 'ReloadOutlined',
        text: t('profile.twoFactor.refreshStatus', '我已完成设置，刷新状态'),
        loading: refreshing,
        disabled: confirming || refreshing,
        onClick: () => { void handleRefreshStatus(); },
      },
      {
        key: 'confirmEnable',
        sort: 3,
        type: 'primary',
        icon: 'SafetyCertificateOutlined',
        text: t('profile.twoFactor.confirmEnable', '验证并开启 2FA'),
        loading: confirming,
        disabled: !canConfirm,
        onClick: () => { void handleConfirm(); },
      },
    );

    return buttons;
  }, [canConfirm, confirming, fullPageUrl, handleConfirm, handleRefreshStatus, onLogout, refreshing, t]);

  return (
    <Modal
      title={t('profile.twoFactor.mandatoryTitle', '需要开启两步验证（2FA）')}
      open={open}
      closable={false}
      maskClosable={false}
      keyboard={false}
      destroyOnHidden
      width={520}
      footer={(
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={footerButtons}
        />
      )}
    >
      <Space orientation="vertical" size={16} style={{width: '100%'}}>
        <Alert
          type="warning"
          showIcon
          title={t(
            'profile.twoFactor.mandatoryDesc',
            '系统安全策略要求所有用户必须开启两步验证（2FA）后方可继续使用系统，请先完成绑定。',
          )}
        />

        <Spin spinning={setupLoading}>
          {setupError ? (
            <Alert
              type="error"
              showIcon
              title={setupError}
              action={(
                <TableActions
                  selectedKeys={[]}
                  selectedRows={[]}
                  buttons={[
                    {
                      key: 'retrySetup',
                      sort: 0,
                      size: 'small',
                      icon: 'ReloadOutlined',
                      text: t('action.refresh', '刷新'),
                      onClick: () => { void loadSetup(openSeqRef.current); },
                    },
                  ]}
                />
              )}
            />
          ) : setup ? (
            <Space orientation="vertical" size={12} style={{width: '100%'}}>
              <div>
                <Typography.Paragraph style={{marginBottom: 8}}>
                  {t(
                    'profile.twoFactor.step1',
                    '1. 使用 Google Authenticator、Microsoft Authenticator 或其他动态口令应用扫描下方二维码：',
                  )}
                </Typography.Paragraph>
                {qrCodeSrc && (
                  <div style={{display: 'flex', justifyContent: 'center', padding: '8px 0'}}>
                    <img
                      src={qrCodeSrc}
                      alt="2FA QR Code"
                      width={200}
                      height={200}
                      style={{display: 'block', borderRadius: 8}}
                    />
                  </div>
                )}
              </div>

              <Divider style={{margin: '4px 0'}}/>

              <div>
                <Typography.Paragraph style={{marginBottom: 8}}>
                  {t('profile.twoFactor.step2', '2. 如无法扫码，可手动输入以下密钥：')}
                </Typography.Paragraph>
                <Space size={8} wrap align="center">
                  <Typography.Text code>{setup.secret}</Typography.Text>
                  <TableActions
                    selectedKeys={[]}
                    selectedRows={[]}
                    buttons={[
                      {
                        key: 'copySecret',
                        sort: 0,
                        size: 'small',
                        icon: 'CopyOutlined',
                        text: t('profile.twoFactor.copySecret', '复制密钥'),
                        onClick: () => { void handleCopySecret(); },
                      },
                    ]}
                  />
                </Space>
              </div>

              <Divider style={{margin: '4px 0'}}/>

              <div>
                <Typography.Paragraph style={{marginBottom: 8}}>
                  {t('profile.twoFactor.step3', '3. 输入身份验证器中显示的 6 位动态验证码完成开启：')}
                </Typography.Paragraph>
                <Input
                  value={code}
                  maxLength={6}
                  inputMode="numeric"
                  autoComplete="one-time-code"
                  aria-label={t('profile.twoFactor.codePlaceholder', '请输入 6 位动态验证码')}
                  placeholder={t('profile.twoFactor.codePlaceholder', '请输入 6 位动态验证码')}
                  disabled={confirming || refreshing}
                  onChange={(event) => {
                    setCode(event.target.value.replace(/\D/g, '').slice(0, 6));
                  }}
                  onPressEnter={() => {
                    if (canConfirm) {
                      void handleConfirm();
                    }
                  }}
                />
              </div>
            </Space>
          ) : null}
        </Spin>
      </Space>
    </Modal>
  );
};
