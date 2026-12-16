import TableActions from '@simplepoint/components/Table/Actions';
import {isHttpError, resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {get, post} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {Alert, App, Input, Modal, Space, Spin, Typography} from 'antd';
import React, {useCallback, useEffect, useRef, useState} from 'react';
import type {CurrentProfile} from '../../fetches/user';

type EmailVerificationStatus = {
  email?: string | null;
  emailVerified: boolean;
  mailConfigured: boolean;
};

type EmailVerificationSendResult = {
  maskedEmail: string;
  expiresInSeconds: number;
  cooldownSeconds: number;
};

export type EmailVerifyModalProps = {
  open: boolean;
  email?: string | null;
  onClose: () => void;
  onVerified: (profile: CurrentProfile) => void;
};

function isAbortError(error: unknown): boolean {
  if (isHttpError(error) && error.kind === 'abort') {
    return true;
  }
  return error instanceof Error && error.name === 'AbortError';
}

export const EmailVerifyModal: React.FC<EmailVerifyModalProps> = ({open, email, onClose, onVerified}) => {
  const {t, ensure, locale} = useI18n();
  const {message} = App.useApp();

  const [status, setStatus] = useState<EmailVerificationStatus | null>(null);
  const [statusLoading, setStatusLoading] = useState(false);
  const [statusError, setStatusError] = useState<string | null>(null);
  const [code, setCode] = useState('');
  const [cooldown, setCooldown] = useState(0);
  const [sending, setSending] = useState(false);
  const [confirming, setConfirming] = useState(false);

  const openSeqRef = useRef(0);
  const statusControllerRef = useRef<AbortController | null>(null);
  const mountedRef = useRef(true);

  useEffect(() => {
    mountedRef.current = true;
    return () => {
      mountedRef.current = false;
      openSeqRef.current += 1;
      statusControllerRef.current?.abort();
    };
  }, []);

  const loadStatus = useCallback(async (seq: number) => {
    statusControllerRef.current?.abort();
    const controller = new AbortController();
    statusControllerRef.current = controller;
    setStatusLoading(true);
    setStatusError(null);
    try {
      const result = await get<EmailVerificationStatus>(
        '/common/users/me/email-verification/status',
        undefined,
        {signal: controller.signal},
      );
      if (!mountedRef.current || controller.signal.aborted || openSeqRef.current !== seq) {
        return;
      }
      setStatus(result);
    } catch (error) {
      if (!mountedRef.current || controller.signal.aborted || openSeqRef.current !== seq || isAbortError(error)) {
        return;
      }
      setStatusError(resolveApiErrorMessage(error, t('error.requestFailed', '请求失败')));
    } finally {
      if (mountedRef.current && !controller.signal.aborted && openSeqRef.current === seq) {
        setStatusLoading(false);
      }
    }
  }, [t]);

  useEffect(() => {
    if (!open) {
      openSeqRef.current += 1;
      statusControllerRef.current?.abort();
      statusControllerRef.current = null;
      setStatus(null);
      setStatusLoading(false);
      setStatusError(null);
      setCode('');
      setCooldown(0);
      setSending(false);
      setConfirming(false);
      return;
    }

    const seq = ++openSeqRef.current;
    void loadStatus(seq);
    return () => {
      openSeqRef.current += 1;
      statusControllerRef.current?.abort();
      statusControllerRef.current = null;
    };
  }, [open, loadStatus]);

  useEffect(() => {
    if (!open) return;
    void ensure(['profile']);
  }, [open, ensure, locale]);

  const hasCooldown = cooldown > 0;
  useEffect(() => {
    if (!open || !hasCooldown) return;
    const timer = window.setInterval(() => {
      setCooldown((prev) => (prev <= 1 ? 0 : prev - 1));
    }, 1000);
    return () => window.clearInterval(timer);
  }, [open, hasCooldown]);

  const targetEmail = (status?.email ?? email ?? '').trim();
  const mailNotConfigured = status != null && !status.mailConfigured;
  const alreadyVerified = status?.emailVerified === true;
  const normalizedCode = code.trim();
  const canSend = Boolean(
    !statusLoading
    && !statusError
    && !mailNotConfigured
    && !alreadyVerified
    && targetEmail
    && !sending
    && !confirming
    && cooldown === 0,
  );
  const canConfirm = Boolean(
    !statusLoading
    && !statusError
    && !mailNotConfigured
    && !alreadyVerified
    && targetEmail
    && !confirming
    && normalizedCode.length === 6,
  );

  const handleSendCode = useCallback(async () => {
    if (!canSend) return;
    const seq = openSeqRef.current;
    setSending(true);
    try {
      const result = await post<EmailVerificationSendResult>('/common/users/me/email-verification/send', {});
      if (!mountedRef.current || openSeqRef.current !== seq) return;
      const nextCooldown = typeof result?.cooldownSeconds === 'number' && result.cooldownSeconds > 0
        ? Math.round(result.cooldownSeconds)
        : 60;
      setCooldown(nextCooldown);
      message.success(
        t('profile.emailVerification.codeSent', '验证码已发送至 {email}', {
          email: result?.maskedEmail || targetEmail,
        }),
      );
    } catch (error) {
      if (!mountedRef.current || openSeqRef.current !== seq || isAbortError(error)) return;
      message.error(resolveApiErrorMessage(error, t('profile.emailVerification.sendFailed', '发送邮箱验证码失败')));
    } finally {
      if (mountedRef.current && openSeqRef.current === seq) {
        setSending(false);
      }
    }
  }, [canSend, message, t, targetEmail]);

  const handleConfirm = useCallback(async () => {
    if (!canConfirm) return;
    const seq = openSeqRef.current;
    setConfirming(true);
    try {
      const updated = await post<CurrentProfile>('/common/users/me/email-verification/confirm', {
        code: normalizedCode,
      });
      if (!mountedRef.current || openSeqRef.current !== seq) return;
      message.success(t('profile.emailVerification.verifiedSuccess', '邮箱验证成功'));
      onVerified(updated);
      onClose();
    } catch (error) {
      if (!mountedRef.current || openSeqRef.current !== seq || isAbortError(error)) return;
      message.error(resolveApiErrorMessage(error, t('profile.emailVerification.confirmFailed', '验证码错误或已过期')));
    } finally {
      if (mountedRef.current && openSeqRef.current === seq) {
        setConfirming(false);
      }
    }
  }, [canConfirm, message, normalizedCode, onClose, onVerified, t]);

  const handleCancel = useCallback(() => {
    if (confirming) return;
    onClose();
  }, [confirming, onClose]);

  return (
    <Modal
      title={t('profile.emailVerification.modalTitle', '验证您的邮箱')}
      open={open}
      onCancel={handleCancel}
      closable={!confirming}
      maskClosable={!confirming}
      keyboard={!confirming}
      destroyOnHidden
      width={460}
      footer={(
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'cancel',
              sort: 0,
              text: t('action.cancel', '取消'),
              disabled: confirming,
              onClick: handleCancel,
            },
            {
              key: 'confirm',
              sort: 1,
              type: 'primary',
              icon: 'CheckCircleOutlined',
              text: t('profile.emailVerification.confirmAction', '确认验证'),
              loading: confirming,
              disabled: !canConfirm,
              onClick: () => { void handleConfirm(); },
            },
          ]}
        />
      )}
    >
      <Spin spinning={statusLoading}>
        <Space orientation="vertical" size={16} style={{width: '100%'}}>
          {statusError && (
            <Alert
              type="error"
              showIcon
              title={statusError}
              action={(
                <TableActions
                  selectedKeys={[]}
                  selectedRows={[]}
                  buttons={[
                    {
                      key: 'retryStatus',
                      sort: 0,
                      size: 'small',
                      icon: 'ReloadOutlined',
                      text: t('action.refresh', '刷新'),
                      onClick: () => { void loadStatus(openSeqRef.current); },
                    },
                  ]}
                />
              )}
            />
          )}

          {mailNotConfigured && (
            <Alert
              type="warning"
              showIcon
              title={t(
                'profile.emailVerification.mailNotConfigured',
                '系统暂未配置发信邮箱服务，请联系系统管理员先配置 SMTP 发信账号。',
              )}
            />
          )}

          {alreadyVerified && (
            <Alert
              type="success"
              showIcon
              title={t('profile.emailVerification.verified', '已验证')}
            />
          )}

          {targetEmail && (
            <Typography.Paragraph style={{marginBottom: 0}}>
              {t(
                'profile.emailVerification.description',
                '系统将向 {email} 发送 6 位数字验证码，验证通过后该邮箱将标记为“已验证”。',
                {email: targetEmail},
              )}
            </Typography.Paragraph>
          )}

          <div style={{display: 'flex', alignItems: 'center', gap: 8}}>
            <Input
              value={code}
              maxLength={6}
              inputMode="numeric"
              autoComplete="one-time-code"
              aria-label={t('profile.emailVerification.codePlaceholder', '请输入 6 位数字验证码')}
              placeholder={t('profile.emailVerification.codePlaceholder', '请输入 6 位数字验证码')}
              disabled={statusLoading || mailNotConfigured || alreadyVerified || confirming || !targetEmail}
              onChange={(event) => {
                setCode(event.target.value.replace(/\D/g, '').slice(0, 6));
              }}
              onPressEnter={() => {
                if (canConfirm) {
                  void handleConfirm();
                }
              }}
              style={{flex: 1}}
            />
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'sendCode',
                  sort: 0,
                  icon: 'MailOutlined',
                  text: cooldown > 0
                    ? t('profile.emailVerification.resendAfter', '{seconds} 秒后重发', {seconds: cooldown})
                    : t('profile.emailVerification.sendCode', '发送验证码'),
                  loading: sending,
                  disabled: !canSend,
                  onClick: () => { void handleSendCode(); },
                },
              ]}
            />
          </div>
        </Space>
      </Spin>
    </Modal>
  );
};
