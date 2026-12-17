import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import SimpleTable from '@simplepoint/components/SimpleTable';
import {hasRecordIdentity} from '@simplepoint/components/SimpleTable/recordIdentity';
import StatusTag from '@simplepoint/components/StatusTag';
import type {TableButtonProps} from '@simplepoint/components/Table';
import TableActions from '@simplepoint/components/Table/Actions';
import {request, resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {post, put} from '@simplepoint/shared/api/methods';
import {scopedQueryKey} from '@simplepoint/shared/api/queryScope';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {useSchema, type TableSchema} from '@simplepoint/shared/hooks/useSchema';
import {usePageRetention, usePageSelected} from '@simplepoint/shared/page/hooks';
import {CloudUploadOutlined, InboxOutlined} from '@simplepoint/shared/types/icon';
import {useQueryClient} from '@tanstack/react-query';
import {App, Card, Descriptions, Modal, Space, Tag, Tooltip, Typography, Upload} from 'antd';
import {useCallback, useEffect, useMemo, useRef, useState, type Key} from 'react';
import api from '../../../api';
import {
  buildMobileReleaseSchema,
  canDeprecateMobileRelease,
  canPublishMobileRelease,
  defaultMobileReleaseFormValues,
  enrichMobileReleaseTableSchema,
  formatFileSize,
  mobileReleaseStatusTone,
  shortSha256,
  toMobileReleaseFormValues,
  toMobileReleaseUpsertPayload,
  toUploadedPackageMeta,
  type MobileReleaseFormValues,
  type MobileReleasePlatform,
  type MobileReleaseStatus,
  type MobileReleaseUploadResult,
  type MobileReleaseView,
  type UploadedPackageMeta,
} from './model';

const baseConfig = api['system.mobile-releases'];
const mutationBaseUrl = baseConfig.baseUrl;
const tableBaseUrl = `${baseConfig.baseUrl}/page`;

type LifecycleAction = 'publish' | 'deprecate' | 'delete';
type ActiveAction = 'upload' | 'save' | 'confirm' | null;

type LifecycleConfirmation = {
  action: LifecycleAction;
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

function MobileReleasesSession() {
  const queryScope = useQueryScope();
  const queryClient = useQueryClient();
  const selected = usePageSelected();
  const operation = useOperationScope(mutationBaseUrl);
  const {t, ensure, locale} = useI18n();
  const {message} = App.useApp();
  const permissions = useSchema(tableBaseUrl, {staleTime: 30_000, retry: false});

  useEffect(() => {
    void ensure([...baseConfig.i18nNamespaces]);
  }, [ensure, locale]);

  const [editorOpen, setEditorOpen] = useState(false);
  const [editing, setEditing] = useState<MobileReleaseView | null>(null);
  const [formData, setFormData] = useState<MobileReleaseFormValues>(() => defaultMobileReleaseFormValues());
  const [uploadedPkg, setUploadedPkg] = useState<UploadedPackageMeta | null>(null);
  const [activeAction, setActiveAction] = useState<ActiveAction>(null);
  const [confirming, setConfirming] = useState<LifecycleConfirmation | null>(null);
  const formRef = useRef<SFormHandle>(null);
  const editorOpenRef = useRef(false);
  editorOpenRef.current = editorOpen;
  const confirmingRef = useRef<LifecycleConfirmation | null>(null);
  confirmingRef.current = confirming;

  const uploading = activeAction === 'upload' && operation.busy;
  const saving = activeAction === 'save' && operation.busy;
  const confirmBusy = activeAction === 'confirm' && operation.busy;
  const blocked = editorOpen || Boolean(confirming) || operation.busy;
  usePageRetention(!blocked, blocked);

  const hasButtonPermission = useCallback(
    (key: string) =>
      !permissions.error && Boolean(permissions.data?.buttons?.some((button) => button.key === key)),
    [permissions.data, permissions.error],
  );

  const invalidateReleases = useCallback(async () => {
    await queryClient.invalidateQueries({
      queryKey: scopedQueryKey(queryScope, [tableBaseUrl, baseConfig.name]),
    });
  }, [queryClient, queryScope]);

  const handleReadAccessDenied = useCallback(() => {
    setEditorOpen(false);
    setEditing(null);
    setUploadedPkg(null);
    setConfirming(null);
    setActiveAction(null);
  }, []);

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
    if (
      !operation.current() ||
      !operation.isSelected() ||
      operation.isBusy() ||
      editorOpenRef.current ||
      confirmingRef.current ||
      !hasButtonPermission('add')
    ) {
      return;
    }
    setEditing(null);
    setFormData(defaultMobileReleaseFormValues(new Date()));
    setUploadedPkg(null);
    setEditorOpen(true);
  }, [hasButtonPermission, operation.current, operation.isBusy, operation.isSelected]);

  const openEdit = useCallback(
    (row: MobileReleaseView) => {
      if (
        !operation.current() ||
        !operation.isSelected() ||
        operation.isBusy() ||
        editorOpenRef.current ||
        confirmingRef.current ||
        !hasButtonPermission('edit') ||
        !hasRecordIdentity(row)
      ) {
        return;
      }
      const snapshot = structuredClone(row);
      setEditing(snapshot);
      setFormData(toMobileReleaseFormValues(snapshot));
      setUploadedPkg(toUploadedPackageMeta(snapshot));
      setEditorOpen(true);
    },
    [hasButtonPermission, operation.current, operation.isBusy, operation.isSelected],
  );

  const closeEditor = useCallback(() => {
    if (!operation.current() || !operation.isSelected() || operation.isBusy()) return;
    setEditorOpen(false);
    setEditing(null);
    setUploadedPkg(null);
  }, [operation.current, operation.isBusy, operation.isSelected]);

  const openConfirm = useCallback(
    (action: LifecycleAction, row: MobileReleaseView) => {
      if (
        !operation.current() ||
        !operation.isSelected() ||
        operation.isBusy() ||
        editorOpenRef.current ||
        confirmingRef.current ||
        !hasButtonPermission(action) ||
        !hasRecordIdentity(row)
      ) {
        return;
      }
      if (action === 'publish' && !canPublishMobileRelease(row)) return;
      if (action === 'deprecate' && !canDeprecateMobileRelease(row)) return;
      setConfirming({action, row: structuredClone(row)});
    },
    [hasButtonPermission, operation.current, operation.isBusy, operation.isSelected],
  );

  const closeConfirm = useCallback(() => {
    if (!operation.current() || !operation.isSelected() || operation.isBusy()) return;
    setConfirming(null);
  }, [operation.current, operation.isBusy, operation.isSelected]);

  const handleUploadPackage = useCallback(
    async (file: File) => {
      const requiredAction = editing ? 'edit' : 'add';
      if (!editorOpenRef.current || !hasButtonPermission(requiredAction)) return;
      const req = operation.begin();
      if (!req) return;
      setActiveAction('upload');
      try {
        const body = new FormData();
        body.append('file', file);
        const result = await request<MobileReleaseUploadResult>(`${mutationBaseUrl}/upload-package`, {
          method: 'POST',
          body,
          signal: req.signal,
          notifyOnError: false,
        });
        if (!operation.current(req.signal) || !editorOpenRef.current) return;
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
        if (operation.current(req.signal)) {
          message.error(
            resolveApiErrorMessage(reason, t('mobileReleases.uploadFailed', '安装包上传失败')),
          );
        }
      } finally {
        if (operation.current()) setActiveAction(null);
        operation.finish(req);
      }
    },
    [editing, hasButtonPermission, message, operation.begin, operation.current, operation.finish, t],
  );

  const handleSave = useCallback(
    async (values: MobileReleaseFormValues) => {
      const requiredAction = editing ? 'edit' : 'add';
      if (!editorOpenRef.current || !hasButtonPermission(requiredAction)) return;
      const req = operation.begin();
      if (!req) return;
      setActiveAction('save');
      try {
        const payload = toMobileReleaseUpsertPayload(values, uploadedPkg);
        if (editing) {
          await put<MobileReleaseView>(
            `${mutationBaseUrl}/${encodeURIComponent(editing.id)}`,
            payload,
            {signal: req.signal, notifyOnError: false},
          );
        } else {
          await post<MobileReleaseView>(mutationBaseUrl, payload, {
            signal: req.signal,
            notifyOnError: false,
          });
        }
        if (!operation.current(req.signal)) return;
        message.success(t('mobileReleases.saved', '移动端版本已保存'));
        setEditorOpen(false);
        setEditing(null);
        setUploadedPkg(null);
        void invalidateReleases();
      } catch (reason) {
        if (operation.current(req.signal)) {
          message.error(
            resolveApiErrorMessage(reason, t('error.operationFailed', '操作失败，请重试')),
          );
        }
      } finally {
        if (operation.current()) setActiveAction(null);
        operation.finish(req);
      }
    },
    [
      editing,
      hasButtonPermission,
      invalidateReleases,
      message,
      operation.begin,
      operation.current,
      operation.finish,
      t,
      uploadedPkg,
    ],
  );

  const handleConfirmAction = useCallback(async () => {
    const target = confirmingRef.current;
    if (!target || !hasButtonPermission(target.action)) return;
    if (target.action === 'publish' && !canPublishMobileRelease(target.row)) return;
    if (target.action === 'deprecate' && !canDeprecateMobileRelease(target.row)) return;
    const req = operation.begin();
    if (!req) return;
    setActiveAction('confirm');
    try {
      const encodedId = encodeURIComponent(target.row.id);
      if (target.action === 'publish') {
        await post<MobileReleaseView>(
          `${mutationBaseUrl}/${encodedId}/publish`,
          {},
          {signal: req.signal, notifyOnError: false},
        );
        if (!operation.current(req.signal)) return;
        message.success(t('mobileReleases.published', '移动端版本已发布上线'));
      } else if (target.action === 'deprecate') {
        await post<MobileReleaseView>(
          `${mutationBaseUrl}/${encodedId}/deprecate`,
          {},
          {signal: req.signal, notifyOnError: false},
        );
        if (!operation.current(req.signal)) return;
        message.success(t('mobileReleases.deprecated', '移动端版本已下线'));
      } else {
        await request<void>(`${mutationBaseUrl}/${encodedId}`, {
          method: 'DELETE',
          signal: req.signal,
          notifyOnError: false,
        });
        if (!operation.current(req.signal)) return;
        message.success(t('mobileReleases.deleted', '移动端版本已删除'));
      }
      setConfirming(null);
      void invalidateReleases();
    } catch (reason) {
      if (operation.current(req.signal)) {
        message.error(
          resolveApiErrorMessage(reason, t('error.operationFailed', '操作失败，请重试')),
        );
      }
    } finally {
      if (operation.current()) setActiveAction(null);
      operation.finish(req);
    }
  }, [
    hasButtonPermission,
    invalidateReleases,
    message,
    operation.begin,
    operation.current,
    operation.finish,
    t,
  ]);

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

  const schemaTransform = useCallback(
    (schema: TableSchema) =>
      enrichMobileReleaseTableSchema(schema, {
        android: t('mobileReleases.platform.ANDROID', 'Android'),
        ios: t('mobileReleases.platform.IOS', 'iOS'),
        draft: t('mobileReleases.status.DRAFT', '草稿'),
        published: t('mobileReleases.status.PUBLISHED', '已发布'),
        deprecated: t('mobileReleases.status.DEPRECATED', '已下线'),
      }),
    [t],
  );

  const columnOverrides = useMemo(
    () => ({
      platform: {
        width: 110,
        render: (platform: MobileReleasePlatform) => (
          <Tag color={platform === 'ANDROID' ? 'green' : 'blue'}>{platformLabel(platform)}</Tag>
        ),
      },
      versionName: {
        width: 190,
        render: (versionName: string, row: MobileReleaseView) => (
          <Space size={6} wrap>
            <Typography.Text strong>{`v${versionName}`}</Typography.Text>
            {row.latest ? (
              <Tag color="green">{t('mobileReleases.badge.latest', '当前最新')}</Tag>
            ) : null}
          </Space>
        ),
      },
      buildNumber: {
        width: 150,
        render: (buildNumber: number) => <Typography.Text code>{buildNumber}</Typography.Text>,
      },
      status: {
        width: 110,
        render: (status: MobileReleaseStatus) => (
          <StatusTag label={statusLabel(status)} tone={mobileReleaseStatusTone(status)} />
        ),
      },
      forceUpdate: {
        width: 170,
        render: (forceUpdate: boolean, row: MobileReleaseView) => (
          <Space size={4} wrap>
            {forceUpdate ? (
              <Tag color="red">{t('mobileReleases.badge.forceUpdate', '强制更新')}</Tag>
            ) : null}
            {row.minSupportedBuildNumber != null ? (
              <Tag>{`≥ ${row.minSupportedBuildNumber}`}</Tag>
            ) : null}
            {!forceUpdate && row.minSupportedBuildNumber == null ? (
              <Typography.Text type="secondary">—</Typography.Text>
            ) : null}
          </Space>
        ),
      },
      fileName: {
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
      publishedAt: {
        width: 175,
        render: (value?: string | null) => (value ? formatDateTime(value, locale) : '—'),
      },
    }),
    [locale, platformLabel, statusLabel, t],
  );

  const customButtonEvents = useMemo(
    () => ({
      add: () => openCreate(),
      edit: (_keys: Key[], rows: MobileReleaseView[]) => {
        if (rows.length === 1) openEdit(rows[0]);
      },
      publish: (_keys: Key[], rows: MobileReleaseView[]) => {
        if (rows.length === 1) openConfirm('publish', rows[0]);
      },
      deprecate: (_keys: Key[], rows: MobileReleaseView[]) => {
        if (rows.length === 1) openConfirm('deprecate', rows[0]);
      },
      delete: (_keys: Key[], rows: MobileReleaseView[]) => {
        if (rows.length === 1) openConfirm('delete', rows[0]);
      },
    }),
    [openConfirm, openCreate, openEdit],
  );

  const isButtonDisabled = useCallback(
    (button: TableButtonProps, _keys: Key[], rows: MobileReleaseView[]) => {
      if (
        !operation.selected ||
        editorOpen ||
        confirming ||
        operation.busy ||
        permissions.error ||
        !permissions.data
      ) {
        return true;
      }
      if (button.key === 'add') {
        return false;
      }
      if (rows.length !== 1 || !hasRecordIdentity(rows[0])) {
        return true;
      }
      if (button.key === 'publish') {
        return !canPublishMobileRelease(rows[0]);
      }
      if (button.key === 'deprecate') {
        return !canDeprecateMobileRelease(rows[0]);
      }
      return false;
    },
    [
      confirming,
      editorOpen,
      operation.busy,
      operation.selected,
      permissions.data,
      permissions.error,
    ],
  );

  return (
    <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column'}}>
      <SimpleTable<MobileReleaseView>
        baseUrl={tableBaseUrl}
        name={baseConfig.name}
        storageKey="system.mobile-releases"
        i18nNamespaces={baseConfig.i18nNamespaces}
        schemaStaleTime={30_000}
        allowTabEviction={!blocked}
        rowActions
        schemaTransform={schemaTransform}
        columnOverrides={columnOverrides}
        customButtonEvents={customButtonEvents}
        isButtonDisabled={isButtonDisabled}
        rowSelection={{isRowSelectable: () => !blocked}}
        onReadAccessDenied={handleReadAccessDenied}
      />

      <ResourceDrawer
        rootClassName="mobile-release-editor-drawer"
        placement="right"
        defaultWidth={680}
        minWidth={440}
        open={editorOpen}
        locked={operation.busy}
        title={
          editing
            ? t('mobileReleases.modal.editTitle', '编辑移动端版本')
            : t('mobileReleases.modal.createTitle', '新建移动端版本')
        }
        onClose={closeEditor}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'cancel',
                sort: 1,
                text: t('cancel', '取消'),
                disabled: operation.busy,
                onClick: closeEditor,
              },
              {
                key: 'save',
                sort: 2,
                type: 'primary',
                icon: 'SaveOutlined',
                text: t('ok', '确定'),
                loading: saving,
                disabled: uploading || !hasButtonPermission(editing ? 'edit' : 'add'),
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
              disabled={operation.busy}
              beforeUpload={(file) => {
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
                        disabled: operation.busy,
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
                    <Descriptions.Item
                      label={t('mobileReleases.field.sha256', 'SHA-256 校验值')}
                      span={2}
                    >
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
              disabled={operation.busy}
              onChange={(event) => {
                setFormData(
                  (event.formData ?? defaultMobileReleaseFormValues()) as MobileReleaseFormValues,
                );
              }}
              onSubmit={(event) => {
                void handleSave(event.formData as MobileReleaseFormValues);
              }}
            />
          </Space>
        ) : null}
      </ResourceDrawer>

      <Modal
        open={Boolean(confirming) && selected}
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
        onCancel={closeConfirm}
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
                onClick: closeConfirm,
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
                      : t('action.delete', '删除'),
                loading: confirmBusy,
                disabled: !confirming || !hasButtonPermission(confirming.action),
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
  return <MobileReleasesSession key={JSON.stringify(useQueryScope())} />;
}
