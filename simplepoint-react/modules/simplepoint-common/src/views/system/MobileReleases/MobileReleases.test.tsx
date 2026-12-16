import '@testing-library/jest-dom/vitest';
import {QueryClient, QueryClientProvider} from '@tanstack/react-query';
import {fireEvent, render, screen, waitFor, within} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {App as AntApp, ConfigProvider} from 'antd';
import type {ReactElement, ReactNode} from 'react';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import * as apiClient from '@simplepoint/shared/api/client';
import * as apiMethods from '@simplepoint/shared/api/methods';
import type {I18nLike} from '@simplepoint/shared/hooks/useI18n';
import {createTranslator} from '@simplepoint/shared/i18n/translator';
import MobileReleasesPage from './index';
import {
  buildMobileReleaseSchema,
  defaultMobileReleaseFormValues,
  formatFileSize,
  generateUtcBuildNumber,
  mobileReleaseStatusTone,
  shortSha256,
  toMobileReleaseFormValues,
  toMobileReleaseUpsertPayload,
  toUploadedPackageMeta,
  type MobileLatestReleasesView,
  type MobileReleasePageView,
  type MobileReleaseView,
} from './model';

vi.mock('@simplepoint/components/SForm/Lazy', async () => import('@simplepoint/components/SForm'));

vi.mock('@simplepoint/shared/api/methods', async importOriginal => {
  const actual = await importOriginal<typeof import('@simplepoint/shared/api/methods')>();
  return {
    ...actual,
    get: vi.fn(),
    post: vi.fn(),
    put: vi.fn(),
  };
});

vi.mock('@simplepoint/shared/api/client', async importOriginal => {
  const actual = await importOriginal<typeof import('@simplepoint/shared/api/client')>();
  return {
    ...actual,
    request: vi.fn(),
  };
});

const mockedGet = vi.mocked(apiMethods.get);
const mockedPost = vi.mocked(apiMethods.post);
const mockedPut = vi.mocked(apiMethods.put);
const mockedRequest = vi.mocked(apiClient.request);

const sampleAndroidLatest: MobileReleaseView = {
  id: 'rel-1',
  platform: 'ANDROID',
  versionName: '2.1.0',
  buildNumber: 612161000,
  status: 'PUBLISHED',
  forceUpdate: true,
  minSupportedBuildNumber: 612010000,
  releaseNotes: 'Critical security fix and faster sync.',
  downloadUrl: '/common/mobile-releases/rel-1/download',
  storageObjectId: 'obj-apk-1',
  fileName: 'simplepoint-2.1.0.apk',
  fileSize: 25 * 1024 * 1024,
  sha256: 'a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2',
  latest: true,
  publishedAt: '2026-12-16T08:00:00Z',
};

const sampleIosDraft: MobileReleaseView = {
  id: 'rel-2',
  platform: 'IOS',
  versionName: '2.2.0',
  buildNumber: 612161100,
  status: 'DRAFT',
  forceUpdate: false,
  minSupportedBuildNumber: null,
  releaseNotes: 'Upcoming iOS build',
  downloadUrl: 'https://apps.apple.com/app/id123456',
  storageObjectId: null,
  fileName: null,
  fileSize: null,
  sha256: null,
  latest: false,
  publishedAt: null,
};

const sampleLatest: MobileLatestReleasesView = {
  android: sampleAndroidLatest,
  ios: null,
};

function installTestI18n(): () => void {
  const previous = window.spI18n;
  const i18n: I18nLike = {
    locale: 'zh-CN',
    messages: {},
    t: createTranslator({}),
    setLocale: () => undefined,
    ensure: async () => undefined,
  };
  window.spI18n = i18n;
  window.dispatchEvent(new Event('sp-i18n-updated'));
  return () => {
    window.spI18n = previous;
    window.dispatchEvent(new Event('sp-i18n-updated'));
  };
}

function renderView(ui: ReactElement) {
  const queryClient = new QueryClient({
    defaultOptions: {
      queries: {retry: false, gcTime: 0},
      mutations: {retry: false},
    },
  });
  function Wrapper({children}: {children: ReactNode}) {
    return (
      <ConfigProvider theme={{hashed: false}}>
        <AntApp>
          <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
        </AntApp>
      </ConfigProvider>
    );
  }
  return render(ui, {wrapper: Wrapper});
}

