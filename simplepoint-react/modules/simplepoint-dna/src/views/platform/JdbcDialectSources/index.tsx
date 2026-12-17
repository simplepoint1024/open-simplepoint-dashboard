import type {RJSFSchema} from '@rjsf/utils';
import Table from '@simplepoint/components/DataTable';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import TableActions from '@simplepoint/components/Table/Actions';
import {request} from '@simplepoint/shared/api/client';
import {get, useData} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {usePageRetention} from '@simplepoint/shared/page/hooks';
import {DeleteOutlined, InboxOutlined, PlusOutlined} from '@simplepoint/shared/types/icon';
import {DEFAULT_TABLE_PAGE_SIZE, TABLE_PAGE_SIZES} from '@simplepoint/shared/types/pagination';
import {Alert, App as AntApp, Modal, Space, Tag, Typography, Upload} from 'antd';
import type {ColumnsType} from 'antd/es/table';
import type {UploadFile} from 'antd/es/upload/interface';
import type React from 'react';
import {useCallback, useEffect, useMemo, useRef, useState} from 'react';
import {
  dialectBaseConfig,
  sourceTypeColorMap,
  type DialectSourceSummary,
  type SourceType,
} from '../JdbcDialect/shared';
import {formatDateTime, resolveErrorMessage} from '../shared';

const {Dragger} = Upload;
const {Paragraph, Text} = Typography;

type UrlSourceFormValues = {
  name?: string;
  sourceUrl?: string;
  enabled?: boolean;
  description?: string;
};

type UploadSourceFormValues = {
  name?: string;
  enabled?: boolean;
  description?: string;
  file?: UploadFile[];
};

