import {fireEvent, screen, waitFor, within} from '@testing-library/react';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import {installTestI18n, renderWithPlatform} from '../__tests__/testUtils';
import PluginExtensionDesigner from './index';
import * as designerApi from './api';
import type {LowCodeManifestPreviewResponse} from './types';

vi.mock('./api', async (importOriginal) => {
  const actual = await importOriginal<typeof import('./api')>();
  return {
    ...actual,
    previewLowCodePackage: vi.fn(),
    downloadLowCodePackage: vi.fn(),
    publishLowCodePackage: vi.fn(),
  };
});

describe('PluginExtensionDesigner', () => {
  let restoreI18n: () => void;

  beforeEach(() => {
    restoreI18n = installTestI18n({locale: 'zh-CN'});
    vi.clearAllMocks();
  });

  afterEach(() => {
    restoreI18n();
  });

  it('adds all 4 Tier 3 extension types from palette and renders live interactive previews', () => {
    renderWithPlatform(<PluginExtensionDesigner scope="tenant" />);

    const canvas = screen.getByTestId('extension-canvas');
    const preview = screen.getByTestId('extension-live-preview');

    // Initial draft contains a FORM_COMPONENT template with fallback display snapshot preview
    expect(within(canvas).getAllByRole('option')).toHaveLength(1);
    expect(within(preview).getByText('只读降级快照')).toBeInTheDocument();
    expect(within(preview).getByText('费用事由')).toBeInTheDocument();

    // Add PORTAL_WIDGET (KPI)
    const portalKpiCard = screen.getByTestId('palette-template-portal-kpi');
    fireEvent.click(within(portalKpiCard).getByRole('button', {name: /添加到画布/}));
    expect(within(canvas).getAllByRole('option')).toHaveLength(2);
    expect(within(preview).getByText('KPI')).toBeInTheDocument();
    expect(within(preview).getByText('1x1')).toBeInTheDocument();

    // Add ANALYTICS_DATASOURCE
    const analyticsCard = screen.getByTestId('palette-template-analytics-datasource');
    fireEvent.click(within(analyticsCard).getByRole('button', {name: /添加到画布/}));
    expect(within(canvas).getAllByRole('option')).toHaveLength(3);
    expect(within(preview).getByText('BAR')).toBeInTheDocument();
    expect(within(preview).getByText('累计发生额')).toBeInTheDocument();

    // Add PROVIDER_CHANNEL
    const providerCard = screen.getByTestId('palette-template-provider-channel');
    fireEvent.click(within(providerCard).getByRole('button', {name: /添加到画布/}));
    expect(within(canvas).getAllByRole('option')).toHaveLength(4);
    expect(within(preview).getByText('WEBHOOK')).toBeInTheDocument();
    expect(within(preview).getByText('HMAC_SHA256')).toBeInTheDocument();
    expect(within(preview).getByText('$.data.orderNo')).toBeInTheDocument();
  });

  it('supports keyboard ArrowUp/ArrowDown and row action reordering for extensions and sub-fields', () => {
    renderWithPlatform(<PluginExtensionDesigner scope="tenant" />);

    // Add a portal widget as the second extension
    const portalCard = screen.getByTestId('palette-template-portal-kpi');
    fireEvent.click(within(portalCard).getByRole('button', {name: /添加到画布/}));

    const listbox = screen.getByRole('listbox', {name: /扩展包画布清单/});
    let rows = within(listbox).getAllByRole('option');
    expect(rows).toHaveLength(2);
    const firstKeyBefore = rows[0].getAttribute('data-extension-key');
    const secondKeyBefore = rows[1].getAttribute('data-extension-key');

    // Keyboard ArrowDown on the first item moves it to index 1
    fireEvent.keyDown(rows[0], {key: 'ArrowDown'});
    rows = within(listbox).getAllByRole('option');
    expect(rows[0].getAttribute('data-extension-key')).toBe(secondKeyBefore);
    expect(rows[1].getAttribute('data-extension-key')).toBe(firstKeyBefore);

    // Clicking "上移" row action on index 1 moves it back to index 0
    fireEvent.click(within(rows[1]).getByRole('button', {name: /上移/}));
    rows = within(listbox).getAllByRole('option');
    expect(rows[0].getAttribute('data-extension-key')).toBe(firstKeyBefore);
    expect(rows[1].getAttribute('data-extension-key')).toBe(secondKeyBefore);

    // Select first item (FORM_COMPONENT) and verify sub-field keyboard reordering
    fireEvent.click(rows[0]);
    const subFieldsBefore = screen.getAllByTestId(/^subfield-item-/);
    expect(subFieldsBefore.length).toBeGreaterThanOrEqual(2);
    const firstSubFieldId = subFieldsBefore[0].getAttribute('data-testid');
    const secondSubFieldId = subFieldsBefore[1].getAttribute('data-testid');

    fireEvent.click(within(subFieldsBefore[0]).getByRole('button', {name: /下移/}));
    const subFieldsAfter = screen.getAllByTestId(/^subfield-item-/);
    expect(subFieldsAfter[0].getAttribute('data-testid')).toBe(secondSubFieldId);
    expect(subFieldsAfter[1].getAttribute('data-testid')).toBe(firstSubFieldId);
  });

  it('validates manifest preview and displays server collision ERROR issues', async () => {
    const mockConflictPreview: LowCodeManifestPreviewResponse = {
      valid: false,
      canonicalManifestJson: JSON.stringify({schemaVersion: 'sepp/v1', pluginId: 'tenant.ext.custom-pack'}, null, 2),
      templatesBundleJson: null,
      fileChecksums: {
        'plugin-manifest.json': 'aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa',
      },
      issues: [
        {
          severity: 'ERROR',
          code: 'PLUGIN_EXTENSION_KEY_CONFLICT',
          field: 'extensions[0].extensionKey',
          message: '扩展点标识冲突: field.travel_expense@1 已被插件 com.acme.other 占用',
        },
        {
          severity: 'WARNING',
          code: 'PLUGIN_DESCRIPTION_MISSING',
          field: 'description',
          message: '建议补充详细插件描述',
        },
      ],
    };
    vi.mocked(designerApi.previewLowCodePackage).mockResolvedValueOnce(mockConflictPreview);

    renderWithPlatform(<PluginExtensionDesigner scope="tenant" />);

    fireEvent.click(screen.getByRole('button', {name: /校验清单/}));

    await waitFor(() => {
      expect(designerApi.previewLowCodePackage).toHaveBeenCalledTimes(1);
    });

    const [calledScope, calledPayload] = vi.mocked(designerApi.previewLowCodePackage).mock.calls[0];
    expect(calledScope).toBe('tenant');
    expect(calledPayload.pluginId).toBe('tenant.ext.custom-pack');
    expect(calledPayload.extensions).toHaveLength(1);
    expect(calledPayload.extensions[0].extensionType).toBe('FORM_COMPONENT');

    await waitFor(() => {
      expect(screen.getByText('PLUGIN_EXTENSION_KEY_CONFLICT')).toBeInTheDocument();
      expect(
        screen.getByText(/扩展点标识冲突: field\.travel_expense@1 已被插件 com\.acme\.other 占用/),
      ).toBeInTheDocument();
      expect(screen.getByText('PLUGIN_DESCRIPTION_MISSING')).toBeInTheDocument();
      expect(screen.getByText('plugin-manifest.json')).toBeInTheDocument();
    });
  });

  it('exports verified .sppkg package via downloadLowCodePackage', async () => {
    vi.mocked(designerApi.downloadLowCodePackage).mockResolvedValueOnce({
      filename: 'tenant.ext.custom-pack-1.0.0.sppkg',
      sha256: '0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef',
      sizeBytes: 2048,
    });

    renderWithPlatform(<PluginExtensionDesigner scope="platform" />);

    fireEvent.click(screen.getByRole('button', {name: /导出 \.sppkg 扩展包/}));

    await waitFor(() => {
      expect(designerApi.downloadLowCodePackage).toHaveBeenCalledTimes(1);
    });

    const [calledScope, calledPayload] = vi.mocked(designerApi.downloadLowCodePackage).mock.calls[0];
    expect(calledScope).toBe('platform');
    expect(calledPayload.pluginId).toBe('com.acme.lowcode-studio-pack');
    expect(calledPayload.uninstallDefaultMode).toBe('ARCHIVE_AND_DEGRADE');
  });

  it('validates, publishes, dispatches sp:plugins-changed, and notifies onPublished', async () => {
    const validPreview: LowCodeManifestPreviewResponse = {
      valid: true,
      canonicalManifestJson: '{"schemaVersion":"sepp/v1","pluginId":"tenant.ext.custom-pack"}',
      templatesBundleJson: '{"extensions":[]}',
      fileChecksums: {
        'plugin-manifest.json': 'bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb',
      },
      issues: [],
    };
    vi.mocked(designerApi.previewLowCodePackage).mockResolvedValueOnce(validPreview);
    vi.mocked(designerApi.publishLowCodePackage).mockResolvedValueOnce({
      pluginId: 'tenant.ext.custom-pack',
      name: '业务低代码扩展包',
    });

    const onPublished = vi.fn();
    const changedEvents: CustomEvent[] = [];
    const listener = (event: Event) => {
      changedEvents.push(event as CustomEvent);
    };
    window.addEventListener('sp:plugins-changed', listener);

    try {
      renderWithPlatform(<PluginExtensionDesigner scope="tenant" onPublished={onPublished} />);

      fireEvent.click(screen.getByRole('button', {name: /一键发布并安装/}));

      await waitFor(() => {
        expect(designerApi.publishLowCodePackage).toHaveBeenCalledTimes(1);
        expect(onPublished).toHaveBeenCalledWith('tenant.ext.custom-pack');
      });

      expect(changedEvents).toHaveLength(1);
      expect(changedEvents[0].detail).toEqual({
        reason: 'lowcode-publish',
        pluginId: 'tenant.ext.custom-pack',
      });
    } finally {
      window.removeEventListener('sp:plugins-changed', listener);
    }
  });

  it('blocks publishing when preview returns ERROR issues', async () => {
    vi.mocked(designerApi.previewLowCodePackage).mockResolvedValueOnce({
      valid: false,
      canonicalManifestJson: '{}',
      templatesBundleJson: null,
      fileChecksums: {},
      issues: [
        {
          severity: 'ERROR',
          code: 'PLUGIN_ID_RESERVED',
          field: 'pluginId',
          message: '租户低代码扩展包不允许使用平台官方保留前缀 com.simplepoint.',
        },
      ],
    });

    const onPublished = vi.fn();
    renderWithPlatform(<PluginExtensionDesigner scope="tenant" onPublished={onPublished} />);

    fireEvent.click(screen.getByRole('button', {name: /一键发布并安装/}));

    await waitFor(() => {
      expect(designerApi.previewLowCodePackage).toHaveBeenCalledTimes(1);
      expect(screen.getByText('PLUGIN_ID_RESERVED')).toBeInTheDocument();
    });
    expect(designerApi.publishLowCodePackage).not.toHaveBeenCalled();
    expect(onPublished).not.toHaveBeenCalled();
  });

  it('extracts filenames cleanly from Content-Disposition headers', () => {
    expect(designerApi.extractPackageFilename('attachment; filename="tenant.demo-1.0.0.sppkg"', 'fallback.sppkg')).toBe(
      'tenant.demo-1.0.0.sppkg',
    );
    expect(
      designerApi.extractPackageFilename("attachment; filename*=UTF-8''com.acme.pack-2.1.0.sppkg", 'fallback.sppkg'),
    ).toBe('com.acme.pack-2.1.0.sppkg');
    expect(designerApi.extractPackageFilename(null, 'fallback.sppkg')).toBe('fallback.sppkg');
  });
});
