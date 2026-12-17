import api from '@/api';
import type {RJSFSchema} from '@rjsf/utils';
import {
  BookOutlined,
  CodeOutlined,
  CopyOutlined,
  HistoryOutlined,
  PlayCircleOutlined,
  ReloadOutlined,
  StopOutlined,
  ThunderboltOutlined,
} from '@simplepoint/shared/types/icon';
import DataTable from '@simplepoint/components/DataTable';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import TableActions from '@simplepoint/components/Table/Actions';
import {get, post} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {DEFAULT_TABLE_PAGE_SIZE, TABLE_PAGE_SIZES} from '@simplepoint/shared/types/pagination';
import {normalizePage, type Page} from '@simplepoint/shared/types/request';
import {Alert, App as AntApp, Drawer, Input, Modal, Segmented, Space, Tag, Typography} from 'antd';
import type {ColumnsType} from 'antd/es/table';
import {useCallback, useEffect, useMemo, useRef, useState} from 'react';
import {copyTextToClipboard, formatDateTime, resolveErrorMessage} from '../shared';
import {coerceParameterValue, type ParameterValueType} from './sqlConsoleParameters';
import type {
  ActiveSqlExecution,
  MetadataDdlResult,
  QueryTemplateRecord,
  SqlHistoryItem,
} from './types';

const sqlConsoleConfig = api['platform.dna-federation-sql-console'];
const templateConfig = api['platform.dna-federation-query-templates'];
const viewConfig = api['platform.dna-federation-views'];

type TemplatesDrawerProps = {
  open: boolean;
  onClose: () => void;
  onApplyTemplate: (template: QueryTemplateRecord, newTab: boolean) => void;
};

export const SqlTemplatesDrawer = ({open, onClose, onApplyTemplate}: TemplatesDrawerProps) => {
  const {t} = useI18n();
  const {message} = AntApp.useApp();
  const selected = usePageSelected();
  const [loading, setLoading] = useState(false);
  const [items, setItems] = useState<QueryTemplateRecord[]>([]);

  const loadTemplates = useCallback(async () => {
    setLoading(true);
    try {
      const page = normalizePage(await get<Page<QueryTemplateRecord>>(templateConfig.baseUrl, {page: 0, size: 100}), 100);
      setItems(page.content ?? []);
    } catch (error) {
      message.error(resolveErrorMessage(error, t('dna.federation.sqlConsole.page.error.loadTemplates', '加载查询模板失败')));
    } finally {
      setLoading(false);
    }
  }, [message, t]);

  useEffect(() => {
    if (open && selected) void loadTemplates();
  }, [open, selected, loadTemplates]);

  const columns: ColumnsType<QueryTemplateRecord> = [
    {title: t('dna.federation.sqlConsole.page.templates.name', '模板名称'), dataIndex: 'name', key: 'name', width: 160},
    {title: t('dna.federation.sqlConsole.page.templates.code', '编码'), dataIndex: 'code', key: 'code', width: 130},
    {
      title: t('dna.federation.sqlConsole.page.field.catalog', '数据源'),
      dataIndex: 'catalogCode',
      key: 'catalogCode',
      width: 120,
      render: (_val, row) => row.catalogName || row.catalogCode || '—',
    },
    {
      title: 'SQL',
      dataIndex: 'sql',
      key: 'sql',
      ellipsis: true,
      render: (val?: string) => <Typography.Text code>{val || ''}</Typography.Text>,
    },
    {
      title: t('dna.federation.sqlConsole.page.table.actions', '操作'),
      key: 'actions',
      width: 170,
      render: (_val, row) => (
        <TableActions appearance="row" selectedKeys={[]} selectedRows={[]} buttons={[
          {
            key: 'loadCurrent',
            sort: 0,
            text: t('dna.federation.sqlConsole.page.templates.loadCurrent', '载入'),
            onClick: () => {
              onApplyTemplate(row, false);
              onClose();
            },
          },
          {
            key: 'loadNewTab',
            sort: 1,
            text: t('dna.federation.sqlConsole.page.templates.openTab', '新标签'),
            onClick: () => {
              onApplyTemplate(row, true);
              onClose();
            },
          },
        ]} />
      ),
    },
  ];

  return (
    <Drawer
      title={<span><BookOutlined /> {t('dna.federation.sqlConsole.page.drawer.templates', '查询模板库')}</span>}
      open={open && selected}
      onClose={onClose}
      width={780}
      destroyOnHidden
      extra={
        <TableActions selectedKeys={[]} selectedRows={[]} buttons={[
          {
            key: 'refresh',
            sort: 0,
            size: 'small',
            icon: <ReloadOutlined />,
            loading,
            text: t('action.refresh', '刷新'),
            onClick: () => void loadTemplates(),
          },
        ]} />
      }
    >
      <DataTable<QueryTemplateRecord>
        storageKey="dna.sql-console.templates-drawer"
        rowKey="id"
        loading={loading}
        dataSource={items}
        columns={columns}
        query={{mode: 'local', scope: 'complete', fields: {
          name: {type: 'string'},
          code: {type: 'string'},
          catalogCode: {type: 'string'},
          sql: {type: 'string'},
        }}}
        size="small"
        scroll={{x: 700}}
        pagination={{
          defaultPageSize: DEFAULT_TABLE_PAGE_SIZE,
          showSizeChanger: true,
          pageSizeOptions: [...TABLE_PAGE_SIZES],
        }}
      />
    </Drawer>
  );
};