async function findDialogByTitle(title: string | RegExp): Promise<HTMLElement> {
  let matched: HTMLElement | undefined;
  await waitFor(() => {
    matched = screen.queryAllByRole('dialog').find(dialog => {
      const text = dialog.querySelector('.ant-modal-title')?.textContent ?? '';
      return typeof title === 'string' ? text.includes(title) : title.test(text);
    });
    expect(matched).toBeDefined();
  });
  return matched as HTMLElement;
}

describe('MobileReleases model', () => {
  it('computes UTC build numbers, formats sizes and sha256, and transforms payloads', () => {
    const fixedDate = new Date(Date.UTC(2026, 11, 16, 10, 15, 0));
    expect(generateUtcBuildNumber(fixedDate)).toBe(612161015);

    expect(formatFileSize(512)).toBe('512 B');
    expect(formatFileSize(1536)).toBe('1.5 KB');
    expect(formatFileSize(10 * 1024 * 1024)).toBe('10.00 MB');
    expect(formatFileSize(undefined)).toBe('—');

    expect(shortSha256('abcdef1234567890')).toBe('abcdef123456…');
    expect(shortSha256('short')).toBe('short');
    expect(shortSha256(null)).toBe('—');

    expect(mobileReleaseStatusTone('PUBLISHED')).toBe('success');
    expect(mobileReleaseStatusTone('DRAFT')).toBe('warning');
    expect(mobileReleaseStatusTone('DEPRECATED')).toBe('neutral');

    const defaults = defaultMobileReleaseFormValues(fixedDate);
    expect(defaults.buildNumber).toBe(612161015);
    expect(defaults.platform).toBe('ANDROID');

    const editForm = toMobileReleaseFormValues(sampleAndroidLatest);
    expect(editForm.versionName).toBe('2.1.0');
    expect(editForm.downloadUrl).toBe('');
    const uploadedMeta = toUploadedPackageMeta(sampleAndroidLatest);
    expect(uploadedMeta?.storageObjectId).toBe('obj-apk-1');
    expect(toUploadedPackageMeta(sampleIosDraft)).toBeNull();

    const payload = toMobileReleaseUpsertPayload(editForm, uploadedMeta);
    expect(payload).toMatchObject({
      platform: 'ANDROID',
      versionName: '2.1.0',
      buildNumber: 612161000,
      forceUpdate: true,
      storageObjectId: 'obj-apk-1',
      fileName: 'simplepoint-2.1.0.apk',
    });

    const draftSchema = buildMobileReleaseSchema(
      {
        platform: 'Platform',
        android: 'Android',
        ios: 'iOS',
        versionName: 'Version',
        buildNumber: 'Build',
        forceUpdate: 'Force',
        minSupportedBuildNumber: 'Min',
        downloadUrl: 'URL',
        releaseNotes: 'Notes',
        publishNow: 'Publish Now',
      },
      false,
    );
    expect(draftSchema.properties?.publishNow).toBeDefined();

    const publishedSchema = buildMobileReleaseSchema(
      {
        platform: 'Platform',
        android: 'Android',
        ios: 'iOS',
        versionName: 'Version',
        buildNumber: 'Build',
        forceUpdate: 'Force',
        minSupportedBuildNumber: 'Min',
        downloadUrl: 'URL',
        releaseNotes: 'Notes',
        publishNow: 'Publish Now',
      },
      true,
    );
    expect(publishedSchema.properties?.publishNow).toBeUndefined();
  });
});

