import '@testing-library/jest-dom/vitest';
import {createTranslator, type Messages} from '@simplepoint/shared/i18n/translator';
import type {I18nLike} from '@simplepoint/shared/hooks/useI18n';
import {act, fireEvent, render, screen, waitFor} from '@testing-library/react';
import {App as AntApp, ConfigProvider} from 'antd';
import type {ReactElement} from 'react';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import type {CurrentProfile} from '../../fetches/user';
import {EmailVerifyModal} from './EmailVerifyModal';

const {getMock, postMock} = vi.hoisted(() => ({
  getMock: vi.fn(),
  postMock: vi.fn(),
}));

vi.mock('@simplepoint/shared/api/methods', () => ({
  get: getMock,
  post: postMock,
}));

function installTestI18n(options?: {locale?: string; messages?: Messages; ensure?: (ns: string[]) => Promise<void>}) {
  const previous = window.spI18n;
  let currentLocale = options?.locale ?? 'zh-CN';
  const messages: Messages = options?.messages ?? {};
  const ensureMock = options?.ensure ?? vi.fn(async () => {});

  const i18n: I18nLike = {
    get locale() {
      return currentLocale;
    },
    messages,
    t: createTranslator(messages),
    setLocale: (code: string) => {
      currentLocale = code;
      window.dispatchEvent(new Event('sp-i18n-updated'));
    },
    ensure: ensureMock,
  };

  window.spI18n = i18n;
  window.dispatchEvent(new Event('sp-i18n-updated'));

  return {
    ensureMock,
    restore: () => {
      window.spI18n = previous;
      window.dispatchEvent(new Event('sp-i18n-updated'));
    },
  };
}

function renderModal(ui: ReactElement) {
  return render(
    <ConfigProvider theme={{hashed: false}}>
      <AntApp>{ui}</AntApp>
    </ConfigProvider>,
  );
}