type HistoryDrawerProps = {
  open: boolean;
  onClose: () => void;
  onReplay: (item: SqlHistoryItem, autoRun: boolean) => void;
};

export const SqlHistoryDrawer = ({open, onClose, onReplay}: HistoryDrawerProps) => {
  const {t} = useI18n();
  const {message} = AntApp.useApp();
  const selected = usePageSelected();
  const [loading, setLoading] = useState(false);
  const [items, setItems] = useState<SqlHistoryItem[]>([]);

  const loadHistory = useCallback(async () => {
    setLoading(true);
    try {
      const list = await get<SqlHistoryItem[]>(`${sqlConsoleConfig.baseUrl}/history`, {limit: 100});
      setItems(Array.isArray(list) ? list : []);
    } catch (error) {
      message.error(resolveErrorMessage(error, t('dna.federation.sqlConsole.page.error.loadHistory', '加载执行历史失败')));
    } finally {
      setLoading(false);
    }
  }, [message, t]);

  useEffect(() => {
    if (open && selected) void loadHistory();
  }, [open, selected, loadHistory]);

  const columns: ColumnsType<SqlHistoryItem> = [
    {
      title: t('dna.federation.sqlConsole.page.batch.status', '状态'),
      dataIndex: 'status',
      key: 'status',
      width: 90,
      render: (status?: string) => (
        <Tag color={status === 'SUCCESS' ? 'green' : status === 'REJECTED' ? 'gold' : 'red'}>
          {status || '-'}
        </Tag>
      ),
    },
    {title: t('dna.federation.sqlConsole.page.field.catalog', '数据源'), dataIndex: 'catalogCode', key: 'catalogCode', width: 120},
    {
      title: 'SQL',
      dataIndex: 'queryText',
      key: 'queryText',
      width: 260,
      ellipsis: true,
      render: (text?: string) => <Typography.Text code ellipsis={{tooltip: text}}>{text || ''}</Typography.Text>,
    },
    {
      title: t('dna.federation.sqlConsole.page.field.executionTimeMs', '耗时(ms)'),
      dataIndex: 'executionTimeMs',
      key: 'executionTimeMs',
      width: 90,
    },
    {
      title: t('dna.federation.sqlConsole.page.history.executedAt', '执行时间'),
      dataIndex: 'executedAt',
      key: 'executedAt',
      width: 155,
      render: (val?: string) => formatDateTime(val),
    },
    {
      title: t('dna.federation.sqlConsole.page.table.actions', '操作'),
      key: 'actions',
      width: 150,
      render: (_val, row) => (
        <TableActions appearance="row" selectedKeys={[]} selectedRows={[]} buttons={[
          {
            key: 'fill',
            sort: 0,
            text: t('dna.federation.sqlConsole.page.history.fill', '回填'),
            onClick: () => {
              onReplay(row, false);
              onClose();
            },
          },
          {
            key: 'rerun',
            sort: 1,
            icon: <PlayCircleOutlined />,
            text: t('dna.federation.sqlConsole.page.history.rerun', '重跑'),
            onClick: () => {
              onReplay(row, true);
              onClose();
            },
          },
        ]} />
      ),
    },
  ];

  return (
    <Drawer
      title={<span><HistoryOutlined /> {t('dna.federation.sqlConsole.page.drawer.history', '最近 SQL 执行历史')}</span>}
      open={open && selected}
      onClose={onClose}
      width={860}
      destroyOnHidden
      extra={
        <TableActions selectedKeys={[]} selectedRows={[]} buttons={[
          {
            key: 'refresh',
            sort: 0,
            size: 'small',
            icon: <ReloadOutlined />,
            loading,
            text: t('action.refresh', '刷新'),
            onClick: () => void loadHistory(),
          },
        ]} />
      }
    >
      <DataTable<SqlHistoryItem>
        storageKey="dna.sql-console.history-drawer"
        rowKey="id"
        loading={loading}
        dataSource={items}
        columns={columns}
        query={{mode: 'local', scope: 'complete', fields: {
          status: {type: 'string', enum: ['SUCCESS', 'FAILED', 'REJECTED']},
          catalogCode: {type: 'string'},
          queryText: {type: 'string'},
          executionTimeMs: {type: 'number'},
        }}}
        size="small"
        scroll={{x: 820}}
        pagination={{
          defaultPageSize: DEFAULT_TABLE_PAGE_SIZE,
          showSizeChanger: true,
          pageSizeOptions: [...TABLE_PAGE_SIZES],
        }}
      />
    </Drawer>
  );
};

