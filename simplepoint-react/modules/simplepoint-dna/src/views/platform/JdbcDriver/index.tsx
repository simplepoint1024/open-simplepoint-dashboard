import api from '@/api';
import {AppstoreOutlined, CloudDownloadOutlined, DeleteOutlined, InboxOutlined, PaperClipOutlined} from '@simplepoint/shared/types/icon';
import type {TableButtonProps} from '@simplepoint/components/Table';
import DataTable from '@simplepoint/components/DataTable';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import SimpleTable from '@simplepoint/components/SimpleTable';
import TableActions from '@simplepoint/components/Table/Actions';
import SForm from '@simplepoint/components/SForm/Lazy';
import type {SFormHandle} from '@simplepoint/components/SForm';
import type {RJSFSchema} from '@rjsf/utils';
import {useSchema, type TableSchema} from '@simplepoint/shared/hooks/useSchema';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {usePageRetention} from '@simplepoint/shared/page/hooks';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {request} from '@simplepoint/shared/api/client';
import {get, post} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {Alert, App as AntApp, Modal, Space, Spin, Tag, Typography, Upload} from 'antd';
import type {ColumnsType} from 'antd/es/table';
import type {UploadFile} from 'antd/es/upload/interface';
import React, {useCallback, useEffect, useMemo, useRef, useState} from 'react';
import {formatDateTime, resolveErrorMessage} from '../shared';

const {Dragger} = Upload;
const {Paragraph, Text} = Typography;
const baseConfig = api['platform.dna-drivers'];

type JdbcDriverRow = {
  id?: string;
  code?: string;
  name?: string;
  databaseType?: string;
  mavenCoordinates?: string;
  extraJarPaths?: string;
};

type JdbcDriverPreset = {
  code: string;
  name: string;
  databaseType: string;
  category: string;
  driverClassName?: string;
  jdbcUrlPattern?: string;
  defaultPort?: number | null;
  mavenCoordinates?: string | null;
  downloadUrl?: string | null;
  description?: string | null;
};

type JdbcDriverArtifactResult = {
  id?: string;
  code?: string;
  driverCode?: string;
  localJarPath?: string;
  driverClassName?: string;
  jdbcUrlPattern?: string;
  version?: string;
  downloadedAt?: string;
  lastDownloadMessage?: string;
  message?: string;
};

type UploadFormValues = {
  name?: string;
  code?: string;
  databaseType?: string;
  downloadUrl?: string;
  enabled?: boolean;
  description?: string;
};

const parseExtraJars = (raw?: string): string[] => {
  if (!raw?.trim()) return [];
  try {
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed.filter((item): item is string => typeof item === 'string') : [];
  } catch {
    return [];
  }
};

