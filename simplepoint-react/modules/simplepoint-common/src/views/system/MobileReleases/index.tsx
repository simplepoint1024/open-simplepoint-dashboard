import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {request, resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {get, post, put, useData} from '@simplepoint/shared/api/methods';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {CloudUploadOutlined, InboxOutlined, MobileOutlined} from '@simplepoint/shared/types/icon';
import {DEFAULT_TABLE_PAGE_SIZE} from '@simplepoint/shared/types/pagination';
import {
  Alert,
  App,
  Card,
  Col,
  Descriptions,
  Input,
  Modal,
  Row,
  Segmented,
  Space,
  Tag,
  Tooltip,
  Typography,
  Upload,
} from 'antd';
import {useCallback, useEffect, useMemo, useRef, useState} from 'react';
import api from '../../../api';
import {
  buildMobileReleaseSchema,
  defaultMobileReleaseFormValues,
  formatFileSize,
  mobileReleaseStatusTone,
  shortSha256,
  toMobileReleaseFormValues,
  toMobileReleaseUpsertPayload,
  toUploadedPackageMeta,
  type MobileLatestReleasesView,
  type MobileReleaseFormValues,
  type MobileReleasePageView,
  type MobileReleasePlatform,
  type MobileReleaseStatus,
  type MobileReleaseUploadResult,
  type MobileReleaseView,
  type UploadedPackageMeta,
} from './model';

const baseConfig = api['system.mobile-releases'];

type LifecycleConfirmation = {
  action: 'publish' | 'deprecate' | 'delete';
  row: MobileReleaseView;
};

const FORM_UI_SCHEMA = {
  platform: {'ui:widget': 'SelectWidget'},
  forceUpdate: {'ui:widget': 'Switch'},
  publishNow: {'ui:widget': 'Switch'},
  releaseNotes: {'ui:widget': 'textarea', 'ui:options': {rows: 4}},
  versionName: {'ui:placeholder': '1.0.0'},
  downloadUrl: {'ui:placeholder': 'https://apps.apple.com/...'},
};

type LatestReleaseCardProps = {
  title: string;
  release: MobileReleaseView | null;
  locale: string;
  labels: {
    nonePublished: string;
    latest: string;
    forceUpdate: string;
    buildNumber: string;
    publishedAt: string;
    packageFile: string;
    releaseNotes: string;
  };
};

function LatestReleaseCard({title, release, locale, labels}: LatestReleaseCardProps) {
  return (
    <Card
      size="small"
      title={title}
      extra={
        release ? (
          <Space size={4}>
            <Tag color="green">{labels.latest}</Tag>
            {release.forceUpdate ? <Tag color="red">{labels.forceUpdate}</Tag> : null}
          </Space>
        ) : null
      }
      style={{height: '100%'}}
    >
      {release ? (
        <Space orientation="vertical" size={6} style={{width: '100%'}}>
          <Space wrap size={8}>
            <Typography.Title level={5} style={{margin: 0}}>
              {`v${release.versionName}`}
            </Typography.Title>
            <Tag color="blue">{`${labels.buildNumber} ${release.buildNumber}`}</Tag>
          </Space>
          <Descriptions size="small" column={2}>
            <Descriptions.Item label={labels.publishedAt}>
              {release.publishedAt ? formatDateTime(release.publishedAt, locale) : '—'}
            </Descriptions.Item>
            <Descriptions.Item label={labels.packageFile}>
              {release.fileName
                ? `${release.fileName} (${formatFileSize(release.fileSize)})`
                : release.downloadUrl || '—'}
            </Descriptions.Item>
          </Descriptions>
          {release.releaseNotes ? (
            <Typography.Paragraph
              type="secondary"
              ellipsis={{rows: 2, tooltip: release.releaseNotes}}
              style={{marginBottom: 0}}
            >
              {release.releaseNotes}
            </Typography.Paragraph>
          ) : null}
        </Space>
      ) : (
        <Typography.Text type="secondary">{labels.nonePublished}</Typography.Text>
      )}
    </Card>
  );
}

function MobileReleasesView() {
  const {t, ensure, locale} = useI18n();
  const {message} = App.useApp();

  useEffect(() => {
    void ensure([...baseConfig.i18nNamespaces]);
  }, [ensure, locale]);

  const [platformFilter, setPlatformFilter] = useState<'ALL' | MobileReleasePlatform>('ALL');
  const [statusFilter, setStatusFilter] = useState<'ALL' | MobileReleaseStatus>('ALL');
  const [searchInput, setSearchInput] = useState('');
  const [keyword, setKeyword] = useState('');
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(DEFAULT_TABLE_PAGE_SIZE);

  const latestQuery = useData(
    [baseConfig.baseUrl, 'latest'],
    ({signal}) => get<MobileLatestReleasesView>(`${baseConfig.baseUrl}/latest`, undefined, {signal}),
    {retry: false},
  );

  const listQuery = useData(
    [baseConfig.baseUrl, 'list', platformFilter, statusFilter, keyword, page, size],
    ({signal}) =>
      get<MobileReleasePageView>(
        baseConfig.baseUrl,
        {
          ...(platformFilter === 'ALL' ? {} : {platform: platformFilter}),
          ...(statusFilter === 'ALL' ? {} : {status: statusFilter}),
          ...(keyword ? {keyword} : {}),
          page,
          size,
        },
        {signal},
      ),
    {retry: false},
  );

  const [editorOpen, setEditorOpen] = useState(false);
  const [editing, setEditing] = useState<MobileReleaseView | null>(null);
  const [formData, setFormData] = useState<MobileReleaseFormValues>(() => defaultMobileReleaseFormValues());
  const [uploadedPkg, setUploadedPkg] = useState<UploadedPackageMeta | null>(null);
  const [uploading, setUploading] = useState(false);
  const [saving, setSaving] = useState(false);
  const formRef = useRef<SFormHandle>(null);

  const [confirming, setConfirming] = useState<LifecycleConfirmation | null>(null);
  const [confirmBusy, setConfirmBusy] = useState(false);

  const refreshAll = useCallback(() => {
    void listQuery.refetch();
    void latestQuery.refetch();
  }, [latestQuery, listQuery]);

  const platformLabel = useCallback(
    (platform: MobileReleasePlatform) =>
      platform === 'ANDROID'
        ? t('mobileReleases.platform.ANDROID', 'Android')
        : t('mobileReleases.platform.IOS', 'iOS'),
    [t],
  );

  const statusLabel = useCallback(
    (status: MobileReleaseStatus) => {
      switch (status) {
        case 'DRAFT':
          return t('mobileReleases.status.DRAFT', '草稿');
        case 'PUBLISHED':
          return t('mobileReleases.status.PUBLISHED', '已发布');
        case 'DEPRECATED':
          return t('mobileReleases.status.DEPRECATED', '已下线');
      }
    },
    [t],
  );

  const openCreate = useCallback(() => {
    setEditing(null);
    setFormData(defaultMobileReleaseFormValues(new Date()));
    setUploadedPkg(null);
    setEditorOpen(true);
  }, []);

  const openEdit = useCallback((row: MobileReleaseView) => {
    setEditing(row);
    setFormData(toMobileReleaseFormValues(row));
    setUploadedPkg(toUploadedPackageMeta(row));
    setEditorOpen(true);
  }, []);

  const closeEditor = useCallback(() => {
    if (saving || uploading) return;
    setEditorOpen(false);
    setEditing(null);
    setUploadedPkg(null);
  }, [saving, uploading]);

  const handleUploadPackage = useCallback(
    async (file: File) => {
      setUploading(true);
      try {
        const body = new FormData();
        body.append('file', file);
        const result = await request<MobileReleaseUploadResult>(`${baseConfig.baseUrl}/upload-package`, {
          method: 'POST',
          body,
        });
        if (!result?.storageObjectId) {
          throw new Error(t('mobileReleases.uploadFailed', '安装包上传失败'));
        }
        setUploadedPkg({
          storageObjectId: result.storageObjectId,
          fileName: result.fileName || file.name,
          fileSize: result.fileSize ?? file.size,
          sha256: result.sha256,
        });
        message.success(
          t('mobileReleases.uploadSuccess', '安装包上传成功：{fileName}', {
            fileName: result.fileName || file.name,
          }),
        );
      } catch (reason) {
        message.error(resolveApiErrorMessage(reason, t('mobileReleases.uploadFailed', '安装包上传失败')));
      } finally {
        setUploading(false);
      }
    },
    [message, t],
  );

  const handleSave = useCallback(
    async (values: MobileReleaseFormValues) => {
      if (saving || uploading) return;
      setSaving(true);
      try {
        const payload = toMobileReleaseUpsertPayload(values, uploadedPkg);
        if (editing) {
          await put<MobileReleaseView>(`${baseConfig.baseUrl}/${encodeURIComponent(editing.id)}`, payload);
        } else {
          await post<MobileReleaseView>(baseConfig.baseUrl, payload);
        }
        message.success(t('mobileReleases.saved', '移动端版本已保存'));
        setEditorOpen(false);
        setEditing(null);
        setUploadedPkg(null);
        refreshAll();
      } catch (reason) {
        message.error(resolveApiErrorMessage(reason, t('error.operationFailed', '操作失败，请重试')));
      } finally {
        setSaving(false);
      }
    },
    [editing, message, refreshAll, saving, t, uploadedPkg, uploading],
  );

  const handleConfirmAction = useCallback(async () => {
    if (!confirming || confirmBusy) return;
    setConfirmBusy(true);
    try {
      const encodedId = encodeURIComponent(confirming.row.id);
      if (confirming.action === 'publish') {
        await post<MobileReleaseView>(`${baseConfig.baseUrl}/${encodedId}/publish`, {});
        message.success(t('mobileReleases.published', '移动端版本已发布上线'));
      } else if (confirming.action === 'deprecate') {
        await post<MobileReleaseView>(`${baseConfig.baseUrl}/${encodedId}/deprecate`, {});
        message.success(t('mobileReleases.deprecated', '移动端版本已下线'));
      } else {
        await request<void>(`${baseConfig.baseUrl}/${encodedId}`, {method: 'DELETE'});
        message.success(t('mobileReleases.deleted', '移动端版本已删除'));
      }
      setConfirming(null);
      refreshAll();
    } catch (reason) {
      message.error(resolveApiErrorMessage(reason, t('error.operationFailed', '操作失败，请重试')));
    } finally {
      setConfirmBusy(false);
    }
  }, [confirmBusy, confirming, message, refreshAll, t]);

  const formSchema = useMemo(
    () =>
      buildMobileReleaseSchema(
        {
          platform: t('mobileReleases.field.platform', '目标平台'),
          android: t('mobileReleases.platform.ANDROID', 'Android'),
          ios: t('mobileReleases.platform.IOS', 'iOS'),
          versionName: t('mobileReleases.field.versionName', '版本号'),
          buildNumber: t('mobileReleases.field.buildNumber', '构建号'),
          forceUpdate: t('mobileReleases.field.forceUpdate', '强制更新'),
          minSupportedBuildNumber: t('mobileReleases.field.minSupportedBuildNumber', '最低兼容构建号'),
          downloadUrl: t('mobileReleases.field.downloadUrl', '外部下载 / 商店地址'),
          releaseNotes: t('mobileReleases.field.releaseNotes', '更新说明'),
          publishNow: t('mobileReleases.field.publishNow', '保存后立即发布'),
        },
        editing?.status === 'PUBLISHED',
      ),
    [editing?.status, t],
  );

  const columns = useMemo<ColumnsType<MobileReleaseView>>(
    () => [
      {
        title: t('mobileReleases.field.platform', '目标平台'),
        dataIndex: 'platform',
        key: 'platform',
        width: 110,
        render: (platform: MobileReleasePlatform) => (
          <Tag color={platform === 'ANDROID' ? 'green' : 'blue'}>{platformLabel(platform)}</Tag>
        ),
      },
      {
        title: t('mobileReleases.field.versionName', '版本号'),
        dataIndex: 'versionName',
        key: 'versionName',
        width: 190,
        render: (versionName: string, row: MobileReleaseView) => (
          <Space size={6} wrap>
            <Typography.Text strong>{`v${versionName}`}</Typography.Text>
            {row.latest ? <Tag color="green">{t('mobileReleases.badge.latest', '当前最新')}</Tag> : null}
          </Space>
        ),
      },
      {
        title: t('mobileReleases.field.buildNumber', '构建号'),
        dataIndex: 'buildNumber',
        key: 'buildNumber',
        width: 140,
        render: (buildNumber: number) => <Typography.Text code>{buildNumber}</Typography.Text>,
      },
      {
        title: t('mobileReleases.field.status', '发布状态'),
        dataIndex: 'status',
        key: 'status',
        width: 110,
        render: (status: MobileReleaseStatus) => (
          <StatusTag label={statusLabel(status)} tone={mobileReleaseStatusTone(status)} />
        ),
      },
      {
        title: t('mobileReleases.field.forceUpdate', '强制更新'),
        dataIndex: 'forceUpdate',
        key: 'forceUpdate',
        width: 170,
        render: (forceUpdate: boolean, row: MobileReleaseView) => (
          <Space size={4} wrap>
            {forceUpdate ? <Tag color="red">{t('mobileReleases.badge.forceUpdate', '强制更新')}</Tag> : null}
            {row.minSupportedBuildNumber != null ? (
              <Tag>{`≥ ${row.minSupportedBuildNumber}`}</Tag>
            ) : null}
            {!forceUpdate && row.minSupportedBuildNumber == null ? (
              <Typography.Text type="secondary">—</Typography.Text>
            ) : null}
          </Space>
        ),
      },
      {
        title: t('mobileReleases.field.packageFile', '托管安装包'),
        dataIndex: 'fileName',
        key: 'packageFile',
        width: 260,
        render: (_value: string | null | undefined, row: MobileReleaseView) => {
          if (row.fileName) {
            return (
              <div>
                <Typography.Text ellipsis={{tooltip: row.fileName}} style={{maxWidth: 240}}>
                  {row.fileName}
                </Typography.Text>
                <div>
                  <Space size={8}>
                    <Typography.Text type="secondary" style={{fontSize: 12}}>
                      {formatFileSize(row.fileSize)}
                    </Typography.Text>
                    {row.sha256 ? (
                      <Tooltip title={row.sha256}>
                        <Typography.Text code style={{fontSize: 11}}>
                          {shortSha256(row.sha256)}
                        </Typography.Text>
                      </Tooltip>
                    ) : null}
                  </Space>
                </div>
              </div>
            );
          }
          if (row.downloadUrl) {
            return (
              <Typography.Text ellipsis={{tooltip: row.downloadUrl}} style={{maxWidth: 240}}>
                {row.downloadUrl}
              </Typography.Text>
            );
          }
          return <Typography.Text type="secondary">—</Typography.Text>;
        },
      },
      {
        title: t('mobileReleases.field.publishedAt', '发布时间'),
        dataIndex: 'publishedAt',
        key: 'publishedAt',
        width: 175,
        render: (value?: string | null) => (value ? formatDateTime(value, locale) : '—'),
      },
      {
        title: t('table.actions', '操作'),
        key: 'actions',
        width: 270,
        fixed: 'right',
        render: (_value: unknown, row: MobileReleaseView) => (
          <TableActions<MobileReleaseView>
            appearance="row"
            selectedKeys={[row.id]}
            selectedRows={[row]}
            isButtonVisible={button => {
              if (button.key === 'publish') return row.status !== 'PUBLISHED';
              if (button.key === 'deprecate') return row.status === 'PUBLISHED';
              return true;
            }}
            buttons={[
              {
                key: 'edit',
                sort: 1,
                icon: 'EditOutlined',
                text: t('mobileReleases.action.edit', '编辑'),
              },
              {
                key: 'publish',
                sort: 2,
                icon: 'CloudUploadOutlined',
                text: t('mobileReleases.action.publish', '发布上线'),
              },
              {
                key: 'deprecate',
                sort: 3,
                icon: 'StopOutlined',
                text: t('mobileReleases.action.deprecate', '下线废弃'),
              },
              {
                key: 'delete',
                sort: 4,
                icon: 'DeleteOutlined',
                text: t('mobileReleases.action.delete', '删除'),
                danger: true,
              },
            ]}
            onButtonEvents={{
              edit: () => openEdit(row),
              publish: () => setConfirming({action: 'publish', row}),
              deprecate: () => setConfirming({action: 'deprecate', row}),
              delete: () => setConfirming({action: 'delete', row}),
            }}
          />
        ),
      },
    ],
    [locale, openEdit, platformLabel, statusLabel, t],
  );

  const summaryLabels = useMemo(
    () => ({
      nonePublished: t('mobileReleases.summary.nonePublished', '暂未发布版本'),
      latest: t('mobileReleases.badge.latest', '当前最新'),
      forceUpdate: t('mobileReleases.badge.forceUpdate', '强制更新'),
      buildNumber: t('mobileReleases.field.buildNumber', '构建号'),
      publishedAt: t('mobileReleases.field.publishedAt', '发布时间'),
      packageFile: t('mobileReleases.field.packageFile', '托管安装包'),
      releaseNotes: t('mobileReleases.field.releaseNotes', '更新说明'),
    }),
    [t],
  );

  return (
    <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column', gap: 12}}>
      <div>
        <Typography.Title level={4} style={{margin: 0}}>
          <Space size={8}>
            <MobileOutlined />
            <span>{t('mobileReleases.title', '移动端发版')}</span>
          </Space>
        </Typography.Title>
        <Typography.Text type="secondary">
          {t(
            'mobileReleases.subtitle',
            '维护 Android 与 iOS 移动客户端安装包与发布生命周期，系统默认按最高构建号（Build Number）判定各平台最新版本。',
          )}
        </Typography.Text>
      </div>

      <Row gutter={[16, 12]}>
        <Col xs={24} md={12}>
          <LatestReleaseCard
            title={t('mobileReleases.summary.androidLatest', 'Android 当前最新版本')}
            release={latestQuery.data?.android ?? null}
            locale={locale}
            labels={summaryLabels}
          />
        </Col>
        <Col xs={24} md={12}>
          <LatestReleaseCard
            title={t('mobileReleases.summary.iosLatest', 'iOS 当前最新版本')}
            release={latestQuery.data?.ios ?? null}
            locale={locale}
            labels={summaryLabels}
          />
        </Col>
      </Row>

      <Space wrap style={{justifyContent: 'space-between', width: '100%'}}>
        <Space wrap>
          <Segmented
            value={platformFilter}
            onChange={value => {
              setPlatformFilter(value as 'ALL' | MobileReleasePlatform);
              setPage(0);
            }}
            options={[
              {value: 'ALL', label: t('mobileReleases.platform.all', '全部平台')},
              {value: 'ANDROID', label: t('mobileReleases.platform.ANDROID', 'Android')},
              {value: 'IOS', label: t('mobileReleases.platform.IOS', 'iOS')},
            ]}
          />
          <Segmented
            value={statusFilter}
            onChange={value => {
              setStatusFilter(value as 'ALL' | MobileReleaseStatus);
              setPage(0);
            }}
            options={[
              {value: 'ALL', label: t('mobileReleases.status.all', '全部状态')},
              {value: 'DRAFT', label: t('mobileReleases.status.DRAFT', '草稿')},
              {value: 'PUBLISHED', label: t('mobileReleases.status.PUBLISHED', '已发布')},
              {value: 'DEPRECATED', label: t('mobileReleases.status.DEPRECATED', '已下线')},
            ]}
          />
          <Input.Search
            allowClear
            value={searchInput}
            placeholder={t('mobileReleases.searchPlaceholder', '搜索版本号、构建号或更新说明')}
            style={{width: 260}}
            onChange={event => {
              const next = event.target.value;
              setSearchInput(next);
              if (!next) {
                setKeyword('');
                setPage(0);
              }
            }}
            onSearch={value => {
              setKeyword(value.trim());
              setPage(0);
            }}
          />
        </Space>
        <TableActions
          appearance="toolbar"
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'create',
              sort: 1,
              type: 'primary',
              icon: 'RocketOutlined',
              text: t('mobileReleases.action.create', '发布新版本'),
              onClick: openCreate,
            },
            {
              key: 'refresh',
              sort: 2,
              icon: 'ReloadOutlined',
              text: t('common.refresh', '刷新'),
              loading: listQuery.isFetching || latestQuery.isFetching,
              onClick: refreshAll,
            },
          ]}
        />
      </Space>

      {listQuery.error ? (
        <Alert
          type="error"
          showIcon
          title={resolveApiErrorMessage(listQuery.error, t('table.loadFail', '加载失败'))}
        />
      ) : null}

      <div style={{flex: 1, minHeight: 0}}>
        <DataTable<MobileReleaseView>
          rowKey="id"
          fitContainer
          defaultOrder="provided"
          selectable={false}
          storageKey="system.mobile-releases"
          columns={columns}
          dataSource={listQuery.data?.content ?? []}
          loading={listQuery.isFetching}
          pagination={{
            current: page + 1,
            pageSize: size,
            total: listQuery.data?.totalElements ?? 0,
            showSizeChanger: true,
            onChange: (nextPage, nextSize) => {
              setPage(nextPage - 1);
              setSize(nextSize);
            },
          }}
          scroll={{x: 1420}}
        />
      </div>

      <Modal
        open={editorOpen}
        title={
          editing
            ? t('mobileReleases.modal.editTitle', '编辑移动端版本')
            : t('mobileReleases.modal.createTitle', '新建移动端版本')
        }
        width={720}
        destroyOnHidden
        mask={{closable: false}}
        closable={!saving && !uploading}
        keyboard={!saving && !uploading}
        onCancel={closeEditor}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'cancel',
                sort: 1,
                text: t('cancel', '取消'),
                disabled: saving || uploading,
                onClick: closeEditor,
              },
              {
                key: 'save',
                sort: 2,
                type: 'primary',
                icon: 'SaveOutlined',
                text: t('ok', '确定'),
                loading: saving,
                disabled: uploading,
                onClick: () => {
                  formRef.current?.submit();
                },
              },
            ]}
          />
        }
      >
        {editorOpen ? (
          <Space orientation="vertical" size={14} style={{width: '100%'}}>
            <Upload.Dragger
              accept=".apk,.aab,.ipa"
              showUploadList={false}
              disabled={saving || uploading}
              beforeUpload={file => {
                void handleUploadPackage(file as File);
                return Upload.LIST_IGNORE;
              }}
            >
              <p className="ant-upload-drag-icon">
                {uploading ? <CloudUploadOutlined /> : <InboxOutlined />}
              </p>
              <p className="ant-upload-text">
                {t('mobileReleases.action.upload', '上传安装包（.apk/.aab/.ipa）')}
              </p>
              <p className="ant-upload-hint">
                {t(
                  'mobileReleases.uploadHint',
                  '支持上传 APK/AAB/IPA 安装包（最大 64 MiB）并自动计算 SHA-256，或填写外部下载 / App Store 地址。',
                )}
              </p>
            </Upload.Dragger>

            {uploadedPkg ? (
              <Card
                size="small"
                title={t('mobileReleases.field.packageFile', '托管安装包')}
                extra={
                  <TableActions
                    selectedKeys={[]}
                    selectedRows={[]}
                    buttons={[
                      {
                        key: 'removePkg',
                        sort: 1,
                        danger: true,
                        icon: 'DeleteOutlined',
                        text: t('action.remove', '移除'),
                        disabled: saving || uploading,
                        onClick: () => setUploadedPkg(null),
                      },
                    ]}
                  />
                }
              >
                <Descriptions size="small" column={2}>
                  <Descriptions.Item label={t('mobileReleases.field.packageFile', '托管安装包')}>
                    {uploadedPkg.fileName}
                  </Descriptions.Item>
                  <Descriptions.Item label={t('mobileReleases.field.fileSize', '包体积')}>
                    {formatFileSize(uploadedPkg.fileSize)}
                  </Descriptions.Item>
                  {uploadedPkg.sha256 ? (
                    <Descriptions.Item label={t('mobileReleases.field.sha256', 'SHA-256 校验值')} span={2}>
                      <Typography.Text code copyable>
                        {uploadedPkg.sha256}
                      </Typography.Text>
                    </Descriptions.Item>
                  ) : null}
                </Descriptions>
              </Card>
            ) : null}

            <SForm
              key={editing?.id ?? 'new-mobile-release'}
              ref={formRef}
              hideSubmit
              i18nNamespaces={['mobile-releases', 'common']}
              schema={formSchema}
              uiSchema={FORM_UI_SCHEMA}
              formData={formData}
              disabled={saving || uploading}
              onChange={event => {
                setFormData((event.formData ?? defaultMobileReleaseFormValues()) as MobileReleaseFormValues);
              }}
              onSubmit={event => {
                void handleSave(event.formData as MobileReleaseFormValues);
              }}
            />
          </Space>
        ) : null}
      </Modal>

      <Modal
        open={Boolean(confirming)}
        title={
          confirming?.action === 'publish'
            ? t('mobileReleases.action.publish', '发布上线')
            : confirming?.action === 'deprecate'
              ? t('mobileReleases.action.deprecate', '下线废弃')
              : t('table.confirmDeleteTitle', '确认删除')
        }
        destroyOnHidden
        mask={{closable: false}}
        closable={!confirmBusy}
        keyboard={!confirmBusy}
        onCancel={() => {
          if (!confirmBusy) setConfirming(null);
        }}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'cancel',
                sort: 1,
                text: t('cancel', '取消'),
                disabled: confirmBusy,
                onClick: () => setConfirming(null),
              },
              {
                key: 'confirm',
                sort: 2,
                type: 'primary',
                danger: confirming?.action === 'delete' || confirming?.action === 'deprecate',
                text:
                  confirming?.action === 'publish'
                    ? t('mobileReleases.action.publish', '发布上线')
                    : confirming?.action === 'deprecate'
                      ? t('mobileReleases.action.deprecate', '下线废弃')
                      : t('mobileReleases.action.delete', '删除'),
                loading: confirmBusy,
                onClick: () => {
                  void handleConfirmAction();
                },
              },
            ]}
          />
        }
      >
        {confirming ? (
          <Typography.Paragraph style={{marginBottom: 0}}>
            {confirming.action === 'publish'
              ? t('mobileReleases.confirmPublish', '确认发布 {platform} v{version}（Build {build}）吗？', {
                  platform: platformLabel(confirming.row.platform),
                  version: confirming.row.versionName,
                  build: confirming.row.buildNumber,
                })
              : confirming.action === 'deprecate'
                ? t(
                    'mobileReleases.confirmDeprecate',
                    '确认下线 {platform} v{version}（Build {build}）吗？下线后客户端将不再匹配此版本。',
                    {
                      platform: platformLabel(confirming.row.platform),
                      version: confirming.row.versionName,
                      build: confirming.row.buildNumber,
                    },
                  )
                : t('mobileReleases.confirmDelete', '确认删除 {platform} v{version}（Build {build}）吗？', {
                    platform: platformLabel(confirming.row.platform),
                    version: confirming.row.versionName,
                    build: confirming.row.buildNumber,
                  })}
          </Typography.Paragraph>
        ) : null}
      </Modal>
    </div>
  );
}

export default function MobileReleasesPage() {
  return <MobileReleasesView key={JSON.stringify(useQueryScope())} />;
}