type ActiveQueriesDrawerProps = {
  open: boolean;
  onClose: () => void;
};

export const SqlActiveQueriesDrawer = ({open, onClose}: ActiveQueriesDrawerProps) => {
  const {t} = useI18n();
  const {message} = AntApp.useApp();
  const selected = usePageSelected();
  const [loading, setLoading] = useState(false);
  const [items, setItems] = useState<ActiveSqlExecution[]>([]);

  const loadActive = useCallback(async () => {
    setLoading(true);
    try {
      const list = await get<ActiveSqlExecution[]>(`${sqlConsoleConfig.baseUrl}/active-queries`);
      setItems(Array.isArray(list) ? list : []);
    } catch (error) {
      message.error(resolveErrorMessage(error, t('dna.federation.sqlConsole.page.error.loadActive', '加载运行中查询失败')));
    } finally {
      setLoading(false);
    }
  }, [message, t]);

  useEffect(() => {
    if (!open || !selected) return;
    void loadActive();
    const timer = window.setInterval(() => void loadActive(), 3000);
    return () => window.clearInterval(timer);
  }, [open, selected, loadActive]);

  const killQuery = async (executionId: string) => {
    try {
      await post(`${sqlConsoleConfig.baseUrl}/active-queries/${encodeURIComponent(executionId)}/kill`, {});
      message.success(t('dna.federation.sqlConsole.page.success.killed', '已发送终止信号'));
      void loadActive();
    } catch (error) {
      message.error(resolveErrorMessage(error, t('dna.federation.sqlConsole.page.error.kill', '终止查询失败')));
    }
  };

  const columns: ColumnsType<ActiveSqlExecution> = [
    {title: t('dna.federation.sqlConsole.page.field.catalog', '数据源'), dataIndex: 'catalogCode', key: 'catalogCode', width: 120},
    {
      title: t('dna.federation.sqlConsole.page.active.mode', '模式'),
      dataIndex: 'executionMode',
      key: 'executionMode',
      width: 95,
      render: (mode?: string) => <Tag color={mode === 'NATIVE' ? 'purple' : 'blue'}>{mode || 'FEDERATION'}</Tag>,
    },
    {
      title: 'SQL',
      dataIndex: 'sqlPreview',
      key: 'sqlPreview',
      width: 280,
      ellipsis: true,
      render: (val?: string) => <Typography.Text code ellipsis={{tooltip: val}}>{val || ''}</Typography.Text>,
    },
    {
      title: t('dna.federation.sqlConsole.page.active.elapsedMs', '已运行(ms)'),
      dataIndex: 'elapsedMs',
      key: 'elapsedMs',
      width: 110,
    },
    {
      title: t('dna.federation.sqlConsole.page.active.owner', '执行人'),
      dataIndex: 'ownerUserId',
      key: 'ownerUserId',
      width: 110,
    },
    {
      title: t('dna.federation.sqlConsole.page.table.actions', '操作'),
      key: 'actions',
      width: 90,
      render: (_val, row) => (
        <TableActions appearance="row" selectedKeys={[]} selectedRows={[]} buttons={[
          {
            key: 'kill',
            sort: 0,
            danger: true,
            icon: <StopOutlined />,
            disabled: row.cancelled === true,
            text: t('dna.federation.sqlConsole.page.button.kill', '终止'),
            onClick: () => void killQuery(row.executionId),
          },
        ]} />
      ),
    },
  ];

  return (
    <Drawer
      title={<span><ThunderboltOutlined /> {t('dna.federation.sqlConsole.page.drawer.activeQueries', '活跃 SQL 任务')}</span>}
      open={open && selected}
      onClose={onClose}
      width={840}
      destroyOnHidden
      extra={
        <TableActions selectedKeys={[]} selectedRows={[]} buttons={[
          {
            key: 'refresh',
            sort: 0,
            size: 'small',
            icon: <ReloadOutlined />,
            loading,
            text: t('action.refresh', '刷新'),
            onClick: () => void loadActive(),
          },
        ]} />
      }
    >
      <DataTable<ActiveSqlExecution>
        storageKey="dna.sql-console.active-queries"
        rowKey="executionId"
        loading={loading}
        dataSource={items}
        columns={columns}
        query={{mode: 'local', scope: 'complete', fields: {
          catalogCode: {type: 'string'},
          executionMode: {type: 'string'},
          sqlPreview: {type: 'string'},
          ownerUserId: {type: 'string'},
        }}}
        size="small"
        scroll={{x: 780}}
        pagination={false}
      />
    </Drawer>
  );
};