describe('EmailVerifyModal', () => {
  let restoreI18n: () => void;

  beforeEach(() => {
    getMock.mockReset();
    postMock.mockReset();
    const installed = installTestI18n();
    restoreI18n = installed.restore;
  });

  afterEach(() => {
    vi.useRealTimers();
    restoreI18n();
  });

  it('does not fetch status when closed', () => {
    renderModal(
      <EmailVerifyModal open={false} email="alice@example.com" onClose={vi.fn()} onVerified={vi.fn()}/>,
    );

    expect(getMock).not.toHaveBeenCalled();
    expect(postMock).not.toHaveBeenCalled();
    expect(screen.queryByText('验证您的邮箱')).not.toBeInTheDocument();
  });

  it('loads status, sends code with countdown, and confirms verification', async () => {
    const onClose = vi.fn();
    const onVerified = vi.fn();
    const updatedProfile: CurrentProfile = {
      id: 'user-1',
      email: 'alice@example.com',
      emailVerified: true,
    };

    getMock.mockResolvedValueOnce({
      email: 'alice@example.com',
      emailVerified: false,
      mailConfigured: true,
    });
    postMock
      .mockResolvedValueOnce({
        maskedEmail: 'al***@example.com',
        expiresInSeconds: 600,
        cooldownSeconds: 60,
      })
      .mockResolvedValueOnce(updatedProfile);

    renderModal(
      <EmailVerifyModal open={true} email="alice@example.com" onClose={onClose} onVerified={onVerified}/>,
    );

    await waitFor(() => {
      expect(getMock).toHaveBeenCalledWith(
        '/common/users/me/email-verification/status',
        undefined,
        expect.objectContaining({signal: expect.any(AbortSignal)}),
      );
    });

    expect(screen.getByText(/alice@example\.com/)).toBeInTheDocument();

    const sendButton = screen.getByRole('button', {name: /发送验证码/});
    const confirmButton = screen.getByRole('button', {name: /确认验证/});
    expect(sendButton).toBeEnabled();
    expect(confirmButton).toBeDisabled();

    vi.useFakeTimers();
    await act(async () => {
      fireEvent.click(sendButton);
      await Promise.resolve();
    });

    expect(postMock).toHaveBeenCalledWith('/common/users/me/email-verification/send', {});
    expect(screen.getByRole('button', {name: /60 秒后重发/})).toBeDisabled();

    await act(async () => {
      await vi.advanceTimersByTimeAsync(1000);
    });
    expect(screen.getByRole('button', {name: /59 秒后重发/})).toBeDisabled();

    await act(async () => {
      await vi.advanceTimersByTimeAsync(59_000);
    });
    expect(screen.getByRole('button', {name: /发送验证码/})).toBeEnabled();
    vi.useRealTimers();

    const input = screen.getByPlaceholderText('请输入 6 位数字验证码');
    fireEvent.change(input, {target: {value: '12a34b5678'}});
    expect(input).toHaveValue('123456');
    expect(confirmButton).toBeEnabled();

    fireEvent.click(confirmButton);

    await waitFor(() => {
      expect(postMock).toHaveBeenCalledWith('/common/users/me/email-verification/confirm', {code: '123456'});
    });
    await waitFor(() => {
      expect(onVerified).toHaveBeenCalledWith(updatedProfile);
      expect(onClose).toHaveBeenCalledTimes(1);
    });
  });

  it('shows warning alert and disables actions when mail service is not configured', async () => {
    getMock.mockResolvedValueOnce({
      email: 'alice@example.com',
      emailVerified: false,
      mailConfigured: false,
    });

    renderModal(
      <EmailVerifyModal open={true} email="alice@example.com" onClose={vi.fn()} onVerified={vi.fn()}/>,
    );

    await waitFor(() => {
      expect(screen.getByText(/系统暂未配置发信邮箱服务/)).toBeInTheDocument();
    });

    expect(screen.getByRole('button', {name: /发送验证码/})).toBeDisabled();
    expect(screen.getByRole('button', {name: /确认验证/})).toBeDisabled();
    expect(screen.getByPlaceholderText('请输入 6 位数字验证码')).toBeDisabled();
  });

  it('shows verified notice and disables actions when email is already verified', async () => {
    getMock.mockResolvedValueOnce({
      email: 'alice@example.com',
      emailVerified: true,
      mailConfigured: true,
    });

    renderModal(
      <EmailVerifyModal open={true} email="alice@example.com" onClose={vi.fn()} onVerified={vi.fn()}/>,
    );

    await waitFor(() => {
      expect(screen.getByText('已验证')).toBeInTheDocument();
    });

    expect(screen.getByRole('button', {name: /发送验证码/})).toBeDisabled();
    expect(screen.getByRole('button', {name: /确认验证/})).toBeDisabled();
  });

  it('recovers from status load failure on retry and handles send/confirm failures', async () => {
    const onClose = vi.fn();
    const onVerified = vi.fn();

    getMock
      .mockRejectedValueOnce(new Error('服务暂不可用'))
      .mockResolvedValueOnce({
        email: 'bob@example.com',
        emailVerified: false,
        mailConfigured: true,
      });

    renderModal(
      <EmailVerifyModal open={true} email="bob@example.com" onClose={onClose} onVerified={onVerified}/>,
    );

    await waitFor(() => {
      expect(screen.getByText('服务暂不可用')).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole('button', {name: /刷\s*新/}));

    await waitFor(() => {
      expect(getMock).toHaveBeenCalledTimes(2);
      expect(screen.getByRole('button', {name: /发送验证码/})).toBeEnabled();
    });

    postMock.mockRejectedValueOnce(new Error('发送频繁'));
    fireEvent.click(screen.getByRole('button', {name: /发送验证码/}));

    await waitFor(() => {
      expect(postMock).toHaveBeenCalledWith('/common/users/me/email-verification/send', {});
    });
    expect(screen.getByRole('button', {name: /发送验证码/})).toBeEnabled();

    const input = screen.getByPlaceholderText('请输入 6 位数字验证码');
    fireEvent.change(input, {target: {value: '654321'}});

    postMock.mockRejectedValueOnce(new Error('验证码已过期'));
    fireEvent.keyDown(input, {key: 'Enter', code: 'Enter', charCode: 13});

    await waitFor(() => {
      expect(postMock).toHaveBeenCalledWith('/common/users/me/email-verification/confirm', {code: '654321'});
    });
    expect(onVerified).not.toHaveBeenCalled();
    expect(onClose).not.toHaveBeenCalled();

    fireEvent.click(screen.getByRole('button', {name: /取\s*消/}));
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it('aborts in-flight status fetch when modal closes', async () => {
    let capturedSignal: AbortSignal | undefined;
    let resolveStatus: ((value: unknown) => void) | undefined;

    getMock.mockImplementationOnce((_url: string, _params: unknown, options?: {signal?: AbortSignal}) => {
      capturedSignal = options?.signal;
      return new Promise((resolve) => {
        resolveStatus = resolve;
      });
    });

    const onClose = vi.fn();
    const {rerender} = renderModal(
      <EmailVerifyModal open={true} email="alice@example.com" onClose={onClose} onVerified={vi.fn()}/>,
    );

    await waitFor(() => {
      expect(capturedSignal).toBeDefined();
    });
    expect(capturedSignal?.aborted).toBe(false);

    rerender(
      <ConfigProvider theme={{hashed: false}}>
        <AntApp>
          <EmailVerifyModal open={false} email="alice@example.com" onClose={onClose} onVerified={vi.fn()}/>
        </AntApp>
      </ConfigProvider>,
    );

    expect(capturedSignal?.aborted).toBe(true);
    await act(async () => {
      resolveStatus?.({email: 'alice@example.com', emailVerified: false, mailConfigured: true});
      await Promise.resolve();
    });
  });
});