const DialectSourcesSession = () => {
  const {t, ensure, locale} = useI18n();
  const {message} = AntApp.useApp();
  const operation = useOperationScope();
  const [writeError, setWriteError] = useState('');
  const [deleting, setDeleting] = useState<{id: string; name: string}[]>();
  const [urlDrawerOpen, setUrlDrawerOpen] = useState(false);
  const [uploadDrawerOpen, setUploadDrawerOpen] = useState(false);
  const [saving, setSaving] = useState(false);
  const [selectedSourceIds, setSelectedSourceIds] = useState<React.Key[]>([]);
  const [urlValues, setUrlValues] = useState<UrlSourceFormValues>({enabled: true});
  const [uploadValues, setUploadValues] = useState<UploadSourceFormValues>({enabled: true});
  const [files, setFiles] = useState<UploadFile[]>([]);
  const urlFormRef = useRef<SFormHandle>(null);
  const uploadFormRef = useRef<SFormHandle>(null);
  const savingRef = useRef(false);
  const locked = urlDrawerOpen || uploadDrawerOpen || Boolean(deleting) || operation.busy;
  usePageRetention(!locked, locked);

  const permissions = useData(
    ['dna-dialect-permissions', dialectBaseConfig.baseUrl],
    ({signal}) =>
      get<{canCreateUrl: boolean; canUpload: boolean; canDelete: boolean}>(
        `${dialectBaseConfig.baseUrl}/workbench-permissions`,
        undefined,
        {signal},
      ),
    {retry: false},
  );
  const sourcesQuery = useData(
    ['dna-dialect-sources', dialectBaseConfig.baseUrl],
    ({signal}) => get<DialectSourceSummary[]>(`${dialectBaseConfig.baseUrl}/sources`, undefined, {signal}),
    {retry: false},
  );
  const sources = sourcesQuery.data ?? [];
  const sourceLoading = sourcesQuery.isFetching;
  const loadError = permissions.error || sourcesQuery.error;

  useEffect(() => {
    void ensure(dialectBaseConfig.i18nNamespaces);
  }, [ensure, locale]);

  const resolveExternalSourceTypeLabel = useCallback(
    (value: Exclude<SourceType, 'CLASSPATH'>) =>
      value === 'URL'
        ? t('dna.dialects.page.sourceType.URL', 'URL')
        : t('dna.dialects.page.sourceType.UPLOAD', 'UPLOAD'),
    [t],
  );

  const reload = useCallback(async () => {
    await sourcesQuery.refetch();
  }, [sourcesQuery.refetch]);

  const openUrlDrawer = useCallback(() => {
    if (!permissions.data?.canCreateUrl || locked || loadError || !operation.isSelected()) return;
    setWriteError('');
    setUrlValues({enabled: true});
    setUrlDrawerOpen(true);
  }, [permissions.data?.canCreateUrl, locked, loadError, operation.isSelected]);

  const openUploadDrawer = useCallback(() => {
    if (!permissions.data?.canUpload || locked || loadError || !operation.isSelected()) return;
    setWriteError('');
    setUploadValues({enabled: true});
    setFiles([]);
    setUploadDrawerOpen(true);
  }, [permissions.data?.canUpload, locked, loadError, operation.isSelected]);

  const handleCreateUrlSource = useCallback(
    async (values: UrlSourceFormValues) => {
      if (!permissions.data?.canCreateUrl || !urlDrawerOpen || loadError || savingRef.current) return;
      const controller = operation.begin();
      if (!controller) return;
      setWriteError('');
      savingRef.current = true;
      setSaving(true);
      try {
        await request(`${dialectBaseConfig.baseUrl}/url`, {
          method: 'POST',
          signal: controller.signal,
          body: JSON.stringify({
            name: values.name?.trim(),
            sourceUrl: values.sourceUrl?.trim(),
            enabled: values.enabled !== false,
            description: values.description?.trim() || null,
          }),
        });
        if (!operation.current(controller.signal)) return;
        message.success(t('dna.dialects.page.success.createUrl', 'URL dialect source created successfully.'));
        setUrlDrawerOpen(false);
        setUrlValues({enabled: true});
        await reload();
      } catch (error) {
        if (operation.current(controller.signal)) {
          setWriteError(
            resolveErrorMessage(error, t('dna.dialects.page.error.createUrl', 'Failed to create URL dialect source.')),
          );
        }
      } finally {
        savingRef.current = false;
        operation.finish(controller);
        if (operation.current()) setSaving(false);
      }
    },
    [
      message,
      reload,
      t,
      permissions.data?.canCreateUrl,
      urlDrawerOpen,
      loadError,
      operation.begin,
      operation.current,
      operation.finish,
    ],
  );

  const handleUploadSource = useCallback(
    async (values: UploadSourceFormValues) => {
      if (!permissions.data?.canUpload || !uploadDrawerOpen || loadError || savingRef.current) return;
      const file = files[0]?.originFileObj as File | undefined;
      if (!file) {
        message.warning(t('dna.dialects.page.warning.selectJar', 'Select a dialect jar first.'));
        return;
      }
      const formData = new FormData();
      formData.append('file', file);
      formData.append('name', values.name?.trim() || '');
      formData.append('enabled', String(values.enabled !== false));
      if (values.description?.trim()) {
        formData.append('description', values.description.trim());
      }
      const controller = operation.begin();
      if (!controller) return;
      setWriteError('');
      savingRef.current = true;
      setSaving(true);
      try {
        await request(`${dialectBaseConfig.baseUrl}/upload`, {
          method: 'POST',
          body: formData,
          signal: controller.signal,
        });
        if (!operation.current(controller.signal)) return;
        message.success(t('dna.dialects.page.success.upload', 'Dialect jar uploaded successfully.'));
        setUploadDrawerOpen(false);
        setUploadValues({enabled: true});
        setFiles([]);
        await reload();
      } catch (error) {
        if (operation.current(controller.signal)) {
          setWriteError(
            resolveErrorMessage(error, t('dna.dialects.page.error.upload', 'Failed to upload dialect jar.')),
          );
        }
      } finally {
        savingRef.current = false;
        operation.finish(controller);
        if (operation.current()) setSaving(false);
      }
    },
    [
      message,
      reload,
      t,
      files,
      permissions.data?.canUpload,
      uploadDrawerOpen,
      loadError,
      operation.begin,
      operation.current,
      operation.finish,
    ],
  );

  const handleDeleteSources = useCallback(async () => {
    if (!permissions.data?.canDelete || !deleting?.length || savingRef.current || loadError) return;
    const captured = deleting.map((source) => source.id);
    const controller = operation.begin();
    if (!controller) return;
    setWriteError('');
    savingRef.current = true;
    setSaving(true);
    try {
      await request(`${dialectBaseConfig.baseUrl}/sources?ids=${encodeURIComponent(captured.join(','))}`, {
        method: 'DELETE',
        signal: controller.signal,
      });
      if (!operation.current(controller.signal)) return;
      message.success(t('dna.dialects.page.success.delete', 'Dialect sources deleted successfully.'));
      const removed = new Set(captured);
      setSelectedSourceIds((prev) => prev.filter((id) => !removed.has(String(id))));
      setDeleting(undefined);
      await reload();
    } catch (error) {
      if (operation.current(controller.signal)) {
        setWriteError(
          resolveErrorMessage(error, t('dna.dialects.page.error.delete', 'Failed to delete dialect sources.')),
        );
      }
    } finally {
      savingRef.current = false;
      operation.finish(controller);
      if (operation.current()) setSaving(false);
    }
  }, [
    message,
    reload,
    deleting,
    t,
    permissions.data?.canDelete,
    loadError,
    operation.begin,
    operation.current,
    operation.finish,
  ]);

  const sourceColumns = useMemo<ColumnsType<DialectSourceSummary>>(
    () => [
      {
        title: t('dna.dialects.page.table.sources.name', 'Dialect Source'),
        dataIndex: 'name',
        key: 'name',
        width: 220,
      },
      {
        title: t('dna.dialects.page.table.sources.type', 'Type'),
        dataIndex: 'sourceType',
        key: 'sourceType',
        width: 120,
        render: (value: Exclude<SourceType, 'CLASSPATH'>) => (
          <Tag color={sourceTypeColorMap[value]}>{resolveExternalSourceTypeLabel(value)}</Tag>
        ),
      },
      {
        title: t('dna.dialects.page.table.sources.enabled', 'Enabled'),
        dataIndex: 'enabled',
        key: 'enabled',
        width: 100,
        render: (value?: boolean | null) => (
          <Tag color={value === false ? 'red' : value === true ? 'green' : 'default'}>
            {value === false
              ? t('dna.dialects.page.state.no', 'No')
              : value === true
                ? t('dna.dialects.page.state.yes', 'Yes')
                : '—'}
          </Tag>
        ),
      },
      {
        title: t('dna.dialects.page.table.sources.sourceUrl', 'URL'),
        dataIndex: 'sourceUrl',
        key: 'sourceUrl',
        width: 260,
        ellipsis: true,
        render: (value?: string | null) => value || '-',
      },
      {
        title: t('dna.dialects.page.table.sources.localJarPath', 'Local Jar'),
        dataIndex: 'localJarPath',
        key: 'localJarPath',
        width: 280,
        ellipsis: true,
        render: (value?: string | null) => value || '-',
      },
      {
        title: t('dna.dialects.page.table.sources.discoveredDialects', 'Discovered Dialects'),
        dataIndex: 'discoveredDialectCodes',
        key: 'discoveredDialectCodes',
        width: 220,
        render: (value?: string[] | null) =>
          value && value.length > 0 ? (
            <Space wrap>
              {value.map((code) => (
                <Tag key={code}>{code}</Tag>
              ))}
            </Space>
          ) : (
            '-'
          ),
      },
      {
        title: t('dna.dialects.page.table.sources.description', 'Description'),
        dataIndex: 'description',
        key: 'description',
        ellipsis: true,
        render: (value?: string | null) => value || '-',
      },
      {
        title: t('dna.dialects.page.table.sources.lastResult', 'Last Result'),
        dataIndex: 'lastLoadMessage',
        key: 'lastLoadMessage',
        width: 220,
        ellipsis: true,
        render: (value?: string | null) => value || '-',
      },
      {
        title: t('dna.dialects.page.table.sources.loadedAt', 'Loaded At'),
        dataIndex: 'loadedAt',
        key: 'loadedAt',
        width: 180,
        render: (value?: string | null) => formatDateTime(value),
      },
      ...(permissions.data?.canDelete
        ? [
            {
              title: t('action.delete', '删除'),
              key: 'actions',
              width: 100,
              fixed: 'right' as const,
              render: (_value: unknown, record: DialectSourceSummary) => (
                <TableActions
                  appearance="row"
                  selectedKeys={[]}
                  selectedRows={[]}
                  buttons={[
                    {
                      key: 'deleteRow',
                      sort: 0,
                      danger: true,
                      icon: <DeleteOutlined />,
                      text: t('action.delete', '删除'),
                      disabled: locked || Boolean(loadError) || !operation.selected,
                      onClick: () => {
                        if (locked || loadError || !permissions.data?.canDelete || !operation.isSelected()) return;
                        setWriteError('');
                        setDeleting([{id: record.id, name: record.name}]);
                      },
                    },
                  ]}
                />
              ),
            },
          ]
        : []),
    ],
    [resolveExternalSourceTypeLabel, t, permissions.data?.canDelete, locked, loadError, operation.selected, operation.isSelected],
  );

  const sourceSchema = useMemo<RJSFSchema>(
    () => ({
      type: 'object',
      required: ['name'],
      properties: {
        name: {
          type: 'string',
          title: t('dna.dialects.page.form.name.label', 'Source Name'),
          minLength: 1,
          maxLength: 128,
          pattern: '\\S',
        },
        description: {
          type: 'string',
          title: t('dna.dialects.page.form.description.label', 'Description'),
          maxLength: 512,
          'x-ui': {widget: 'textarea'},
        },
        enabled: {
          type: 'boolean',
          title: t('dna.dialects.page.form.enabled.label', 'Enabled'),
          default: true,
        },
      },
    }),
    [t],
  );

  const urlSchema = useMemo<RJSFSchema>(
    () => ({
      ...sourceSchema,
      required: ['name', 'sourceUrl'],
      properties: {
        ...sourceSchema.properties,
        sourceUrl: {
          type: 'string',
          title: t('dna.dialects.page.form.sourceUrl.label', 'Remote URL'),
          minLength: 1,
          maxLength: 2048,
          format: 'uri',
          pattern: '^[hH][tT][tT][pP][sS]?://',
        },
      },
    }),
    [sourceSchema, t],
  );

  return (
    <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column', overflow: 'hidden'}}>
      {loadError ? (
        <Alert
          type="error"
          showIcon
          style={{marginBottom: 8, flexShrink: 0}}
          title={t('table.loadFail', '加载失败')}
          description={resolveErrorMessage(
            loadError,
            t('dna.dialects.page.error.loadSources', 'Failed to load dialect sources.'),
          )}
          action={
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[{key: 'retry', sort: 1, text: t('table.retry', '重试')}]}
              onButtonEvents={{
                retry: () => {
                  void reload();
                  void permissions.refetch();
                },
              }}
            />
          }
        />
      ) : null}

      <div style={{flex: 1, minHeight: 0}}>
        <Table<DialectSourceSummary>
          fitContainer
          storageKey="dna.dialects.sources"
          refresh={() => void reload()}
          toolbarExtra={
            <TableActions
              selectedKeys={selectedSourceIds}
              selectedRows={sources.filter((source) => selectedSourceIds.includes(source.id))}
              buttons={[
                ...(permissions.data?.canCreateUrl
                  ? [
                      {
                        key: 'createUrl',
                        sort: 1,
                        type: 'primary' as const,
                        icon: <PlusOutlined />,
                        text: t('dna.dialects.page.button.createUrl', 'Create URL Source'),
                        disabled: locked || Boolean(loadError) || !operation.selected,
                      },
                    ]
                  : []),
                ...(permissions.data?.canUpload
                  ? [
                      {
                        key: 'upload',
                        sort: 2,
                        text: t('dna.dialects.page.button.uploadJar', 'Upload Dialect Jar'),
                        disabled: locked || Boolean(loadError) || !operation.selected,
                      },
                    ]
                  : []),
                ...(permissions.data?.canDelete
                  ? [
                      {
                        key: 'delete',
                        sort: 3,
                        danger: true,
                        argumentMinSize: 1,
                        text: t('dna.dialects.page.button.deleteSelected', 'Delete Selected'),
                        disabled: locked || Boolean(loadError) || !operation.selected,
                      },
                    ]
                  : []),
              ]}
              onButtonEvents={{
                createUrl: openUrlDrawer,
                upload: openUploadDrawer,
                delete: () => {
                  if (locked || loadError || !permissions.data?.canDelete || !operation.isSelected()) return;
                  const captured = sources
                    .filter((source) => selectedSourceIds.includes(source.id))
                    .map(({id, name}) => ({id, name}));
                  if (captured.length !== selectedSourceIds.length || !captured.length) return;
                  setWriteError('');
                  setDeleting(captured);
                },
              }}
            />
          }
          query={{
            mode: 'local',
            scope: 'complete',
            fields: {
              name: {type: 'string'},
              sourceType: {type: 'string', enum: ['URL', 'UPLOAD']},
              sourceUrl: {type: 'string'},
              localJarPath: {type: 'string'},
              enabled: {type: 'boolean'},
              description: {type: 'string'},
              lastLoadMessage: {type: 'string'},
              loadedAt: {type: 'date-time'},
            },
          }}
          rowKey="id"
          loading={sourceLoading}
          rowSelection={{
            selectedRowKeys: selectedSourceIds,
            onChange: (keys) => {
              if (!locked) setSelectedSourceIds(keys);
            },
            getCheckboxProps: () => ({disabled: locked}),
          }}
          columns={sourceColumns}
          dataSource={sources}
          pagination={{
            defaultPageSize: DEFAULT_TABLE_PAGE_SIZE,
            showSizeChanger: true,
            pageSizeOptions: [...TABLE_PAGE_SIZES],
          }}
          scroll={{x: 1600}}
        />
      </div>

      <ResourceDrawer
        rootClassName="dna-dialect-url"
        placement="right"
        defaultWidth={560}
        title={t('dna.dialects.page.modal.url.title', 'Create URL Dialect Source')}
        open={urlDrawerOpen}
        locked={saving}
        onClose={() => !savingRef.current && setUrlDrawerOpen(false)}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'cancel',
                sort: 1,
                text: t('cancel', 'Cancel'),
                disabled: saving,
                onClick: () => !savingRef.current && setUrlDrawerOpen(false),
              },
              {
                key: 'create',
                sort: 2,
                type: 'primary',
                text: t('dna.dialects.page.modal.url.ok', 'Create'),
                loading: saving,
                disabled: !permissions.data?.canCreateUrl || Boolean(loadError),
                onClick: () => urlFormRef.current?.submit(),
              },
            ]}
          />
        }
      >
        {urlDrawerOpen ? (
          <Space orientation="vertical" size={12} style={{width: '100%'}}>
            {writeError ? <Alert showIcon type="error" title={writeError} /> : null}
            <SForm
              ref={urlFormRef}
              schema={urlSchema}
              hideSubmit
              disabled={saving}
              formData={urlValues}
              onChange={(event) => {
                if (!savingRef.current) setUrlValues(event.formData ?? {});
              }}
              onSubmit={(event) => void handleCreateUrlSource(event.formData ?? {})}
            />
          </Space>
        ) : null}
      </ResourceDrawer>

      <ResourceDrawer
        rootClassName="dna-dialect-upload"
        placement="right"
        defaultWidth={560}
        title={t('dna.dialects.page.modal.upload.title', 'Upload Dialect Jar')}
        open={uploadDrawerOpen}
        locked={saving}
        onClose={() => !savingRef.current && setUploadDrawerOpen(false)}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'cancel',
                sort: 1,
                text: t('cancel', 'Cancel'),
                disabled: saving,
                onClick: () => !savingRef.current && setUploadDrawerOpen(false),
              },
              {
                key: 'upload',
                sort: 2,
                type: 'primary',
                text: t('dna.dialects.page.modal.upload.ok', 'Upload'),
                loading: saving,
                disabled: !permissions.data?.canUpload || Boolean(loadError),
                onClick: () => uploadFormRef.current?.submit(),
              },
            ]}
          />
        }
      >
        {uploadDrawerOpen ? (
          <Space orientation="vertical" size={12} style={{width: '100%'}}>
            {writeError ? <Alert showIcon type="error" title={writeError} /> : null}
            <Paragraph type="secondary" style={{marginBottom: 0}}>
              {t(
                'dna.dialects.page.description.uploadIntro',
                'After upload, the database dialect implementations inside the jar are discovered automatically through SPI / ServiceLoader.',
              )}
            </Paragraph>
            <SForm
              ref={uploadFormRef}
              schema={sourceSchema}
              hideSubmit
              disabled={saving}
              formData={uploadValues}
              onChange={(event) => {
                if (!savingRef.current) setUploadValues(event.formData ?? {});
              }}
              onSubmit={(event) => void handleUploadSource(event.formData ?? {})}
            />
            <Text>{t('dna.dialects.page.form.jar.label', 'Dialect Jar')}</Text>
            {/* A local driver artifact uploads directly to the dialect endpoint, not through OSS attachment widgets. */}
            <Dragger
              disabled={saving || !permissions.data?.canUpload}
              fileList={files}
              onChange={(event) => {
                if (!savingRef.current && operation.isSelected()) setFiles(event.fileList);
              }}
              beforeUpload={() => false}
              multiple={false}
              maxCount={1}
              accept=".jar"
            >
              <p className="ant-upload-drag-icon">
                <InboxOutlined />
              </p>
              <p className="ant-upload-text">
                {t('dna.dialects.page.form.jar.dragText', 'Click or drag a dialect jar here to upload')}
              </p>
              <p className="ant-upload-hint">
                {t('dna.dialects.page.form.jar.hint', 'Only one jar file is supported')}
              </p>
            </Dragger>
          </Space>
        ) : null}
      </ResourceDrawer>

      <Modal
        wrapClassName="dna-dialect-delete"
        open={Boolean(deleting) && operation.selected}
        destroyOnHidden={!deleting}
        title={t('dna.dialects.page.button.deleteSelected', 'Delete Selected')}
        closable={!saving}
        maskClosable={!saving}
        keyboard={!saving}
        onCancel={() => {
          if (!savingRef.current) setDeleting(undefined);
        }}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {key: 'cancel', sort: 1, text: t('cancel', '取消'), disabled: saving},
              {
                key: 'confirm',
                sort: 2,
                text: t('action.confirm', '确认'),
                type: 'primary',
                danger: true,
                loading: saving,
                disabled: saving || Boolean(loadError) || !permissions.data?.canDelete,
              },
            ]}
            onButtonEvents={{
              cancel: () => {
                if (!savingRef.current) setDeleting(undefined);
              },
              confirm: () => void handleDeleteSources(),
            }}
          />
        }
      >
        {deleting?.map((source) => source.name).join('、')}
        {writeError ? <Alert showIcon type="error" title={writeError} /> : null}
      </Modal>
    </div>
  );
};

export default function ScopedJdbcDialectSources() {
  const scope = useQueryScope();
  return <DialectSourcesSession key={JSON.stringify(scope)} />;
}