describe('MobileReleasesPage', () => {
  let restoreI18n: () => void;

  beforeEach(() => {
    localStorage.clear();
    restoreI18n = installTestI18n();
    mockedGet.mockImplementation(async (url, params) => {
      if (url === '/common/system/mobile-releases/latest') {
        return sampleLatest;
      }
      if (url === '/common/system/mobile-releases') {
        const query = params as Record<string, unknown> | undefined;
        const all = [sampleAndroidLatest, sampleIosDraft];
        const filtered = all.filter(item => {
          if (query?.platform && item.platform !== query.platform) return false;
          if (query?.status && item.status !== query.status) return false;
          return true;
        });
        const pageView: MobileReleasePageView = {
          content: filtered,
          page: 0,
          size: 50,
          totalElements: filtered.length,
          totalPages: 1,
        };
        return pageView;
      }
      return undefined;
    });
    mockedPost.mockResolvedValue(sampleIosDraft);
    mockedPut.mockResolvedValue(sampleAndroidLatest);
    mockedRequest.mockResolvedValue(undefined);
  });

  afterEach(() => {
    vi.resetAllMocks();
    localStorage.clear();
    restoreI18n();
  });

  it('renders Android & iOS latest summary cards, release list, and platform/status filters', async () => {
    const user = userEvent.setup();
    renderView(<MobileReleasesPage />);

    expect(await screen.findByText('Critical security fix and faster sync.')).toBeInTheDocument();
    expect(screen.getByText('Android 当前最新版本')).toBeInTheDocument();
    expect(screen.getByText('iOS 当前最新版本')).toBeInTheDocument();
    expect(screen.getByText('暂未发布版本')).toBeInTheDocument();
    expect(screen.getByText('v2.2.0')).toBeInTheDocument();
    expect(screen.getByText('a1b2c3d4e5f6…')).toBeInTheDocument();

    await user.click(screen.getByText('Android', {selector: '.ant-segmented-item-label'}));
    await waitFor(() => {
      expect(mockedGet).toHaveBeenCalledWith(
        '/common/system/mobile-releases',
        expect.objectContaining({platform: 'ANDROID', page: 0}),
        expect.anything(),
      );
    });

    await user.click(screen.getByText('草稿', {selector: '.ant-segmented-item-label'}));
    await waitFor(() => {
      expect(mockedGet).toHaveBeenCalledWith(
        '/common/system/mobile-releases',
        expect.objectContaining({status: 'DRAFT', page: 0}),
        expect.anything(),
      );
    });

    const searchInput = screen.getByPlaceholderText('搜索版本号、构建号或更新说明');
    fireEvent.change(searchInput, {target: {value: '2.2'}});
    fireEvent.keyDown(searchInput, {key: 'Enter', code: 'Enter'});
    await waitFor(() => {
      expect(mockedGet).toHaveBeenCalledWith(
        '/common/system/mobile-releases',
        expect.objectContaining({keyword: '2.2'}),
        expect.anything(),
      );
    });
    fireEvent.change(searchInput, {target: {value: ''}});
    await user.click(screen.getByRole('button', {name: /刷\s*新/}));
  });

  it('renders error alert when listing releases fails and handles upload error and package removal', async () => {
    const user = userEvent.setup();
    mockedGet.mockImplementation(async url => {
      if (url === '/common/system/mobile-releases/latest') return sampleLatest;
      if (url === '/common/system/mobile-releases') throw new Error('Releases unavailable');
      return undefined;
    });
    renderView(<MobileReleasesPage />);
    expect(await screen.findByText('Releases unavailable')).toBeInTheDocument();

    // Open create modal, fail upload, then succeed and remove package, then cancel
    await user.click(screen.getByRole('button', {name: /发布新版本/}));
    const dialog = await findDialogByTitle('新建移动端版本');
    const fileInput = dialog.querySelector('input[type="file"]') as HTMLInputElement;
    const brokenFile = new File(['PK'], 'broken.apk', {type: 'application/vnd.android.package-archive'});

    mockedRequest.mockRejectedValueOnce(new Error('File too large'));
    await user.upload(fileInput, brokenFile);
    await waitFor(() => {
      expect(mockedRequest).toHaveBeenCalledWith(
        '/common/system/mobile-releases/upload-package',
        expect.objectContaining({method: 'POST'}),
      );
    });

    mockedRequest.mockResolvedValueOnce({
      storageObjectId: 'obj-temp',
      fileName: 'temp.apk',
      fileSize: 1024,
      sha256: 'abc123',
    });
    const freshInput = dialog.querySelector('input[type="file"]') as HTMLInputElement;
    const tempFile = new File(['PK2'], 'temp.apk', {type: 'application/vnd.android.package-archive'});
    await user.upload(freshInput, tempFile);
    expect(await within(dialog).findByText('temp.apk')).toBeInTheDocument();
    await user.click(within(dialog).getByRole('button', {name: /移\s*除/}));
    expect(within(dialog).queryByText('temp.apk')).not.toBeInTheDocument();
    await user.click(within(dialog).getByRole('button', {name: /取\s*消/}));
  });

  it('uploads an installer package via dragger and creates a new mobile release', async () => {
    const user = userEvent.setup();
    mockedRequest.mockResolvedValueOnce({
      storageObjectId: 'obj-apk-new',
      fileName: 'app-release-2.3.0.apk',
      fileSize: 18 * 1024 * 1024,
      sha256: 'deadbeef0123456789abcdef0123456789abcdef0123456789abcdef01234567',
      contentType: 'application/vnd.android.package-archive',
    });

    renderView(<MobileReleasesPage />);
    await screen.findByText('v2.2.0');

    await user.click(screen.getByRole('button', {name: /发布新版本/}));
    const dialog = await screen.findByRole('dialog');

    const fileInput = dialog.querySelector('input[type="file"]') as HTMLInputElement;
    expect(fileInput).not.toBeNull();
    const apkFile = new File(['PK-binary-data'], 'app-release-2.3.0.apk', {
      type: 'application/vnd.android.package-archive',
    });
    await user.upload(fileInput, apkFile);

    await waitFor(() => {
      expect(mockedRequest).toHaveBeenCalledWith(
        '/common/system/mobile-releases/upload-package',
        expect.objectContaining({method: 'POST'}),
      );
    });
    expect(await within(dialog).findByText('app-release-2.3.0.apk')).toBeInTheDocument();

    const versionInput = await within(dialog).findByLabelText(/版本号/, {}, {timeout: 5000});
    fireEvent.change(versionInput, {target: {value: '2.3.0'}});

    await user.click(within(dialog).getByRole('button', {name: /确\s*定/}));

    await waitFor(() => {
      expect(mockedPost).toHaveBeenCalledWith(
        '/common/system/mobile-releases',
        expect.objectContaining({
          platform: 'ANDROID',
          versionName: '2.3.0',
          storageObjectId: 'obj-apk-new',
          fileName: 'app-release-2.3.0.apk',
          sha256: 'deadbeef0123456789abcdef0123456789abcdef0123456789abcdef01234567',
        }),
      );
    });
  }, 15_000);

  it('publishes draft, deprecates published, edits, and deletes releases', async () => {
    const user = userEvent.setup();
    renderView(<MobileReleasesPage />);
    await screen.findByText('v2.2.0');

    // Publish draft iOS release
    const draftRow = screen.getByText('v2.2.0').closest('tr') as HTMLElement;
    await user.click(within(draftRow).getByRole('button', {name: /发布上线/}));
    const publishDialog = await findDialogByTitle('发布上线');
    await user.click(within(publishDialog).getByRole('button', {name: /发布上线/}));
    await waitFor(() => {
      expect(mockedPost).toHaveBeenCalledWith('/common/system/mobile-releases/rel-2/publish', {});
    });

    // Deprecate published Android release
    const publishedRow = screen.getByText('simplepoint-2.1.0.apk').closest('tr') as HTMLElement;
    await user.click(within(publishedRow).getByRole('button', {name: /下线废弃/}));
    const deprecateDialog = await findDialogByTitle('下线废弃');
    await user.click(within(deprecateDialog).getByRole('button', {name: /下线废弃/}));
    await waitFor(() => {
      expect(mockedPost).toHaveBeenCalledWith('/common/system/mobile-releases/rel-1/deprecate', {});
    });

    // Edit release
    await user.click(within(draftRow).getByRole('button', {name: /编辑/}));
    const editDialog = await findDialogByTitle('编辑移动端版本');
    const versionInput = await within(editDialog).findByLabelText(/版本号/, {}, {timeout: 5000});
    fireEvent.change(versionInput, {target: {value: '2.2.1'}});
    await user.click(within(editDialog).getByRole('button', {name: /确\s*定/}));
    await waitFor(() => {
      expect(mockedPut).toHaveBeenCalledWith(
        '/common/system/mobile-releases/rel-2',
        expect.objectContaining({versionName: '2.2.1'}),
      );
    });

    // Delete release
    await user.click(within(draftRow).getByRole('button', {name: /删除/}));
    const deleteDialog = await findDialogByTitle('确认删除');
    await user.click(within(deleteDialog).getByRole('button', {name: /删\s*除/}));
    await waitFor(() => {
      expect(mockedRequest).toHaveBeenCalledWith('/common/system/mobile-releases/rel-2', {method: 'DELETE'});
    });
  }, 15_000);
});