export type ParameterFieldState = {
  key: string;
  label: string;
  kind: 'named' | 'positional';
  value: string;
  valueType: ParameterValueType;
};

type ParameterModalProps = {
  open: boolean;
  fields: ParameterFieldState[];
  onChange: (fields: ParameterFieldState[]) => void;
  onCancel: () => void;
  onConfirm: (result: {namedParameters: Record<string, unknown>; positionalParameters: unknown[]}) => void;
};

export const SqlParameterModal = ({open, fields, onChange, onCancel, onConfirm}: ParameterModalProps) => {
  const {t} = useI18n();
  const selected = usePageSelected();
  const [error, setError] = useState<string | null>(null);

  const updateField = (index: number, patch: Partial<ParameterFieldState>) => {
    onChange(fields.map((item, idx) => idx === index ? {...item, ...patch} : item));
    setError(null);
  };

  const handleOk = () => {
    try {
      const namedParameters: Record<string, unknown> = {};
      const positionalParameters: unknown[] = [];
      for (const field of fields) {
        const coerced = coerceParameterValue(field.value, field.valueType);
        if (field.kind === 'named') {
          namedParameters[field.key] = coerced;
        } else {
          positionalParameters.push(coerced);
        }
      }
      setError(null);
      onConfirm({namedParameters, positionalParameters});
    } catch (err) {
      setError(err instanceof Error ? err.message : t('dna.federation.sqlConsole.page.params.invalid', '参数格式不正确'));
    }
  };

  return (
    <Modal
      open={open && selected}
      title={t('dna.federation.sqlConsole.page.params.title', '填写 SQL 参数')}
      okText={t('dna.federation.sqlConsole.page.params.run', '带参数执行')}
      cancelText={t('cancel', '取消')}
      onCancel={onCancel}
      onOk={handleOk}
      width={620}
      destroyOnHidden
    >
      <Space orientation="vertical" size={12} style={{display: 'flex'}}>
        {error ? <Alert type="error" showIcon title={error} /> : null}
        {fields.map((field, index) => (
          <div key={field.key} className="dna-sql-param-row">
            <Space style={{width: '100%', justifyContent: 'space-between'}}>
              <Typography.Text strong code>{field.label}</Typography.Text>
              <Segmented
                size="small"
                value={field.valueType}
                onChange={val => updateField(index, {valueType: val as ParameterValueType})}
                options={[
                  {label: t('dna.federation.sqlConsole.page.params.type.string', '文本'), value: 'string'},
                  {label: t('dna.federation.sqlConsole.page.params.type.number', '数字'), value: 'number'},
                  {label: t('dna.federation.sqlConsole.page.params.type.boolean', '布尔'), value: 'boolean'},
                  {label: 'NULL', value: 'null'},
                  {label: 'JSON', value: 'json'},
                ]}
              />
            </Space>
            <Input
              disabled={field.valueType === 'null'}
              value={field.valueType === 'null' ? 'NULL' : field.value}
              placeholder={field.valueType === 'boolean' ? 'true / false' : t('dna.federation.sqlConsole.page.params.placeholder', '请输入参数值')}
              onChange={event => updateField(index, {value: event.target.value})}
              onPressEnter={handleOk}
            />
          </div>
        ))}
      </Space>
    </Modal>
  );
};

