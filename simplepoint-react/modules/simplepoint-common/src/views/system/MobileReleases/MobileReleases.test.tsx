import '@testing-library/jest-dom/vitest';
import * as apiClient from '@simplepoint/shared/api/client';
import * as apiMethods from '@simplepoint/shared/api/methods';
import type {I18nLike} from '@simplepoint/shared/hooks/useI18n';
import type {TableSchema, TableSchemaProps} from '@simplepoint/shared/hooks/useSchema';
import {createTranslator} from '@simplepoint/shared/i18n/translator';
import type {Page} from '@simplepoint/shared/types/request';
import {QueryClient, QueryClientProvider} from '@tanstack/react-query';
import {fireEvent, render, screen, waitFor, within} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {App as AntApp, ConfigProvider} from 'antd';
import type {ReactElement, ReactNode} from 'react';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import MobileReleasesPage from './index';
import {
  buildMobileReleaseSchema,
  canDeprecateMobileRelease,
  canPublishMobileRelease,
  defaultMobileReleaseFormValues,
  enrichMobileReleaseTableSchema,
  formatFileSize,
  generateUtcBuildNumber,
  hasMobileReleaseArtifact,
  mobileReleaseStatusTone,
  shortSha256,
  toMobileReleaseFormValues,
  toMobileReleaseUpsertPayload,
  toUploadedPackageMeta,
  type MobileReleaseView,
} from './model';

vi.mock('@simplepoint/components/SForm/Lazy', async () => import('@simplepoint/components/SForm'));

vi.mock('@simplepoint/shared/api/methods', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@simplepoint/shared/api/methods')>();
  return {
    ...actual,
    get: vi.fn(),
    post: vi.fn(),
    put: vi.fn(),
  };
});

