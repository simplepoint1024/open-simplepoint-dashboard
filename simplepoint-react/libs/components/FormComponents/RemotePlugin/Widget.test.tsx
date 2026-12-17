import {screen} from '@testing-library/react';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';

vi.mock('@simplepoint/shared/api/methods', () => ({
  get: vi.fn(),
}));

import {get} from '@simplepoint/shared/api/methods';
import {
  bindHostModuleFederationBridge,
  resetPluginRemoteRuntimeForTests,
} from '@simplepoint/shared/plugins/dynamicRemoteRuntime';
import {installTestI18n, renderWithPlatform} from '../../__tests__/testUtils';
import RemotePluginFieldWidget, {type RemotePluginFieldWidgetProps} from './Widget';
import {formatRemotePluginFallbackValue} from './model';

const mockedGet = vi.mocked(get);

function baseWidgetProps(overrides: Partial<RemotePluginFieldWidgetProps> = {}): RemotePluginFieldWidgetProps {
  return {
    id: 'field_contract',
    name: 'contract',
    label: '关联外部合同',
    schema: {type: 'string', title: '关联外部合同'},
    uiSchema: {},
    value: JSON.stringify({
      code: 'HT-2026-088',
      title: '云基础设施采购框架协议',
      vendor: {name: '阿里云计算有限公司'},
      amount: '128000.00',
    }),
    required: false,
    disabled: false,
    readonly: false,
    autofocus: false,
    onChange: vi.fn(),
    onBlur: vi.fn(),
    onFocus: vi.fn(),
    options: {
      componentProperties: {
        pluginId: {kind: 'STRING', value: 'com.acme.contract'},
        extensionKey: {kind: 'STRING', value: 'field.contract_picker@1'},
        remoteComponent: {kind: 'STRING', value: 'acmeContract/ContractPicker'},
        fallbackDisplaySpec: {
          kind: 'JSON',
          value: JSON.stringify({
            summaryTemplate: '{code} · {title}',
            fields: [
              {key: 'vendor.name', label: '供应商'},
              {key: 'amount', label: '金额'},
            ],
          }),
        },
      },
    },
    registry: {} as RemotePluginFieldWidgetProps['registry'],
    ...overrides,
  };
}

describe('RemotePluginFieldWidget', () => {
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

  it('formats fallbackDisplaySpec templates and nested fields deterministically', () => {
    const formatted = formatRemotePluginFallbackValue(
      JSON.stringify({
        code: 'HT-01',
        title: '测试合同',
        vendor: {name: '测试供应商'},
      }),
      {
        summaryTemplate: '{code} - {title}',
        fields: [{key: 'vendor.name', label: '供应商'}],
      },
    );
    expect(formatted.isEmpty).toBe(false);
    expect(formatted.summary).toBe('HT-01 - 测试合同');
    expect(formatted.entries).toEqual([{label: '供应商', value: '测试供应商'}]);
  });

  it('renders live remote FORM_COMPONENT when plugin is active', async () => {
    const RemoteContractPicker = (props: Record<string, unknown>) => (
      <div data-testid="remote-contract-picker">Live Contract Picker ({String(props.extensionKey)})</div>
    );
    bindHostModuleFederationBridge({
      registerRemotes: vi.fn(),
      loadRemote: vi.fn().mockResolvedValue({default: RemoteContractPicker}),
    });
    mockedGet.mockResolvedValue([
      {
        pluginId: 'com.acme.contract',
        pluginVersion: '1.0.0',
        tier: 'REMOTE_SERVICE',
        remoteName: 'acmeContract',
        entryUrl: '/plugins/acme-contract/mf/mf-manifest.json',
        mfVersion: '2.0',
        integrity: null,
        exposes: [],
      },
    ]);

    renderWithPlatform(<RemotePluginFieldWidget {...baseWidgetProps()} />);

    expect(await screen.findByTestId('remote-contract-picker')).toHaveTextContent(
      'Live Contract Picker (field.contract_picker@1)',
    );
  });

  it('degrades to read-only fallbackDisplaySpec snapshot when plugin is uninstalled', async () => {
    const warnSpy = vi.spyOn(console, 'warn').mockImplementation(() => {});
    const errorSpy = vi.spyOn(console, 'error').mockImplementation(() => {});
    bindHostModuleFederationBridge({registerRemotes: vi.fn(), loadRemote: vi.fn()});
    mockedGet.mockResolvedValue([]);

    renderWithPlatform(<RemotePluginFieldWidget {...baseWidgetProps()} />);

    expect(await screen.findByText('HT-2026-088 · 云基础设施采购框架协议')).toBeInTheDocument();
    expect(screen.getByText(/供应商：阿里云计算有限公司/)).toBeInTheDocument();
    expect(screen.getByText(/金额：128000.00/)).toBeInTheDocument();
    expect(screen.getByText('只读快照')).toBeInTheDocument();

    warnSpy.mockRestore();
    errorSpy.mockRestore();
  });
});
