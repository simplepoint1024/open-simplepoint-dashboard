import {act, screen, waitFor} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';

vi.mock('@simplepoint/shared/api/methods', () => ({
  get: vi.fn(),
}));

import {get} from '@simplepoint/shared/api/methods';
import {
  bindHostModuleFederationBridge,
  getRemoteCircuitState,
  loadDynamicPluginRemote,
  notifyPluginsChanged,
  resetPluginRemoteRuntimeForTests,
  syncActivePluginRemotes,
  type PluginRemoteManifestView,
} from '@simplepoint/shared/plugins/dynamicRemoteRuntime';
import {installTestI18n, renderWithPlatform} from '../__tests__/testUtils';
import DynamicRemoteMount from './DynamicRemoteMount';

const mockedGet = vi.mocked(get);

function createManifest(overrides: Partial<PluginRemoteManifestView> = {}): PluginRemoteManifestView {
  return {
    pluginId: 'com.acme.crm',
    pluginVersion: '1.0.0',
    tier: 'REMOTE_SERVICE',
    remoteName: 'acmeCrm',
    entryUrl: '/plugins/acme-crm/mf/mf-manifest.json',
    mfVersion: '2.0',
    integrity: null,
    exposes: [],
    ...overrides,
  };
}

describe('DynamicRemoteMount', () => {
  let restoreI18n: () => void;

  beforeEach(() => {
    restoreI18n = installTestI18n();
    resetPluginRemoteRuntimeForTests();
    mockedGet.mockReset();
  });

  afterEach(() => {
    restoreI18n();
    resetPluginRemoteRuntimeForTests();
    vi.restoreAllMocks();
  });

  it('loads and renders the remote component with forwarded componentProps', async () => {
    const RemoteWidget = (props: Record<string, unknown>) => (
      <div data-testid="remote-widget">Loaded: {String(props.label ?? '')}</div>
    );
    const loadRemote = vi.fn().mockResolvedValue({default: RemoteWidget});
    bindHostModuleFederationBridge({registerRemotes: vi.fn(), loadRemote});
    mockedGet.mockResolvedValue([createManifest()]);

    renderWithPlatform(
      <DynamicRemoteMount
        remoteSpec="acmeCrm/DashboardWidget"
        pluginId="com.acme.crm"
        title="CRM 仪表盘"
        componentProps={{label: 'Q4 Pipeline'}}
      />,
    );

    expect(await screen.findByTestId('remote-widget')).toHaveTextContent('Loaded: Q4 Pipeline');
    expect(loadRemote).toHaveBeenCalledWith('acmeCrm/DashboardWidget');
  });

  it('shows read-only fallback snapshot when plugin is inactive/uninstalled', async () => {
    const warnSpy = vi.spyOn(console, 'warn').mockImplementation(() => {});
    const errorSpy = vi.spyOn(console, 'error').mockImplementation(() => {});
    bindHostModuleFederationBridge({registerRemotes: vi.fn(), loadRemote: vi.fn()});
    mockedGet.mockResolvedValue([]);

    renderWithPlatform(
      <DynamicRemoteMount
        remoteSpec="acmeCrm/ContractField"
        pluginId="com.acme.crm"
        title="合同审批扩展"
        fallback={<div data-testid="readonly-snapshot">只读合同快照：HT-2026-001</div>}
      />,
    );

    expect(await screen.findByTestId('readonly-snapshot')).toHaveTextContent('只读合同快照：HT-2026-001');
    expect(screen.getByText(/扩展插件已停用或卸载/)).toBeInTheDocument();
    warnSpy.mockRestore();
    errorSpy.mockRestore();
  });

  it('renders circuit-breaker banner when OPEN and recovers on TableActions retry click', async () => {
    const user = userEvent.setup();
    const RecoveredWidget = () => <div data-testid="recovered-widget">Recovered OK</div>;
    const loadRemote = vi
      .fn()
      .mockRejectedValueOnce(new Error('boom 1'))
      .mockRejectedValueOnce(new Error('boom 2'))
      .mockRejectedValueOnce(new Error('boom 3'))
      .mockResolvedValueOnce({default: RecoveredWidget});
    bindHostModuleFederationBridge({registerRemotes: vi.fn(), loadRemote});
    mockedGet.mockResolvedValue([createManifest()]);
    await syncActivePluginRemotes();

    for (let i = 0; i < 3; i++) {
      await expect(loadDynamicPluginRemote('acmeCrm/Widget')).rejects.toThrow();
    }
    expect(getRemoteCircuitState('acmeCrm').status).toBe('OPEN');

    renderWithPlatform(
      <DynamicRemoteMount
        remoteSpec="acmeCrm/Widget"
        pluginId="com.acme.crm"
        title="CRM 卡片"
        fallback={<div data-testid="circuit-fallback">降级快照</div>}
      />,
    );

    expect(screen.getByText(/远程插件已触发熔断保护/)).toBeInTheDocument();
    expect(screen.getByText(/熔断中 \(OPEN\)/)).toBeInTheDocument();
    expect(screen.getByTestId('circuit-fallback')).toBeInTheDocument();

    const retryBtn = screen.getByRole('button', {name: /重\s*试/});
    expect(retryBtn).toHaveClass('sp-table-button');
    await user.click(retryBtn);

    expect(await screen.findByTestId('recovered-widget')).toHaveTextContent('Recovered OK');
    expect(getRemoteCircuitState('acmeCrm').status).toBe('CLOSED');
  });

  it('re-evaluates automatically when sp:plugins-changed fires on uninstall and reinstall', async () => {
    const warnSpy = vi.spyOn(console, 'warn').mockImplementation(() => {});
    const errorSpy = vi.spyOn(console, 'error').mockImplementation(() => {});
    const LiveV1 = () => <div data-testid="live-widget">Live v1</div>;
    const LiveV2 = () => <div data-testid="live-widget">Live v2</div>;
    const loadRemote = vi.fn().mockResolvedValueOnce({default: LiveV1}).mockResolvedValueOnce({default: LiveV2});
    bindHostModuleFederationBridge({registerRemotes: vi.fn(), loadRemote});

    // Initially active (v1)
    mockedGet.mockResolvedValueOnce([createManifest({pluginVersion: '1.0.0'})]);

    renderWithPlatform(
      <DynamicRemoteMount
        remoteSpec="acmeCrm/LiveCard"
        pluginId="com.acme.crm"
        fallback={<div data-testid="fallback-card">只读降级卡片</div>}
      />,
    );

    expect(await screen.findByTestId('live-widget')).toHaveTextContent('Live v1');

    // Uninstall plugin -> empty remotes -> fallback renders automatically
    mockedGet.mockResolvedValueOnce([]);
    act(() => {
      notifyPluginsChanged({reason: 'uninstall', pluginId: 'com.acme.crm'});
    });

    expect(await screen.findByTestId('fallback-card')).toHaveTextContent('只读降级卡片');

    // Reinstall plugin (v2) -> live v2 renders automatically
    mockedGet.mockResolvedValueOnce([createManifest({pluginVersion: '2.0.0'})]);
    act(() => {
      notifyPluginsChanged({reason: 'install', pluginId: 'com.acme.crm'});
    });

    await waitFor(() => {
      expect(screen.getByTestId('live-widget')).toHaveTextContent('Live v2');
    });

    warnSpy.mockRestore();
    errorSpy.mockRestore();
  });

  it('isolates render errors thrown inside a remote component inside ErrorBoundary', async () => {
    const warnSpy = vi.spyOn(console, 'warn').mockImplementation(() => {});
    const errorSpy = vi.spyOn(console, 'error').mockImplementation(() => {});
    const BrokenWidget = () => {
      throw new Error('Remote runtime crash');
    };
    bindHostModuleFederationBridge({
      registerRemotes: vi.fn(),
      loadRemote: vi.fn().mockResolvedValue({default: BrokenWidget}),
    });
    mockedGet.mockResolvedValue([createManifest()]);

    renderWithPlatform(
      <DynamicRemoteMount remoteSpec="acmeCrm/BrokenWidget" pluginId="com.acme.crm" title="异常组件" />,
    );

    expect(await screen.findByText(/远程插件组件加载失败/)).toBeInTheDocument();
    expect(screen.getByText(/Remote runtime crash/)).toBeInTheDocument();
    warnSpy.mockRestore();
    errorSpy.mockRestore();
  });
});
