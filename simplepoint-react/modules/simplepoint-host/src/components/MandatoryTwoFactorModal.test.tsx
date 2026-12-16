import '@testing-library/jest-dom/vitest';
import type {I18nLike} from '@simplepoint/shared/hooks/useI18n';
import {createTranslator, type Messages} from '@simplepoint/shared/i18n/translator';
import {act, fireEvent, render, screen, waitFor, within} from '@testing-library/react';
import {App as AntApp, ConfigProvider} from 'antd';
import type {ReactElement} from 'react';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import {MandatoryTwoFactorModal} from './MandatoryTwoFactorModal';

const {getMock, postMock} = vi.hoisted(() => ({
  getMock: vi.fn(),
  postMock: vi.fn(),
}));

vi.mock('@simplepoint/shared/api/methods', () => ({
  get: getMock,
  post: postMock,
}));

const SAMPLE_SVG = '<svg xmlns="http://www.w3.org/2000/svg" width="200" height="200"><rect width="200" height="200"/></svg>';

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

describe('MandatoryTwoFactorModal', () => {
  let restoreI18n: () => void;
  let ensureMock: ReturnType<typeof vi.fn<(ns: string[]) => Promise<void>>>;

  beforeEach(() => {
    getMock.mockReset();
    postMock.mockReset();
    ensureMock = vi.fn<(ns: string[]) => Promise<void>>(async () => {});
    const installed = installTestI18n({locale: 'zh-CN', ensure: ensureMock});
    restoreI18n = installed.restore;
  });

  afterEach(() => {
    restoreI18n();
    vi.restoreAllMocks();
  });

  it('causes zero side effects when closed', () => {
    renderModal(
      <MandatoryTwoFactorModal open={false} onCompleted={vi.fn()} onLogout={vi.fn()}/>,
    );

    expect(ensureMock).not.toHaveBeenCalled();
    expect(postMock).not.toHaveBeenCalled();
    expect(getMock).not.toHaveBeenCalled();
    expect(screen.queryByText('需要开启两步验证（2FA）')).not.toBeInTheDocument();
  });

  it('ensures profile i18n, loads QR setup, copies secret, and confirms 6-digit TOTP', async () => {
    const onCompleted = vi.fn();
    const onLogout = vi.fn();
    const writeTextMock = vi.fn(async () => {});
    Object.defineProperty(navigator, 'clipboard', {
      configurable: true,
      value: {writeText: writeTextMock},
    });

    postMock
      .mockResolvedValueOnce({
        secret: 'JBSWY3DPEHPK3PXP',
        otpauthUrl: 'otpauth://totp/SimplePoint:alice?secret=JBSWY3DPEHPK3PXP',
        qrCodeSvg: SAMPLE_SVG,
        expiresInSeconds: 600,
      })
      .mockResolvedValueOnce({
        twoFactorEnabled: true,
        requiresRelogin: false,
      });

    getMock.mockResolvedValueOnce({
      twoFactor: 'https://auth.example.com/account/2fa',
      externalIdentities: 'https://auth.example.com/account/external-identities',
    });

    renderModal(
      <MandatoryTwoFactorModal open={true} onCompleted={onCompleted} onLogout={onLogout}/>,
    );

    await waitFor(() => {
      expect(ensureMock).toHaveBeenCalledWith(['profile']);
    });

    await waitFor(() => {
      expect(postMock).toHaveBeenCalledWith(
        '/common/users/me/2fa/setup',
        {},
        expect.objectContaining({signal: expect.any(AbortSignal)}),
      );
    });

    // Non-dismissible: no close button
    expect(document.querySelector('.ant-modal-close')).toBeNull();

    // Renders warning banner, QR image via data URL (not raw SVG DOM), secret, and full setup link
    expect(screen.getByText(/系统安全策略要求所有用户必须开启两步验证/)).toBeInTheDocument();
    const qrImg = await screen.findByAltText('2FA QR Code');
    expect(qrImg).toHaveAttribute('src', `data:image/svg+xml;charset=utf-8,${encodeURIComponent(SAMPLE_SVG)}`);
    expect(screen.getByText('JBSWY3DPEHPK3PXP')).toBeInTheDocument();

    const fullPageLink = await screen.findByRole('link', {name: /前往完整设置页/});
    expect(fullPageLink).toHaveAttribute('href', 'https://auth.example.com/account/2fa');

    // Copy secret key
    fireEvent.click(screen.getByRole('button', {name: /复制密钥/}));
    await waitFor(() => {
      expect(writeTextMock).toHaveBeenCalledWith('JBSWY3DPEHPK3PXP');
    });

    // Verify & Enable button is disabled until 6 numeric digits are entered
    const confirmBtn = screen.getByRole('button', {name: /验证并开启 2FA/});
    expect(confirmBtn).toBeDisabled();

    const input = screen.getByPlaceholderText('请输入 6 位动态验证码');
    fireEvent.change(input, {target: {value: '65x43y2199'}});
    expect(input).toHaveValue('654321');
    expect(confirmBtn).toBeEnabled();

    fireEvent.click(confirmBtn);

    await waitFor(() => {
      expect(postMock).toHaveBeenCalledWith('/common/users/me/2fa/confirm', {code: '654321'});
      expect(onCompleted).toHaveBeenCalledTimes(1);
    });
    expect(onLogout).not.toHaveBeenCalled();
  });

  it('refreshes 2FA status and completes only when enabled', async () => {
    const onCompleted = vi.fn();
    const onLogout = vi.fn();

    postMock.mockResolvedValueOnce({
      secret: 'SECRET123',
      otpauthUrl: 'otpauth://totp/SimplePoint:bob?secret=SECRET123',
      qrCodeSvg: SAMPLE_SVG,
      expiresInSeconds: 600,
    });
    let statusChecks = 0;
    getMock.mockImplementation(async (url) => {
      if (url === '/account/security-links') {
        throw new Error('links unavailable');
      }
      if (url === '/common/users/me/2fa/status') {
        statusChecks += 1;
        return statusChecks === 1
          ? {
            twoFactorEnabled: false,
            twoFactorEnforced: true,
            twoFactorSetupRequired: true,
            pending: true,
          }
          : {
            twoFactorEnabled: true,
            twoFactorEnforced: true,
            twoFactorSetupRequired: false,
            pending: false,
          };
      }
      return undefined;
    });

    renderModal(
      <MandatoryTwoFactorModal open={true} onCompleted={onCompleted} onLogout={onLogout}/>,
    );

    await screen.findByText('SECRET123');
    await waitFor(() => {
      expect(getMock).toHaveBeenCalledWith('/account/security-links', undefined, expect.anything());
    });
    // Security links failure is silently ignored (link button omitted)
    expect(screen.queryByRole('link', {name: /前往完整设置页/})).not.toBeInTheDocument();

    const refreshBtn = screen.getByRole('button', {name: /我已完成设置，刷新状态/});
    fireEvent.click(refreshBtn);

    await waitFor(() => {
      expect(statusChecks).toBe(1);
      expect(refreshBtn).not.toHaveClass('ant-btn-loading');
      expect(refreshBtn).toBeEnabled();
    });
    expect(onCompleted).not.toHaveBeenCalled();

    fireEvent.click(refreshBtn);

    await waitFor(() => {
      expect(statusChecks).toBe(2);
      expect(onCompleted).toHaveBeenCalledTimes(1);
    });
    await waitFor(() => {
      expect(screen.getByRole('button', {name: /退出登录/})).toBeEnabled();
    });

    fireEvent.click(screen.getByRole('button', {name: /退出登录/}));
    expect(onLogout).toHaveBeenCalledTimes(1);
  });

  it('handles setup failure with retry, confirm failure, and clipboard rejection', async () => {
    const onCompleted = vi.fn();
    const writeTextMock = vi.fn(async () => {
      throw new Error('clipboard denied');
    });
    Object.defineProperty(navigator, 'clipboard', {
      configurable: true,
      value: {writeText: writeTextMock},
    });

    postMock
      .mockRejectedValueOnce(new Error('2FA 服务不可用'))
      .mockResolvedValueOnce({
        secret: 'RETRYSECRET',
        otpauthUrl: 'otpauth://totp/SimplePoint:carol?secret=RETRYSECRET',
        qrCodeSvg: SAMPLE_SVG,
        expiresInSeconds: 600,
      })
      .mockRejectedValueOnce(new Error('验证码无效'));

    getMock.mockResolvedValueOnce({});

    renderModal(
      <MandatoryTwoFactorModal open={true} onCompleted={onCompleted} onLogout={vi.fn()}/>,
    );

    await waitFor(() => {
      expect(screen.getByText('2FA 服务不可用')).toBeInTheDocument();
    });

    const errorAlert = screen.getByText('2FA 服务不可用').closest('[role="alert"]');
    expect(errorAlert).not.toBeNull();
    fireEvent.click(within(errorAlert as HTMLElement).getByRole('button', {name: /刷\s*新/}));

    await screen.findByText('RETRYSECRET');

    fireEvent.click(screen.getByRole('button', {name: /复制密钥/}));
    await waitFor(() => {
      expect(writeTextMock).toHaveBeenCalledWith('RETRYSECRET');
    });

    const input = screen.getByPlaceholderText('请输入 6 位动态验证码');
    fireEvent.change(input, {target: {value: '111222'}});
    fireEvent.keyDown(input, {key: 'Enter', code: 'Enter', charCode: 13});

    await waitFor(() => {
      expect(postMock).toHaveBeenCalledWith('/common/users/me/2fa/confirm', {code: '111222'});
    });
    expect(onCompleted).not.toHaveBeenCalled();
  });

  it('aborts in-flight setup request when modal closes', async () => {
    let capturedSignal: AbortSignal | undefined;
    let resolveSetup: ((value: unknown) => void) | undefined;

    postMock.mockImplementationOnce((_url: string, _data: unknown, options?: {signal?: AbortSignal}) => {
      capturedSignal = options?.signal;
      return new Promise((resolve) => {
        resolveSetup = resolve;
      });
    });
    getMock.mockResolvedValueOnce({});

    const {rerender} = renderModal(
      <MandatoryTwoFactorModal open={true} onCompleted={vi.fn()} onLogout={vi.fn()}/>,
    );

    await waitFor(() => {
      expect(capturedSignal).toBeDefined();
    });
    expect(capturedSignal?.aborted).toBe(false);

    rerender(
      <ConfigProvider theme={{hashed: false}}>
        <AntApp>
          <MandatoryTwoFactorModal open={false} onCompleted={vi.fn()} onLogout={vi.fn()}/>
        </AntApp>
      </ConfigProvider>,
    );

    expect(capturedSignal?.aborted).toBe(true);
    await act(async () => {
      resolveSetup?.({
        secret: 'LATE',
        otpauthUrl: 'otpauth://totp/SimplePoint:late?secret=LATE',
        qrCodeSvg: SAMPLE_SVG,
        expiresInSeconds: 600,
      });
      await Promise.resolve();
    });
  });
});