vi.mock('@simplepoint/shared/api/client', async (importOriginal) => {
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
  createdAt: '2026-12-16T07:00:00Z',
  updatedAt: '2026-12-16T08:00:00Z',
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
  createdAt: '2026-12-16T09:00:00Z',
  updatedAt: '2026-12-16T09:00:00Z',
};

const sampleDraftNoArtifact: MobileReleaseView = {
  id: 'rel-3',
  platform: 'ANDROID',
  versionName: '2.3.0-rc1',
  buildNumber: 612161200,
  status: 'DRAFT',
  forceUpdate: false,
  minSupportedBuildNumber: null,
  releaseNotes: 'Draft pending upload',
  downloadUrl: null,
  storageObjectId: null,
  fileName: null,
  fileSize: null,
  sha256: null,
  latest: false,
  publishedAt: null,
  createdAt: '2026-12-16T09:30:00Z',
  updatedAt: '2026-12-16T09:30:00Z',
};

const sampleDeprecated: MobileReleaseView = {
  id: 'rel-4',
  platform: 'IOS',
  versionName: '1.9.0',
  buildNumber: 612000100,
  status: 'DEPRECATED',
  forceUpdate: false,
  minSupportedBuildNumber: null,
  releaseNotes: 'Retired release',
  downloadUrl: 'https://apps.apple.com/app/id123456',
  storageObjectId: null,
  fileName: null,
  fileSize: null,
  sha256: null,
  latest: false,
  publishedAt: '2026-11-01T08:00:00Z',
  createdAt: '2026-11-01T07:00:00Z',
  updatedAt: '2026-12-01T08:00:00Z',
};

const TEST_MESSAGES: Record<string, string> = {
  'table.button.create': '新增',
  'table.button.edit': '编辑',
  'table.button.delete': '删除',
  'table.actions': '操作',
  'table.confirmDeleteTitle': '确认删除',
  'mobileReleases.title': '移动端发版',
  'mobileReleases.action.publish': '发布上线',
  'mobileReleases.action.deprecate': '下线废弃',
  'mobileReleases.action.upload': '上传安装包（.apk/.aab/.ipa）',
  'mobileReleases.platform.ANDROID': 'Android',
  'mobileReleases.platform.IOS': 'iOS',
  'mobileReleases.status.DRAFT': '草稿',
  'mobileReleases.status.PUBLISHED': '已发布',
  'mobileReleases.status.DEPRECATED': '已下线',
  'mobileReleases.badge.latest': '当前最新',
  'mobileReleases.badge.forceUpdate': '强制更新',
  'mobileReleases.field.platform': '目标平台',
  'mobileReleases.field.versionName': '版本号',
  'mobileReleases.field.buildNumber': '构建号',
  'mobileReleases.field.status': '发布状态',
  'mobileReleases.field.forceUpdate': '强制更新',
  'mobileReleases.field.minSupportedBuildNumber': '最低兼容构建号',
  'mobileReleases.field.releaseNotes': '更新说明',
  'mobileReleases.field.downloadUrl': '外部下载 / 商店地址',
  'mobileReleases.field.packageFile': '托管安装包',
  'mobileReleases.field.fileSize': '包体积',
  'mobileReleases.field.sha256': 'SHA-256 校验值',
  'mobileReleases.field.publishedAt': '发布时间',
  'mobileReleases.field.publishNow': '保存后立即发布',
  'mobileReleases.modal.createTitle': '新建移动端版本',
  'mobileReleases.modal.editTitle': '编辑移动端版本',
  'mobileReleases.uploadHint':
    '支持上传 APK/AAB/IPA 安装包（最大 64 MiB）并自动计算 SHA-256，或填写外部下载 / App Store 地址。',
  'mobileReleases.uploadSuccess': '安装包上传成功：{fileName}',
  'mobileReleases.uploadFailed': '安装包上传失败',
  'mobileReleases.saved': '移动端版本已保存',
  'mobileReleases.published': '移动端版本已发布上线',
  'mobileReleases.deprecated': '移动端版本已下线',
  'mobileReleases.deleted': '移动端版本已删除',
  'mobileReleases.confirmPublish': '确认发布 {platform} v{version}（Build {build}）吗？',
  'mobileReleases.confirmDeprecate': '确认下线 {platform} v{version}（Build {build}）吗？下线后客户端将不再匹配此版本。',
  'mobileReleases.confirmDelete': '确认删除 {platform} v{version}（Build {build}）吗？',
  'tenant.resources.createdAt': '创建时间',
  'tenant.resources.updatedAt': '更新时间',
  cancel: '取消',
  ok: '确定',
  'action.remove': '移除',
  'action.delete': '删除',
};

function createServerSchema(withManageButtons: boolean): TableSchemaProps {
  const schema: TableSchema = {
    type: 'object',
    title: 'i18n:mobileReleases.title',
    properties: {
      platform: {
        type: 'string',
        title: 'i18n:mobileReleases.field.platform',
        enum: ['ANDROID', 'IOS'],
        'x-order': 1,
        'x-ui': {'x-list-visible': 'true'},
      },
      versionName: {
        type: 'string',
        title: 'i18n:mobileReleases.field.versionName',
        'x-order': 2,
        'x-ui': {'x-list-visible': 'true'},
      },
      buildNumber: {
        type: 'integer',
        title: 'i18n:mobileReleases.field.buildNumber',
        'x-order': 3,
        'x-ui': {'x-list-visible': 'true'},
      },
      status: {
        type: 'string',
        title: 'i18n:mobileReleases.field.status',
        enum: ['DRAFT', 'PUBLISHED', 'DEPRECATED'],
        'x-order': 4,
        'x-ui': {'x-list-visible': 'true'},
      },
      forceUpdate: {
        type: 'boolean',
        title: 'i18n:mobileReleases.field.forceUpdate',
        'x-order': 5,
        'x-ui': {'x-list-visible': 'true'},
      },
      fileName: {
        type: 'string',
        title: 'i18n:mobileReleases.field.packageFile',
        'x-order': 10,
        'x-ui': {'x-list-visible': 'true'},
      },
      latest: {
        type: 'boolean',
        title: 'i18n:mobileReleases.badge.latest',
        'x-order': 13,
        'x-ui': {'x-list-visible': 'false'},
      },
      publishedAt: {
        type: 'string',
        format: 'date-time',
        title: 'i18n:mobileReleases.field.publishedAt',
        'x-order': 14,
        'x-ui': {'x-list-visible': 'true'},
      },
    },
    'x-query': {
      version: 1,
      fields: {
        platform: {operators: ['equals', 'in'], sortable: true, javaType: 'String'},
        versionName: {operators: ['equals', 'like'], sortable: true, javaType: 'String'},
        buildNumber: {operators: ['equals', 'than:greater', 'than:less'], sortable: true, javaType: 'Long'},
        status: {operators: ['equals', 'in'], sortable: true, javaType: 'String'},
        forceUpdate: {operators: ['equals'], sortable: true, javaType: 'boolean'},
        latest: {operators: ['equals'], sortable: true, javaType: 'boolean'},
        fileName: {operators: ['equals', 'like'], sortable: true, javaType: 'String'},
        publishedAt: {operators: ['between', 'than:greater'], sortable: true, javaType: 'Instant'},
      },
      relations: [],
      maxNodes: 20,
      maxDepth: 4,
      maxSort: 3,
      maxPageSize: 500,
    },
  };

  return {
    schema,
    buttons: withManageButtons
      ? [
          {
            key: 'add',
            title: 'i18n:table.button.create',
            icon: 'PlusCircleOutlined',
            sort: 0,
            argumentMinSize: 0,
            argumentMaxSize: 1,
          },
          {
            key: 'edit',
            title: 'i18n:table.button.edit',
            icon: 'EditOutlined',
            color: 'orange',
            sort: 1,
            argumentMinSize: 1,
            argumentMaxSize: 1,
          },
          {
            key: 'publish',
            title: 'i18n:mobileReleases.action.publish',
            icon: 'CheckCircleOutlined',
            color: 'green',
            sort: 2,
            argumentMinSize: 1,
            argumentMaxSize: 1,
          },
          {
            key: 'deprecate',
            title: 'i18n:mobileReleases.action.deprecate',
            icon: 'StopOutlined',
            color: 'orange',
            sort: 3,
            argumentMinSize: 1,
            argumentMaxSize: 1,
          },
          {
            key: 'delete',
            title: 'i18n:table.button.delete',
            icon: 'MinusCircleOutlined',
            color: 'danger',
            danger: true,
            sort: 4,
            argumentMinSize: 1,
            argumentMaxSize: 1,
          },
        ]
      : [],
  };
}

function createPage(rows: MobileReleaseView[]): Page<MobileReleaseView> {
  return {
    content: rows,
    page: {
      size: 50,
      number: 0,
      totalElements: rows.length,
      totalPages: rows.length > 0 ? 1 : 0,
    },
  };
}

function installTestI18n(): () => void {
  const previous = window.spI18n;
  const i18n: I18nLike = {
    locale: 'zh-CN',
    messages: TEST_MESSAGES,
    t: createTranslator(TEST_MESSAGES),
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

async function findModalByTitle(title: string | RegExp): Promise<HTMLElement> {
  let matched: HTMLElement | undefined;
  await waitFor(() => {
    matched = screen.queryAllByRole('dialog').find((dialog) => {
      const text = dialog.querySelector('.ant-modal-title')?.textContent ?? '';
      return typeof title === 'string' ? text.includes(title) : title.test(text);
    });
    expect(matched).toBeDefined();
  });
  return matched as HTMLElement;
}

async function findDrawerByTitle(title: string | RegExp): Promise<HTMLElement> {
  let matched: HTMLElement | undefined;
  await waitFor(() => {
    matched = screen.queryAllByRole('dialog').find((dialog) => {
      const text = dialog.querySelector('.ant-drawer-title')?.textContent ?? '';
      return typeof title === 'string' ? text.includes(title) : title.test(text);
    });
    expect(matched).toBeDefined();
  });
  return matched as HTMLElement;
}

describe('MobileReleases model', () => {
  it('computes UTC build numbers, formats sizes and sha256, checks lifecycle guards, and enriches table schema', () => {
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
    expect(mobileReleaseStatusTone(undefined)).toBe('neutral');

    expect(hasMobileReleaseArtifact(sampleAndroidLatest)).toBe(true);
    expect(hasMobileReleaseArtifact(sampleIosDraft)).toBe(true);
    expect(hasMobileReleaseArtifact(sampleDraftNoArtifact)).toBe(false);
    expect(hasMobileReleaseArtifact(null)).toBe(false);

    expect(canPublishMobileRelease(sampleAndroidLatest)).toBe(false);
    expect(canPublishMobileRelease(sampleIosDraft)).toBe(true);
    expect(canPublishMobileRelease(sampleDraftNoArtifact)).toBe(false);
    expect(canPublishMobileRelease(sampleDeprecated)).toBe(true);

    expect(canDeprecateMobileRelease(sampleAndroidLatest)).toBe(true);
    expect(canDeprecateMobileRelease(sampleIosDraft)).toBe(true);
    expect(canDeprecateMobileRelease(sampleDeprecated)).toBe(false);
    expect(canDeprecateMobileRelease(null)).toBe(false);

    const enriched = enrichMobileReleaseTableSchema(createServerSchema(true).schema, {
      android: 'Android',
      ios: 'iOS',
      draft: '草稿',
      published: '已发布',
      deprecated: '已下线',
    });
    expect(enriched.properties?.platform?.oneOf).toEqual([
      {const: 'ANDROID', title: 'Android'},
      {const: 'IOS', title: 'iOS'},
    ]);
    expect(enriched.properties?.platform?.enum).toBeUndefined();
    expect(enriched.properties?.status?.oneOf).toEqual([
      {const: 'DRAFT', title: '草稿'},
      {const: 'PUBLISHED', title: '已发布'},
      {const: 'DEPRECATED', title: '已下线'},
    ]);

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
    mockedGet.mockImplementation(async (url) => {
      if (url === '/common/system/mobile-releases/page/schema') {
        return createServerSchema(true);
      }
      if (url === '/common/system/mobile-releases/page') {
        return createPage([
          sampleAndroidLatest,
          sampleIosDraft,
          sampleDraftNoArtifact,
          sampleDeprecated,
        ]);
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

  it('renders standardized SimpleTable without legacy summary cards or filter clutter and enforces row action disable rules', async () => {
    renderView(<MobileReleasesPage />);

    expect(await screen.findByText('v2.1.0')).toBeInTheDocument();
    expect(screen.getByText('当前最新')).toBeInTheDocument();
    expect(screen.getByText('v2.2.0')).toBeInTheDocument();
    expect(screen.getByText('a1b2c3d4e5f6…')).toBeInTheDocument();

    // Legacy page title, LatestReleaseCards, Segmented filters, and Search bar are removed
    expect(screen.queryByText('Android 当前最新版本')).not.toBeInTheDocument();
    expect(screen.queryByText('iOS 当前最新版本')).not.toBeInTheDocument();
    expect(screen.queryByPlaceholderText(/搜索版本号/)).not.toBeInTheDocument();
    expect(document.querySelector('.ant-segmented')).toBeNull();

    // Row action disable rules strictly match status & artifact presence
    const publishedRow = screen.getByText('v2.1.0').closest('tr') as HTMLElement;
    expect(within(publishedRow).getByRole('button', {name: /发布上线/})).toBeDisabled();
    expect(within(publishedRow).getByRole('button', {name: /下线废弃/})).toBeEnabled();

    const draftWithUrlRow = screen.getByText('v2.2.0').closest('tr') as HTMLElement;
    expect(within(draftWithUrlRow).getByRole('button', {name: /发布上线/})).toBeEnabled();
    expect(within(draftWithUrlRow).getByRole('button', {name: /下线废弃/})).toBeEnabled();

    const draftNoArtifactRow = screen.getByText('v2.3.0-rc1').closest('tr') as HTMLElement;
    expect(within(draftNoArtifactRow).getByRole('button', {name: /发布上线/})).toBeDisabled();

    const deprecatedRow = screen.getByText('v1.9.0').closest('tr') as HTMLElement;
    expect(within(deprecatedRow).getByRole('button', {name: /下线废弃/})).toBeDisabled();
  });

  it('hides mutation actions when server schema returns no manage buttons (read-only viewer)', async () => {
    mockedGet.mockImplementation(async (url) => {
      if (url === '/common/system/mobile-releases/page/schema') {
        return createServerSchema(false);
      }
      if (url === '/common/system/mobile-releases/page') {
        return createPage([sampleAndroidLatest]);
      }
      return undefined;
    });

    renderView(<MobileReleasesPage />);
    expect(await screen.findByText('v2.1.0')).toBeInTheDocument();
    expect(screen.queryByRole('button', {name: /新\s*增/})).not.toBeInTheDocument();
    expect(screen.queryByRole('button', {name: /发布上线/})).not.toBeInTheDocument();
    expect(screen.queryByRole('button', {name: /下线废弃/})).not.toBeInTheDocument();
  });

  it('uploads an installer package via ResourceDrawer, handles errors/removal, and creates a new mobile release', async () => {
    const user = userEvent.setup();
    renderView(<MobileReleasesPage />);
    await screen.findByText('v2.2.0');

    await user.click(screen.getByRole('button', {name: /新\s*增/}));
    const drawer = await findDrawerByTitle('新建移动端版本');

    // Failed upload does not attach a package
    const fileInput = drawer.querySelector('input[type="file"]') as HTMLInputElement;
    expect(fileInput).not.toBeNull();
    mockedRequest.mockRejectedValueOnce(new Error('File too large'));
    await user.upload(
      fileInput,
      new File(['PK'], 'broken.apk', {type: 'application/vnd.android.package-archive'}),
    );
    await waitFor(() => {
      expect(mockedRequest).toHaveBeenCalledWith(
        '/common/system/mobile-releases/upload-package',
        expect.objectContaining({method: 'POST'}),
      );
    });

    // Successful upload -> remove -> re-upload and save
    mockedRequest.mockResolvedValueOnce({
      storageObjectId: 'obj-temp',
      fileName: 'temp.apk',
      fileSize: 1024,
      sha256: 'abc123',
    });
    await user.upload(
      drawer.querySelector('input[type="file"]') as HTMLInputElement,
      new File(['PK2'], 'temp.apk', {type: 'application/vnd.android.package-archive'}),
    );
    expect(await within(drawer).findByText('temp.apk')).toBeInTheDocument();
    await user.click(within(drawer).getByRole('button', {name: /移\s*除/}));
    expect(within(drawer).queryByText('temp.apk')).not.toBeInTheDocument();

    mockedRequest.mockResolvedValueOnce({
      storageObjectId: 'obj-apk-new',
      fileName: 'app-release-2.3.0.apk',
      fileSize: 18 * 1024 * 1024,
      sha256: 'deadbeef0123456789abcdef0123456789abcdef0123456789abcdef01234567',
      contentType: 'application/vnd.android.package-archive',
    });
    await user.upload(
      drawer.querySelector('input[type="file"]') as HTMLInputElement,
      new File(['PK-binary-data'], 'app-release-2.3.0.apk', {
        type: 'application/vnd.android.package-archive',
      }),
    );
    expect(await within(drawer).findByText('app-release-2.3.0.apk')).toBeInTheDocument();

    const versionInput = await within(drawer).findByLabelText(/版本号/, {}, {timeout: 5000});
    fireEvent.change(versionInput, {target: {value: '2.3.0'}});

    await user.click(within(drawer).getByRole('button', {name: /确\s*定/}));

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
        expect.objectContaining({notifyOnError: false}),
      );
    });
  }, 20_000);

  it('publishes draft, deprecates published, edits in ResourceDrawer, and deletes via confirmation Modal', async () => {
    const user = userEvent.setup();
    renderView(<MobileReleasesPage />);
    await screen.findByText('v2.2.0');

    // Publish draft iOS release
    const draftRow = screen.getByText('v2.2.0').closest('tr') as HTMLElement;
    await user.click(within(draftRow).getByRole('button', {name: /发布上线/}));
    const publishDialog = await findModalByTitle('发布上线');
    await user.click(within(publishDialog).getByRole('button', {name: /发布上线/}));
    await waitFor(() => {
      expect(mockedPost).toHaveBeenCalledWith(
        '/common/system/mobile-releases/rel-2/publish',
        {},
        expect.objectContaining({notifyOnError: false}),
      );
    });

    // Deprecate published Android release
    const publishedRow = screen.getByText('simplepoint-2.1.0.apk').closest('tr') as HTMLElement;
    await user.click(within(publishedRow).getByRole('button', {name: /下线废弃/}));
    const deprecateDialog = await findModalByTitle('下线废弃');
    await user.click(within(deprecateDialog).getByRole('button', {name: /下线废弃/}));
    await waitFor(() => {
      expect(mockedPost).toHaveBeenCalledWith(
        '/common/system/mobile-releases/rel-1/deprecate',
        {},
        expect.objectContaining({notifyOnError: false}),
      );
    });

    // Edit release in ResourceDrawer
    await user.click(within(draftRow).getByRole('button', {name: /编\s*辑/}));
    const editDrawer = await findDrawerByTitle('编辑移动端版本');
    const versionInput = await within(editDrawer).findByLabelText(/版本号/, {}, {timeout: 5000});
    fireEvent.change(versionInput, {target: {value: '2.2.1'}});
    await user.click(within(editDrawer).getByRole('button', {name: /确\s*定/}));
    await waitFor(() => {
      expect(mockedPut).toHaveBeenCalledWith(
        '/common/system/mobile-releases/rel-2',
        expect.objectContaining({versionName: '2.2.1'}),
        expect.objectContaining({notifyOnError: false}),
      );
    });

    // Delete release via confirmation Modal
    await user.click(within(draftRow).getByRole('button', {name: /删\s*除/}));
    const deleteDialog = await findModalByTitle('确认删除');
    await user.click(within(deleteDialog).getByRole('button', {name: /删\s*除/}));
    await waitFor(() => {
      expect(mockedRequest).toHaveBeenCalledWith(
        '/common/system/mobile-releases/rel-2',
        expect.objectContaining({method: 'DELETE', notifyOnError: false}),
      );
    });
  }, 20_000);
});