type SaveArtifactModalProps = {
  mode: 'template' | 'view' | null;
  catalogId?: string;
  catalogCode?: string;
  sql: string;
  onClose: () => void;
};

type SaveArtifactFormValues = {
  name?: string;
  code?: string;
  description?: string;
  isPublic?: boolean;
};

const defaultSaveArtifactValues = (): SaveArtifactFormValues => ({
  isPublic: true,
});

export const SqlSaveArtifactModal = ({mode, catalogId, catalogCode, sql, onClose}: SaveArtifactModalProps) => {
  const {t} = useI18n();
  const {message} = AntApp.useApp();
  const formRef = useRef<SFormHandle>(null);
  const [formData, setFormData] = useState<SaveArtifactFormValues>(defaultSaveArtifactValues);
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    if (mode) {
      setFormData(defaultSaveArtifactValues());
    }
  }, [mode]);

  const saveSchema = useMemo<RJSFSchema>(() => ({
    type: 'object',
    required: ['name', 'code'],
    properties: {
      name: {
        type: 'string',
        title: t('dna.federation.sqlConsole.page.save.name', '名称'),
        minLength: 1,
        maxLength: 128,
        pattern: '\\S',
      },
      code: {
        type: 'string',
        title: t('dna.federation.sqlConsole.page.save.code', '编码'),
        minLength: 1,
        maxLength: 128,
        pattern: '\\S',
      },
      description: {
        type: 'string',
        title: t('dna.federation.sqlConsole.page.save.description', '描述'),
        maxLength: 512,
        'x-ui': {widget: 'textarea'},
      },
      ...(mode === 'template' ? {
        isPublic: {
          type: 'boolean',
          title: t('dna.federation.sqlConsole.page.save.isPublic', '公开共享模板'),
          default: true,
        },
      } : {}),
    },
  }), [mode, t]);

  const saveUiSchema = useMemo(() => ({
    name: {'ui:placeholder': 'e.g. Monthly Sales Summary'},
    code: {'ui:placeholder': 'e.g. monthly_sales_summary'},
  }), []);

  const handleSave = async (values: SaveArtifactFormValues) => {
    const trimmedName = values.name?.trim() ?? '';
    const trimmedCode = values.code?.trim() ?? '';
    if (!trimmedName || !trimmedCode) {
      message.warning(t('dna.federation.sqlConsole.page.save.required', '请填写名称与编码'));
      return;
    }
    setSaving(true);
    try {
      if (mode === 'template') {
        await post(templateConfig.baseUrl, {
          name: trimmedName,
          code: trimmedCode,
          catalogId: catalogId || undefined,
          sql,
          description: values.description?.trim() || undefined,
          isPublic: values.isPublic !== false,
          enabled: true,
        });
        message.success(t('dna.federation.sqlConsole.page.save.templateSuccess', '已保存为查询模板'));
      } else if (mode === 'view') {
        await post(viewConfig.baseUrl, {
          name: trimmedName,
          code: trimmedCode,
          catalogCode: catalogCode || undefined,
          definitionSql: sql,
          description: values.description?.trim() || undefined,
          enabled: true,
        });
        message.success(t('dna.federation.sqlConsole.page.save.viewSuccess', '已保存为联邦视图'));
      }
      onClose();
    } catch (error) {
      message.error(resolveErrorMessage(error, t('dna.federation.sqlConsole.page.save.failed', '保存失败')));
    } finally {
      setSaving(false);
    }
  };

  return (
    <ResourceDrawer
      rootClassName="dna-sql-save-artifact-drawer"
      placement="right"
      defaultWidth={540}
      open={Boolean(mode)}
      locked={saving}
      title={mode === 'view'
        ? t('dna.federation.sqlConsole.page.save.viewTitle', '保存为联邦视图')
        : t('dna.federation.sqlConsole.page.save.templateTitle', '保存为查询模板')}
      onClose={() => !saving && onClose()}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'cancel',
              sort: 1,
              text: t('cancel', '取消'),
              disabled: saving,
              onClick: () => !saving && onClose(),
            },
            {
              key: 'save',
              sort: 2,
              type: 'primary',
              text: t('ok', '确定'),
              loading: saving,
              onClick: () => formRef.current?.submit(),
            },
          ]}
        />
      }
    >
      {mode ? (
        <Space orientation="vertical" size={12} style={{display: 'flex'}}>
          <SForm
            key={mode}
            ref={formRef}
            hideSubmit
            schema={saveSchema}
            uiSchema={saveUiSchema}
            formData={formData}
            disabled={saving}
            onChange={(event) => {
              setFormData((event.formData ?? defaultSaveArtifactValues()) as SaveArtifactFormValues);
            }}
            onSubmit={(event) => {
              void handleSave((event.formData ?? {}) as SaveArtifactFormValues);
            }}
          />
          <Typography.Text type="secondary" code ellipsis={{tooltip: sql}}>{sql}</Typography.Text>
        </Space>
      ) : null}
    </ResourceDrawer>
  );
};