const App = () => {
  const {t, ensure, locale} = useI18n();
  const {message} = AntApp.useApp();
  const operation = useOperationScope();
  const [writeError, setWriteError] = useState('');
  const [artifact, setArtifact] = useState<{result: JdbcDriverArtifactResult; label?: string}>();
  const [tableKey, setTableKey] = useState(0);
  const uploadFormRef = useRef<SFormHandle>(null);
  const [uploadValues, setUploadValues] = useState<UploadFormValues>({enabled: true});
  const [files, setFiles] = useState<UploadFile[]>([]);
  const uploadingRef = useRef(false);
  const [uploading, setUploading] = useState(false);
  const [uploadModalOpen, setUploadModalOpen] = useState(false);
  const [uploadMode, setUploadMode] = useState<'create' | 'replace'>('create');
  const [uploadTarget, setUploadTarget] = useState<JdbcDriverRow | null>(null);

  // Built-in presets drawer
  const [presetsOpen, setPresetsOpen] = useState(false);
  const [presetsLoading, setPresetsLoading] = useState(false);
  const [presets, setPresets] = useState<JdbcDriverPreset[]>([]);
  const [creatingPresetCode, setCreatingPresetCode] = useState<string | null>(null);

  // Extra dependencies drawer
  const [depDriver, setDepDriver] = useState<JdbcDriverRow | null>(null);
  const [depFiles, setDepFiles] = useState<UploadFile[]>([]);
  const [depBusy, setDepBusy] = useState(false);

  const uploadPolicy = useSchema(baseConfig.baseUrl, {staleTime: 30_000, retry: false});
  const canCreate = !uploadPolicy.error && Boolean(uploadPolicy.data?.buttons.some(button => button.key === 'add'));
  const canUpload = !uploadPolicy.error && Boolean(uploadPolicy.data?.buttons.some(button => button.key === 'upload'));
  const canDownload = !uploadPolicy.error && Boolean(uploadPolicy.data?.buttons.some(button => button.key === 'download'));
  const writable = useCallback((field: string) => {
    const property = uploadPolicy.data?.schema.properties?.[field];
    return property && typeof property === 'object' && !property.readOnly ? property : undefined;
  }, [uploadPolicy.data?.schema]);
  const createFieldsAvailable = ['name', 'code', 'databaseType'].every(field => writable(field));
  const locked = uploadModalOpen || operation.busy || !!artifact || depBusy;
  usePageRetention(!locked, uploadModalOpen || operation.busy || depBusy);

  useEffect(() => {
    void ensure(baseConfig.i18nNamespaces);
  }, [ensure, locale]);

  const refreshTable = useCallback(() => {
    setTableKey((value) => value + 1);
  }, []);

  const openPresetsDrawer = useCallback(async () => {
    if (!canCreate || locked || !operation.isSelected()) return;
    setPresetsOpen(true);
    if (presets.length > 0) return;
    setPresetsLoading(true);
    try {
      const list = await get<JdbcDriverPreset[]>(`${baseConfig.baseUrl}/presets`);
      setPresets(Array.isArray(list) ? list : []);
    } catch (error) {
      message.error(resolveErrorMessage(error, t('dna.drivers.page.error.loadPresets', '加载驱动模板失败')));
    } finally {
      setPresetsLoading(false);
    }
  }, [canCreate, locked, message, operation.isSelected, presets.length, t]);

  const handleCreateFromPreset = useCallback(async (preset: JdbcDriverPreset) => {
    if (!preset.mavenCoordinates && !preset.downloadUrl) {
      setPresetsOpen(false);
      setUploadMode('create');
      setUploadTarget(null);
      setUploadValues({
        name: preset.name,
        code: preset.code,
        databaseType: preset.databaseType,
        description: preset.description || undefined,
        enabled: true,
      });
      setFiles([]);
      setUploadModalOpen(true);
      message.info(t('dna.drivers.page.preset.uploadHint', '该数据库驱动需上传官方 JAR 包，已自动预填驱动元数据'));
      return;
    }
    setCreatingPresetCode(preset.code);
    try {
      await post(baseConfig.baseUrl, {
        name: preset.name,
        code: preset.code,
        databaseType: preset.databaseType,
        mavenCoordinates: preset.mavenCoordinates || undefined,
        downloadUrl: preset.downloadUrl || undefined,
        description: preset.description || undefined,
        enabled: true,
      });
      message.success(t('dna.drivers.page.preset.createSuccess', '已根据模板创建并下载驱动'));
      setPresetsOpen(false);
      refreshTable();
    } catch (error) {
      message.error(resolveErrorMessage(error, t('dna.drivers.page.preset.createFailed', '从模板创建驱动失败')));
    } finally {
      setCreatingPresetCode(null);
    }
  }, [message, refreshTable, t]);

  const handleUploadDependency = useCallback(async () => {
    if (!depDriver?.id) return;
    const file = depFiles[0]?.originFileObj as File | undefined;
    if (!file) {
      message.warning(t('dna.drivers.page.warning.selectDepJar', '请先选择要追加的依赖 JAR 或 ZIP'));
      return;
    }
    setDepBusy(true);
    try {
      const formData = new FormData();
      formData.append('file', file);
      const updated = await request<JdbcDriverRow>(`${baseConfig.baseUrl}/${encodeURIComponent(depDriver.id)}/dependencies`, {
        method: 'POST',
        body: formData,
      });
      setDepDriver(updated);
      setDepFiles([]);
      message.success(t('dna.drivers.page.success.uploadDep', '依赖 JAR 已添加'));
      refreshTable();
    } catch (error) {
      message.error(resolveErrorMessage(error, t('dna.drivers.page.error.uploadDep', '依赖 JAR 上传失败')));
    } finally {
      setDepBusy(false);
    }
  }, [depDriver, depFiles, message, refreshTable, t]);

  const handleRemoveDependency = useCallback(async (jarPath: string) => {
    if (!depDriver?.id) return;
    setDepBusy(true);
    try {
      const updated = await request<JdbcDriverRow>(
        `${baseConfig.baseUrl}/${encodeURIComponent(depDriver.id)}/dependencies?path=${encodeURIComponent(jarPath)}`,
        {method: 'DELETE'},
      );
      setDepDriver(updated);
      message.success(t('dna.drivers.page.success.removeDep', '依赖 JAR 已移除'));
      refreshTable();
    } catch (error) {
      message.error(resolveErrorMessage(error, t('dna.drivers.page.error.removeDep', '移除依赖 JAR 失败')));
    } finally {
      setDepBusy(false);
    }
  }, [depDriver, message, refreshTable, t]);

  const formSchemaTransform = useCallback((schema: TableSchema) => {
    const nextSchema = structuredClone(schema ?? {});
    const properties = nextSchema?.properties ?? {};
    delete properties.version;
    delete properties.driverClassName;
    delete properties.jdbcUrlPattern;
    delete properties.localJarPath;
    delete properties.extraJarPaths;
    delete properties.downloadedAt;
    delete properties.lastDownloadMessage;
    if (properties.downloadUrl) {
      properties.downloadUrl.description = t(
        'dna.drivers.page.downloadUrl.description',
        '支持 HTTP(S) JAR 链接或 maven://groupId:artifactId:version；也可使用下方 Maven 坐标自动拉取',
      );
    }
    if (properties.mavenCoordinates) {
      properties.mavenCoordinates.description = t(
        'dna.drivers.page.mavenCoordinates.description',
        '示例：org.postgresql:postgresql:42.7.4，填写后保存时将自动从 Maven 仓库下载驱动 JAR',
      );
    }
    return nextSchema;
  }, [t]);

  const columnOverrides = useMemo(() => ({
    downloadUrl: {
      width: 240,
      ellipsis: true,
    },
    mavenCoordinates: {
      width: 220,
      ellipsis: true,
      render: (value?: string) => value ? <Text code>{value}</Text> : '—',
    },
    extraJarPaths: {
      title: t('dna.drivers.page.column.dependencies', '附加依赖'),
      width: 110,
      render: (value?: string) => {
        const count = parseExtraJars(value).length;
        return count > 0 ? <Tag color="blue">{count} JAR</Tag> : '—';
      },
    },
    driverClassName: {
      width: 260,
      ellipsis: true,
    },
    jdbcUrlPattern: {
      width: 240,
      ellipsis: true,
    },
    localJarPath: {
      width: 240,
      ellipsis: true,
    },
    lastDownloadMessage: {
      width: 220,
      ellipsis: true,
    },
  }), [t]);

  const artifactContent = artifact && (() => {
    const {result, label: fallbackDriverLabel} = artifact;
    return (
        <div style={{marginTop: 16}}>
          <Paragraph>
            <Text strong>{t('dna.drivers.page.field.driver', '驱动')}：</Text>
            {result.driverCode || result.code || fallbackDriverLabel || '-'}
          </Paragraph>
          <Paragraph>
            <Text strong>{t('dna.drivers.page.field.localJarPath', '本地路径')}：</Text>
            <Text code>{result.localJarPath || '-'}</Text>
          </Paragraph>
          <Paragraph>
            <Text strong>{t('dna.drivers.page.field.driverClassName', '驱动类')}：</Text>
            <Text code>{result.driverClassName || '-'}</Text>
          </Paragraph>
          <Paragraph>
            <Text strong>{t('dna.drivers.page.field.jdbcUrlPattern', 'JDBC URL 规则')}：</Text>
            <Text code>{result.jdbcUrlPattern || '-'}</Text>
          </Paragraph>
          <Paragraph>
            <Text strong>{t('dna.drivers.page.field.version', '驱动版本')}：</Text>
            {result.version || '-'}
          </Paragraph>
          <Paragraph>
            <Text strong>{t('dna.drivers.page.field.downloadedAt', '导入时间')}：</Text>
            {formatDateTime(result.downloadedAt)}
          </Paragraph>
          <Paragraph style={{marginBottom: 0}}>
            <Text strong>{t('dna.drivers.page.field.result', '结果')}：</Text>
            {result.message || result.lastDownloadMessage || t('dna.drivers.page.state.completed', '导入完成')}
          </Paragraph>
        </div>
    );
  })();

  const handleDownload = useCallback(async (_keys: React.Key[], rows: JdbcDriverRow[]) => {
    if (locked || !canDownload) return;
    const driver = rows?.[0];
    if (!driver?.id) {
      message.warning(t('dna.drivers.page.warning.selectDriver', '请选择要下载的驱动'));
      return;
    }

    const captured = structuredClone(driver), controller = operation.begin(); if (!controller) return;
    setWriteError('');
    try {
      const result = await post<JdbcDriverArtifactResult>(`${baseConfig.baseUrl}/${encodeURIComponent(captured.id!)}/download`, {}, {signal: controller.signal});
      if (!operation.current(controller.signal)) return;
      message.success(t('dna.drivers.page.success.download', '驱动下载成功'));
      setArtifact({result, label: captured.code || captured.name});
      refreshTable();
    } catch (error) {
      if (operation.current(controller.signal)) setWriteError(resolveErrorMessage(error, t('dna.drivers.page.error.download', '驱动下载失败')));
    } finally {operation.finish(controller);}
  }, [locked, canDownload, message, refreshTable, t, operation.begin, operation.current, operation.finish]);

  const closeUploadModal = useCallback(() => {
    if (uploadingRef.current || operation.busy) {
      return;
    }
    setUploadModalOpen(false);
    setUploadTarget(null);
    setUploadValues({enabled: true}); setFiles([]); setWriteError('');
  }, [operation.busy]);

  const openUploadModal = useCallback((_keys: React.Key[], rows: JdbcDriverRow[]) => {
    if (!canUpload || uploadingRef.current || locked || !operation.isSelected()) return;
    setWriteError('');
    const driver = rows?.[0];
    setUploadValues({enabled: true}); setFiles([]);
    if (driver?.id) {
      setUploadMode('replace');
      setUploadTarget(structuredClone(driver));
    } else {
      setUploadMode('create');
      setUploadTarget(null);
    }
    setUploadModalOpen(true);
  }, [canUpload, locked, operation.isSelected]);

  const handleUpload = useCallback(async (values: UploadFormValues) => {
    if (!canUpload || !uploadModalOpen || uploadingRef.current || uploadMode === 'create' && !createFieldsAvailable) return;
    const targetFile = files[0]?.originFileObj as File | undefined;
    if (!targetFile) {
      message.warning(t('dna.drivers.page.warning.selectJar', '请先选择驱动 JAR 或 ZIP 包'));
      return;
    }
    const formData = new FormData();
    formData.append('file', targetFile);
    let url = `${baseConfig.baseUrl}/upload`;
    if (uploadMode === 'create') {
      formData.append('name', values.name?.trim() || '');
      formData.append('code', values.code?.trim() || '');
      formData.append('databaseType', values.databaseType?.trim() || '');
      if (writable('enabled')) formData.append('enabled', String(values.enabled !== false));
      if (writable('downloadUrl') && values.downloadUrl?.trim()) {
        formData.append('downloadUrl', values.downloadUrl.trim());
      }
      if (writable('description') && values.description?.trim()) {
        formData.append('description', values.description.trim());
      }
    } else {
      if (!uploadTarget?.id) {
        message.warning(t('dna.drivers.page.warning.selectUploadTarget', '请选择要上传的驱动'));
        return;
      }
      url = `${baseConfig.baseUrl}/${encodeURIComponent(uploadTarget.id)}/upload`;
    }
    const controller = operation.begin(); if (!controller) return;
    setWriteError('');
    uploadingRef.current = true; setUploading(true);
    try {
      const result = await request<JdbcDriverArtifactResult>(url, {
        method: 'POST',
        body: formData,
        signal: controller.signal,
      });
      if (!operation.current(controller.signal)) return;
      message.success(uploadMode === 'create'
        ? t('dna.drivers.page.success.uploadCreate', '驱动上传并创建成功')
        : t('dna.drivers.page.success.uploadReplace', '驱动上传成功'));
      setUploadModalOpen(false); setFiles([]); setUploadValues({enabled: true}); setUploadTarget(null);
      setArtifact({result, label: uploadTarget?.code || uploadTarget?.name || values.code});
      refreshTable();
    } catch (error) {
      if (operation.current(controller.signal)) setWriteError(resolveErrorMessage(error, t('dna.drivers.page.error.upload', '驱动上传失败')));
    } finally {
      uploadingRef.current = false; operation.finish(controller); if (operation.current()) setUploading(false);
    }
  }, [canUpload, createFieldsAvailable, files, message, refreshTable, t, uploadMode, uploadTarget, uploadModalOpen, writable,
    operation.begin, operation.current, operation.finish]);

  const customButtons = useMemo<TableButtonProps[]>(() => [
    ...(canCreate ? [{
      key: 'fromPreset',
      sort: 5,
      icon: <AppstoreOutlined />,
      text: t('dna.drivers.page.button.presets', '从内置模板创建'),
    }] : []),
    ...(canUpload ? [{
      key: 'dependencies',
      sort: 12,
      argumentMinSize: 1,
      argumentMaxSize: 1,
      icon: <PaperClipOutlined />,
      text: t('dna.drivers.page.button.dependencies', '依赖 JAR 管理'),
    }] : []),
  ], [canCreate, canUpload, t]);

  const customButtonEvents: Record<string, (selectedRowKeys: React.Key[], selectedRows: JdbcDriverRow[],
    props: TableButtonProps) => void> = {
    download: (selectedRowKeys, selectedRows) => {
      void handleDownload(selectedRowKeys, selectedRows);
    },
    upload: (selectedRowKeys, selectedRows) => {
      openUploadModal(selectedRowKeys, selectedRows);
    },
    fromPreset: () => {
      void openPresetsDrawer();
    },
    dependencies: (_keys, rows) => {
      if (canUpload && !locked && operation.isSelected() && rows[0]?.id) {
        setDepDriver(rows[0]);
        setDepFiles([]);
      }
    },
  };

  const uploadSchema = useMemo<RJSFSchema>(() => ({type: 'object', required: ['name', 'code', 'databaseType'],
    properties: Object.fromEntries([
      ['name', t('dna.drivers.page.form.name.label', '驱动名称')],
      ['code', t('dna.drivers.page.form.code.label', '驱动编码')],
      ['databaseType', t('dna.drivers.page.form.databaseType.label', '数据库类型')],
      ['downloadUrl', t('dna.drivers.page.form.downloadUrl.label', '下载地址')],
      ['description', t('dna.drivers.page.form.description.label', '描述')],
      ['enabled', t('dna.drivers.page.form.enabled.label', '是否启用')],
    ].flatMap(([field, title]) => {
      const property = writable(field);
      return property ? [[field, {...property, title,
        ...(['name', 'code', 'databaseType'].includes(field) ? {minLength: 1, pattern: '\\S'} : {}),
        ...(field === 'description' ? {'x-ui': {widget: 'textarea'}} : {}),
      }]] : [];
    })),
  }), [t, writable]);

  const presetColumns: ColumnsType<JdbcDriverPreset> = [
    {title: t('dna.drivers.page.preset.name', '数据库'), dataIndex: 'name', key: 'name', width: 150},
    {
      title: t('dna.drivers.page.preset.category', '分类'),
      dataIndex: 'category',
      key: 'category',
      width: 100,
      render: (cat: string) => <Tag color={cat === 'DOMESTIC' ? 'volcano' : cat === 'OLAP' ? 'purple' : cat === 'EMBEDDED' ? 'cyan' : 'blue'}>{cat}</Tag>,
    },
    {
      title: t('dna.drivers.page.preset.maven', 'Maven 坐标'),
      dataIndex: 'mavenCoordinates',
      key: 'mavenCoordinates',
      width: 240,
      render: (val?: string | null) => val
        ? <Text code>{val}</Text>
        : <Tag color="gold">{t('dna.drivers.page.preset.manualUpload', '需手工上传 JAR')}</Tag>,
    },
    {title: 'JDBC URL', dataIndex: 'jdbcUrlPattern', key: 'jdbcUrlPattern', width: 240, ellipsis: true},
    {
      title: t('dna.drivers.page.preset.action', '操作'),
      key: 'action',
      width: 140,
      render: (_val, preset) => (
        <TableActions appearance="row" selectedKeys={[]} selectedRows={[]} buttons={[
          {
            key: 'createPreset',
            sort: 0,
            icon: <CloudDownloadOutlined />,
            loading: creatingPresetCode === preset.code,
            disabled: Boolean(creatingPresetCode && creatingPresetCode !== preset.code),
            text: preset.mavenCoordinates || preset.downloadUrl
              ? t('dna.drivers.page.preset.createAndDownload', '创建并下载')
              : t('dna.drivers.page.preset.prefillUpload', '预填并上传'),
            onClick: () => void handleCreateFromPreset(preset),
          },
        ]} />
      ),
    },
  ];

  const extraJars = parseExtraJars(depDriver?.extraJarPaths);

  return (
    <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column', overflow: 'hidden'}}>
      {writeError && !uploadModalOpen && (
        <Alert showIcon type="error" style={{marginBottom: 8, flexShrink: 0}} title={writeError} />
      )}
      {operation.busy && !uploadModalOpen && (
        <Alert
          showIcon
          type="info"
          style={{marginBottom: 8, flexShrink: 0}}
          title={t('dna.drivers.page.progress.downloading', '正在下载驱动...')}
        />
      )}
      <div style={{flex: 1, minHeight: 0}}>
        <SimpleTable
          key={tableKey}
          {...baseConfig}
          formSchemaTransform={formSchemaTransform}
          columnOverrides={columnOverrides}
          customButtons={customButtons}
          customButtonEvents={customButtonEvents}
          errorMessageResolver={(err) => resolveErrorMessage(err, '') || undefined}
          isButtonDisabled={() => locked || !operation.selected}
          rowSelection={{isRowSelectable: () => !locked}}
        />
      </div>
      <ResourceDrawer
        rootClassName="dna-driver-upload"
        placement="right"
        defaultWidth={600}
        title={uploadMode === 'create'
          ? t('dna.drivers.page.modal.createTitle', '上传并新增驱动')
          : t('dna.drivers.page.modal.replaceTitle', '上传驱动包')}
        open={uploadModalOpen}
        locked={uploading}
        onClose={closeUploadModal}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'cancel',
                sort: 1,
                text: t('cancel', '取消'),
                disabled: uploading,
                onClick: closeUploadModal,
              },
              {
                key: 'submit',
                sort: 2,
                type: 'primary',
                text: uploadMode === 'create'
                  ? t('dna.drivers.page.modal.createOk', '上传并创建')
                  : t('dna.drivers.page.modal.replaceOk', '上传并替换'),
                loading: uploading,
                disabled: !canUpload || (uploadMode === 'create' && !createFieldsAvailable),
                onClick: () => (uploadMode === 'create' ? uploadFormRef.current?.submit() : void handleUpload({})),
              },
            ]}
          />
        }
      >
        {uploadModalOpen ? (
          <Space orientation="vertical" size={12} style={{width: '100%'}}>
            {writeError && <Alert showIcon type="error" title={writeError} />}
            {uploadMode === 'create' ? (
              <Alert
                type="info"
                closable
                showIcon
                title={t('dna.drivers.page.modal.createAlert.title', '上传本地驱动 JAR 或 ZIP 多包集合')}
                description={t(
                  'dna.drivers.page.modal.createAlert.description',
                  '支持单个 .jar 或包含主驱动与依赖包的 .zip 压缩包。上传后自动识别驱动类、版本和 JDBC URL 规则。',
                )}
              />
            ) : (
              <Alert
                type="info"
                closable
                showIcon
                title={t('dna.drivers.page.modal.replaceAlert.title', '替换已有驱动包')}
                description={t(
                  'dna.drivers.page.modal.replaceAlert.description',
                  '支持 .jar 或 .zip 驱动包。重新上传后会覆盖本地驱动文件，并自动刷新驱动类、版本和 JDBC URL 规则。',
                )}
              />
            )}
            <Spin spinning={uploadPolicy.isPending}>
              {uploadPolicy.error && (
                <Alert
                  type="error"
                  showIcon
                  title={t('table.loadFail', '加载失败')}
                  description={resolveErrorMessage(uploadPolicy.error, t('table.loadFail', '加载失败'))}
                />
              )}
              {uploadMode === 'create' ? (
                createFieldsAvailable ? (
                  <SForm
                    ref={uploadFormRef}
                    schema={uploadSchema}
                    formData={uploadValues}
                    hideSubmit
                    disabled={uploading}
                    onChange={(event) => {
                      if (!uploadingRef.current) setUploadValues(event.formData ?? {});
                    }}
                    onSubmit={(event) => void handleUpload(event.formData ?? {})}
                  />
                ) : (
                  !uploadPolicy.isPending && (
                    <Alert
                      type="warning"
                      showIcon
                      title={t('table.actionUnavailable', '此操作暂不可用，请刷新页面后重试')}
                    />
                  )
                )
              ) : (
                <div style={{marginBottom: 16}}>
                  <Paragraph>
                    <Text strong>{t('dna.drivers.page.field.driver', '驱动')}：</Text>
                    {uploadTarget?.name || uploadTarget?.code || '-'}
                  </Paragraph>
                  <Paragraph style={{marginBottom: 0}}>
                    <Text strong>{t('dna.drivers.page.field.code', '编码')}：</Text>
                    {uploadTarget?.code || '-'}
                  </Paragraph>
                </div>
              )}
              <Text>{t('dna.drivers.page.form.jar.label', '驱动 JAR / ZIP 包')}</Text>
              {/* A local driver artifact uploads directly to DNA, not through OSS attachment widgets. */}
              <Dragger
                disabled={uploading || !canUpload}
                fileList={files}
                onChange={(event) => {
                  if (!uploadingRef.current && operation.isSelected()) setFiles(event.fileList);
                }}
                beforeUpload={() => false}
                multiple={false}
                maxCount={1}
                name="file"
                accept=".jar,.zip"
              >
                <p className="ant-upload-drag-icon">
                  <InboxOutlined />
                </p>
                <p className="ant-upload-text">
                  {t('dna.drivers.page.form.jar.dragText', '点击或拖拽驱动 JAR / ZIP 到此处上传')}
                </p>
                <p className="ant-upload-hint">
                  {t('dna.drivers.page.form.jar.hint', '支持单个 JDBC 驱动 .jar 或多依赖 .zip 压缩包')}
                </p>
              </Dragger>
            </Spin>
          </Space>
        ) : null}
      </ResourceDrawer>
      <Modal wrapClassName="dna-driver-artifact" open={!!artifact && operation.selected} destroyOnHidden={!artifact}
        title={t('dna.drivers.page.importResult.title', '驱动导入完成')} onCancel={() => setArtifact(undefined)}
        footer={<TableActions selectedKeys={[]} selectedRows={[]} buttons={[
          {key: 'close', sort: 1, text: t('dna.drivers.page.action.close', '关闭'), type: 'primary'},
        ]} onButtonEvents={{close: () => setArtifact(undefined)}}/>}>
        {artifactContent}
      </Modal>

      <ResourceDrawer
        placement="right"
        defaultWidth={960}
        title={t('dna.drivers.page.preset.drawerTitle', '内置数据库驱动模板目录')}
        open={presetsOpen}
        locked={Boolean(creatingPresetCode)}
        onClose={() => !creatingPresetCode && setPresetsOpen(false)}
      >
        <div style={{flex: 1, minHeight: 0, display: 'flex', flexDirection: 'column', overflow: 'hidden'}}>
          <DataTable<JdbcDriverPreset>
            fitContainer
            storageKey="dna.drivers.presets"
            rowKey="code"
            loading={presetsLoading}
            dataSource={presets}
            columns={presetColumns}
            query={{mode: 'local', scope: 'complete', fields: {
              name: {type: 'string'},
              code: {type: 'string'},
              category: {type: 'string', enum: ['RELATIONAL', 'DOMESTIC', 'OLAP', 'EMBEDDED']},
              mavenCoordinates: {type: 'string'},
            }}}
            size="small"
            scroll={{x: 880}}
            pagination={false}
          />
        </div>
      </ResourceDrawer>

      <ResourceDrawer
        placement="right"
        defaultWidth={720}
        title={depDriver ? `${t('dna.drivers.page.dep.title', '驱动依赖 JAR 管理')} · ${depDriver.name || depDriver.code}` : ''}
        open={Boolean(depDriver)}
        locked={depBusy}
        onClose={() => !depBusy && setDepDriver(null)}
      >
        <Space orientation="vertical" size={16} style={{display: 'flex'}}>
          <Alert
            type="info"
            showIcon
            title={t('dna.drivers.page.dep.hintTitle', '多 JAR 依赖支持')}
            description={t(
              'dna.drivers.page.dep.hintDesc',
              '针对 Oracle (orai18n/ucp)、Hive、Kerberos 等需要多个依赖 JAR 的驱动，可在此追加 .jar 或 .zip 依赖包，加载驱动时自动全部挂载到独立 ClassLoader。',
            )}
          />
          <Dragger
            disabled={depBusy}
            fileList={depFiles}
            onChange={e => setDepFiles(e.fileList)}
            beforeUpload={() => false}
            maxCount={1}
            accept=".jar,.zip"
          >
            <p className="ant-upload-drag-icon"><InboxOutlined /></p>
            <p className="ant-upload-text">{t('dna.drivers.page.dep.dragText', '选择附加依赖 .jar 或 .zip 文件')}</p>
          </Dragger>
          <TableActions selectedKeys={[]} selectedRows={[]} buttons={[
            {
              key: 'uploadDep',
              sort: 0,
              type: 'primary',
              loading: depBusy,
              disabled: depFiles.length === 0,
              text: t('dna.drivers.page.dep.upload', '上传附加依赖'),
              onClick: () => void handleUploadDependency(),
            },
          ]} />
          <DataTable<{path: string}>
            storageKey="dna.drivers.extra-jars"
            rowKey="path"
            loading={depBusy}
            dataSource={extraJars.map(path => ({path}))}
            query={{mode: 'local', scope: 'complete', fields: {path: {type: 'string'}}}}
            size="small"
            pagination={false}
            columns={[
              {title: t('dna.drivers.page.dep.path', '依赖文件路径'), dataIndex: 'path', key: 'path', render: (p: string) => <Text code>{p}</Text>},
              {
                title: t('dna.drivers.page.preset.action', '操作'),
                key: 'action',
                width: 90,
                render: (_v, row) => (
                  <TableActions appearance="row" selectedKeys={[]} selectedRows={[]} buttons={[
                    {
                      key: 'removeDep',
                      sort: 0,
                      danger: true,
                      icon: <DeleteOutlined />,
                      text: t('dna.drivers.page.dep.remove', '移除'),
                      onClick: () => void handleRemoveDependency(row.path),
                    },
                  ]} />
                ),
              },
            ]}
          />
        </Space>
      </ResourceDrawer>
    </div>
  );
};

export default function ScopedJdbcDrivers() {
  const scope = useQueryScope();
  return <App key={JSON.stringify(scope)}/>;
}