type DdlModalProps = {
  open: boolean;
  title: string;
  loading: boolean;
  ddl: MetadataDdlResult | null;
  error: string | null;
  onClose: () => void;
  onInsertSql: (ddlText: string) => void;
};

export const SqlDdlModal = ({open, title, loading, ddl, error, onClose, onInsertSql}: DdlModalProps) => {
  const {t} = useI18n();
  const {message} = AntApp.useApp();
  const selected = usePageSelected();

  return (
    <Modal
      open={open && selected}
      title={title}
      onCancel={onClose}
      width={760}
      destroyOnHidden
      footer={
        <TableActions selectedKeys={[]} selectedRows={[]} buttons={[
          ...(ddl?.ddl ? [
            {
              key: 'copyDdl',
              sort: 0,
              icon: <CopyOutlined />,
              text: t('dna.federation.sqlConsole.page.ddl.copy', '复制 DDL'),
              onClick: () => void copyTextToClipboard(ddl.ddl).then(ok => {
                if (ok) message.success(t('dna.federation.sqlConsole.page.success.copied', '已复制到剪贴板'));
              }),
            },
            {
              key: 'insertDdl',
              sort: 1,
              type: 'primary' as const,
              icon: <CodeOutlined />,
              text: t('dna.federation.sqlConsole.page.ddl.insert', '插入到编辑器'),
              onClick: () => {
                onInsertSql(ddl.ddl);
                onClose();
              },
            },
          ] : []),
          {
            key: 'closeDdl',
            sort: 2,
            text: t('cancel', '关闭'),
            onClick: onClose,
          },
        ]} />
      }
    >
      {error ? <Alert type="error" showIcon title={error} /> : null}
      {loading ? (
        <Typography.Text type="secondary">{t('dna.federation.sqlConsole.page.ddl.loading', '正在读取建表 DDL...')}</Typography.Text>
      ) : ddl ? (
        <Space orientation="vertical" size={8} style={{display: 'flex'}}>
          <Space size={6}>
            {ddl.dialectName ? <Tag color="blue">{ddl.dialectName}</Tag> : null}
            {ddl.objectType ? <Tag>{ddl.objectType}</Tag> : null}
          </Space>
          <pre className="dna-sql-inspector-pre">{ddl.ddl}</pre>
        </Space>
      ) : null}
    </Modal>
  );
};
