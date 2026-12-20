import type {RJSFSchema} from '@rjsf/utils';
import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import SafeMarkdown from '@simplepoint/components/Portal/SafeMarkdown';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import DeleteConfirmation from '@simplepoint/components/Table/DeleteConfirmation';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {post} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import type {TableSchema} from '@simplepoint/shared/hooks/useSchema';
import {InboxOutlined} from '@simplepoint/shared/types/icon';
import {Alert, App as AntdApp, Space, Tag, Typography, Upload} from 'antd';
import type {UploadFile} from 'antd/es/upload/interface';
import {useEffect, useMemo, useRef, useState} from 'react';
import {
  formatBytes,
  scoreText,
  type EmbeddingProbeResult,
  type KnowledgeBaseRow,
  type KnowledgeDocument,
  type RetrievalResult,
  type SearchHit,
} from './types';

export function KbFormDrawer({
  open,
  editing,
  schema,
  baseUrl,
  formData,
  saving,
  error,
  onChange,
  onSubmit,
  onClose,
}: {
  open: boolean;
  editing: KnowledgeBaseRow | null;
  schema?: TableSchema;
  baseUrl: string;
  formData: Record<string, unknown>;
  saving: boolean;
  error: string;
  onChange: (next: Record<string, unknown>) => void;
  onSubmit: (values: Record<string, unknown>) => void;
  onClose: () => void;
}) {
  const {t} = useI18n();
  const {message} = AntdApp.useApp();
  const formRef = useRef<SFormHandle>(null);
  const [probing, setProbing] = useState(false);
  const [probeResult, setProbeResult] = useState<EmbeddingProbeResult | null>(null);
  const [probeError, setProbeError] = useState('');

  const selectedEmbeddingModelId =
    typeof formData.embeddingModelId === 'string' ? formData.embeddingModelId.trim() : '';

  useEffect(() => {
    if (!open) {
      setProbeResult(null);
      setProbeError('');
      setProbing(false);
    }
  }, [open]);

  useEffect(() => {
    setProbeResult(null);
    setProbeError('');
  }, [selectedEmbeddingModelId]);

  const handleProbeEmbedding = async () => {
    if (!selectedEmbeddingModelId) return;
    setProbing(true);
    setProbeError('');
    setProbeResult(null);
    try {
      const res = await post<EmbeddingProbeResult>(
        `${baseUrl}/probe-embedding`,
        {embeddingModelId: selectedEmbeddingModelId},
        {notifyOnError: false},
      );
      setProbeResult(res);
      if (res.status === 'OK' && typeof res.dimensions === 'number' && res.dimensions > 0) {
        onChange({...formData, embeddingDimensions: res.dimensions});
        message.success(
          t('ai.knowledge-bases.probe.success', '探测成功：{dimensions} 维（{latencyMs} ms）', {
            dimensions: res.dimensions,
            latencyMs: res.latencyMs,
          }),
        );
      } else {
        setProbeError(res.errorMessage || t('ai.knowledge-bases.probe.failed', '维度探测失败'));
      }
    } catch (err) {
      setProbeError(resolveApiErrorMessage(err, t('ai.knowledge-bases.probe.failed', '维度探测失败')));
    } finally {
      setProbing(false);
    }
  };

  const formSchema = useMemo<RJSFSchema>(() => {
    const base = structuredClone(schema ?? {type: 'object', properties: {}}) as RJSFSchema;
    const properties = (base.properties ?? {}) as Record<string, Record<string, unknown>>;
    if (properties.retrievalMode) {
      properties.retrievalMode.oneOf = [
        {const: 'KEYWORD', title: t('ai.knowledge-bases.mode.KEYWORD', '关键词检索（免向量模型）')},
        {const: 'HYBRID', title: t('ai.knowledge-bases.mode.HYBRID', '混合检索（向量 + 关键词）')},
        {const: 'VECTOR', title: t('ai.knowledge-bases.mode.VECTOR', '向量检索')},
      ];
    }
    delete properties.scopeType;
    delete properties.tenantId;
    delete properties.documentCount;
    delete properties.chunkCount;
    return base;
  }, [schema, t]);

  const uiSchema = useMemo(
    () => ({
      embeddingModelId: {
        'ui:widget': 'EntitySelect',
        'ui:options': {endpoint: `${baseUrl}/embedding-model-options`},
      },
      enabled: {'ui:widget': 'Switch'},
      description: {'ui:widget': 'textarea', 'ui:options': {rows: 3}},
    }),
    [baseUrl],
  );

  return (
    <ResourceDrawer
      open={open}
      placement="right"
      defaultWidth={680}
      minWidth={420}
      locked={saving || probing}
      title={editing ? t('ai.knowledge-bases.editTitle', '编辑知识库') : t('ai.knowledge-bases.createTitle', '新建知识库')}
      onClose={onClose}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {key: 'cancel', sort: 0, text: t('cancel', '取消'), disabled: saving || probing, onClick: onClose},
            {
              key: 'probeEmbedding',
              sort: 1,
              icon: 'ApiOutlined',
              text: t('ai.knowledge-bases.probe.button', '自动探测维度'),
              loading: probing,
              disabled: saving || !selectedEmbeddingModelId,
              onClick: () => void handleProbeEmbedding(),
            },
            {
              key: 'save',
              sort: 2,
              type: 'primary',
              icon: 'SaveOutlined',
              text: t('ok', '保存'),
              loading: saving,
              disabled: probing,
              onClick: () => formRef.current?.submit(),
            },
          ]}
        />
      }
    >
      <Space orientation="vertical" size={12} style={{width: '100%'}}>
        {error ? <Alert type="error" showIcon title={error} /> : null}
        {probeError ? <Alert type="error" showIcon title={probeError} /> : null}
        {probeResult?.status === 'OK' && typeof probeResult.dimensions === 'number' ? (
          <Space size={8} align="center" wrap>
            <StatusTag tone="success" label={t('ai.knowledge-bases.probe.button', '自动探测维度')} />
            <Typography.Text type="secondary">
              {t('ai.knowledge-bases.probe.success', '探测成功：{dimensions} 维（{latencyMs} ms）', {
                dimensions: probeResult.dimensions,
                latencyMs: probeResult.latencyMs,
              })}
            </Typography.Text>
          </Space>
        ) : null}
        {open ? (
          <SForm
            key={editing?.id ?? 'new-kb'}
            ref={formRef}
            hideSubmit
            i18nNamespaces={['ai-knowledge-bases', 'ai-common', 'common']}
            disabled={saving}
            schema={formSchema}
            uiSchema={uiSchema}
            formData={formData}
            onChange={e => onChange((e.formData ?? formData) as Record<string, unknown>)}
            onSubmit={e => onSubmit((e.formData ?? formData) as Record<string, unknown>)}
          />
        ) : null}
      </Space>
    </ResourceDrawer>
  );
}

export function KbUploadDrawer({
  open,
  files,
  maxUploadBytes,
  uploading,
  error,
  onFilesChange,
  onUpload,
  onClose,
}: {
  open: boolean;
  files: UploadFile[];
  maxUploadBytes?: number;
  uploading: boolean;
  error: string;
  onFilesChange: (next: UploadFile[]) => void;
  onUpload: () => void;
  onClose: () => void;
}) {
  const {t} = useI18n();
  const hasLimit = typeof maxUploadBytes === 'number' && maxUploadBytes > 0;

  return (
    <ResourceDrawer
      open={open}
      placement="right"
      defaultWidth={560}
      minWidth={380}
      locked={uploading}
      title={t('ai.knowledge-bases.documents.upload', '上传文档')}
      onClose={onClose}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {key: 'cancel', sort: 0, text: t('cancel', '取消'), disabled: uploading, onClick: onClose},
            {
              key: 'upload',
              sort: 1,
              type: 'primary',
              icon: 'UploadOutlined',
              text: t('ok', '上传并索引'),
              loading: uploading,
              disabled: files.length !== 1 || !hasLimit,
              onClick: onUpload,
            },
          ]}
        />
      }
    >
      <Space orientation="vertical" size={12} style={{width: '100%'}}>
        <Typography.Text type="secondary">
          {t('ai.knowledge-bases.documents.supported', '支持 PDF、Office、OpenDocument、TXT、Markdown、CSV、JSON、XML、HTML、RTF 和 EPUB')}
        </Typography.Text>
        {error ? <Alert type="error" showIcon title={error} /> : null}
        <Upload.Dragger
          beforeUpload={() => false}
          maxCount={1}
          fileList={files}
          disabled={uploading}
          onChange={({fileList}) => onFilesChange(fileList.slice(-1))}
        >
          <p className="ant-upload-drag-icon">
            <InboxOutlined />
          </p>
          <p>{t('ai.knowledge-bases.documents.drop', '点击或拖拽文档到此处')}</p>
          <p className="ant-upload-hint">
            {hasLimit
              ? t('ai.knowledge-bases.documents.maxSizeConfigured', '单个文档最大 {size}', {
                  size: formatBytes(maxUploadBytes),
                })
              : '—'}
          </p>
        </Upload.Dragger>
      </Space>
    </ResourceDrawer>
  );
}

export function KbTextDocDrawer({
  open,
  editingId,
  formData,
  saving,
  error,
  onChange,
  onSubmit,
  onClose,
}: {
  open: boolean;
  editingId: string | null;
  formData: Record<string, unknown>;
  saving: boolean;
  error: string;
  onChange: (next: Record<string, unknown>) => void;
  onSubmit: (values: Record<string, unknown>) => void;
  onClose: () => void;
}) {
  const {t} = useI18n();
  const formRef = useRef<SFormHandle>(null);

  const schema = useMemo<RJSFSchema>(
    () => ({
      type: 'object',
      required: ['name', 'content'],
      properties: {
        name: {type: 'string', pattern: '\\S', maxLength: 512, title: t('ai.knowledge-documents.title.name', '文档名称')},
        content: {type: 'string', pattern: '\\S', title: t('ai.knowledge-bases.documents.content', 'Markdown / 文本内容')},
      },
    }),
    [t],
  );

  const uiSchema = useMemo(
    () => ({
      content: {
        'ui:widget': 'MarkdownEditor',
        'ui:options': {minHeight: 380, maxHeight: 560, defaultMode: 'split'},
      },
    }),
    [],
  );

  return (
    <ResourceDrawer
      open={open}
      placement="right"
      defaultWidth={960}
      minWidth={520}
      locked={saving}
      title={
        editingId
          ? t('ai.knowledge-bases.documents.editText', '编辑文本文档')
          : t('ai.knowledge-bases.documents.addText', '新增文本 / Markdown 文档')
      }
      onClose={onClose}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {key: 'cancel', sort: 0, text: t('cancel', '取消'), disabled: saving, onClick: onClose},
            {
              key: 'save',
              sort: 1,
              type: 'primary',
              icon: 'SaveOutlined',
              text: t('ok', '保存并索引'),
              loading: saving,
              onClick: () => formRef.current?.submit(),
            },
          ]}
        />
      }
    >
      <Space orientation="vertical" size={12} style={{width: '100%'}}>
        {error ? <Alert type="error" showIcon title={error} /> : null}
        {open ? (
          <SForm
            key={editingId ?? 'new-text-doc'}
            ref={formRef}
            hideSubmit
            disabled={saving}
            schema={schema}
            uiSchema={uiSchema}
            formData={formData}
            onChange={e => onChange((e.formData ?? formData) as Record<string, unknown>)}
            onSubmit={e => onSubmit((e.formData ?? formData) as Record<string, unknown>)}
          />
        ) : null}
      </Space>
    </ResourceDrawer>
  );
}

export function KbRetrieveDrawer({
  open,
  knowledgeBase,
  formData,
  retrieving,
  result,
  error,
  onChange,
  onSubmit,
  onClose,
}: {
  open: boolean;
  knowledgeBase: KnowledgeBaseRow | null;
  formData: Record<string, unknown>;
  retrieving: boolean;
  result: RetrievalResult | null;
  error: string;
  onChange: (next: Record<string, unknown>) => void;
  onSubmit: (values: Record<string, unknown>) => void;
  onClose: () => void;
}) {
  const {t} = useI18n();
  const formRef = useRef<SFormHandle>(null);

  const schema = useMemo<RJSFSchema>(
    () => ({
      type: 'object',
      required: ['query', 'mode', 'topK', 'scoreThreshold'],
      properties: {
        query: {type: 'string', pattern: '\\S', title: t('ai.knowledge-bases.retrieve.placeholder', '输入要检索的问题')},
        mode: {
          type: 'string',
          title: t('ai.knowledge-bases.retrieve.mode', '检索模式'),
          oneOf: [
            {const: 'HYBRID', title: t('ai.knowledge-bases.mode.HYBRID', '混合检索')},
            {const: 'VECTOR', title: t('ai.knowledge-bases.mode.VECTOR', '向量检索')},
            {const: 'KEYWORD', title: t('ai.knowledge-bases.mode.KEYWORD', '关键词检索')},
          ],
        },
        topK: {type: 'integer', minimum: 1, maximum: 100, title: 'Top K'},
        scoreThreshold: {type: 'number', minimum: 0, maximum: 1, title: t('ai.knowledge-bases.retrieve.threshold', '最低相关度阈值')},
      },
    }),
    [t],
  );

  const hitColumns = useMemo<ColumnsType<SearchHit>>(
    () => [
      {title: t('ai.knowledge-bases.retrieve.document', '文档'), dataIndex: 'documentName', width: 170, ellipsis: true},
      {
        title: t('ai.knowledge-bases.retrieve.score', '综合分'),
        dataIndex: 'score',
        width: 86,
        render: v => <Tag color="blue">{scoreText(v)}</Tag>,
      },
      {title: t('ai.knowledge-bases.retrieve.vectorScore', '向量分'), dataIndex: 'vectorScore', width: 82, render: scoreText},
      {title: t('ai.knowledge-bases.retrieve.keywordScore', '关键词分'), dataIndex: 'keywordScore', width: 82, render: scoreText},
      {
        title: t('ai.knowledge-bases.retrieve.content', '命中内容'),
        dataIndex: 'content',
        render: (val: string) => <SafeMarkdown content={val ?? ''} compact />,
      },
    ],
    [t],
  );

  return (
    <ResourceDrawer
      open={open}
      placement="right"
      defaultWidth={960}
      minWidth={520}
      locked={retrieving}
      title={`${knowledgeBase?.name || ''} · ${t('ai.knowledge-bases.retrieve.title', '检索测试')}`}
      onClose={onClose}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {key: 'close', sort: 0, text: t('common.close', '关闭'), disabled: retrieving, onClick: onClose},
            {
              key: 'runRetrieve',
              sort: 1,
              type: 'primary',
              icon: 'SearchOutlined',
              text: t('ai.knowledge-bases.button.retrieve', '执行检索'),
              loading: retrieving,
              onClick: () => formRef.current?.submit(),
            },
          ]}
        />
      }
    >
      <Space orientation="vertical" size={14} style={{width: '100%'}}>
        {error ? <Alert type="error" showIcon title={error} /> : null}
        {open ? (
          <SForm
            ref={formRef}
            hideSubmit
            disabled={retrieving}
            schema={schema}
            formData={formData}
            onChange={e => onChange((e.formData ?? formData) as Record<string, unknown>)}
            onSubmit={e => onSubmit((e.formData ?? formData) as Record<string, unknown>)}
          />
        ) : null}

        <DataTable
          rowKey="chunkId"
          storageKey="ai.knowledge-retrieval.hits"
          query={{
            mode: 'local',
            scope: 'result',
            contextKey: JSON.stringify(result),
            fields: {
              documentName: {type: 'string'},
              score: {type: 'number'},
              vectorScore: {type: 'number'},
              keywordScore: {type: 'number'},
              content: {type: 'string'},
            },
          }}
          size="small"
          loading={retrieving}
          columns={hitColumns}
          dataSource={result?.hits || []}
          pagination={false}
          scroll={{y: 420}}
        />
      </Space>
    </ResourceDrawer>
  );
}

export function KbDeleteConfirmations({
  deletingKb,
  deletingDoc,
  deleteBusy,
  onCancelKb,
  onConfirmKb,
  onCancelDoc,
  onConfirmDoc,
}: {
  deletingKb: KnowledgeBaseRow | null;
  deletingDoc: KnowledgeDocument | null;
  deleteBusy: boolean;
  onCancelKb: () => void;
  onConfirmKb: () => void;
  onCancelDoc: () => void;
  onConfirmDoc: () => void;
}) {
  const {t} = useI18n();
  return (
    <>
      <DeleteConfirmation
        open={Boolean(deletingKb)}
        pending={deleteBusy}
        title={t('ai.knowledge-bases.deleteConfirmTitle', '删除知识库')}
        onCancel={onCancelKb}
        onConfirm={onConfirmKb}
      >
        {t('ai.knowledge-bases.deleteConfirmDesc', '确定要删除知识库「{name}」及其全部文档和分块吗？', {
          name: deletingKb?.name || deletingKb?.code || '',
        })}
      </DeleteConfirmation>

      <DeleteConfirmation
        open={Boolean(deletingDoc)}
        pending={deleteBusy}
        title={t('table.button.delete', '删除文档')}
        onCancel={onCancelDoc}
        onConfirm={onConfirmDoc}
      >
        {t('ai.knowledge-bases.deleteDocConfirmDesc', '确定要删除文档「{name}」及其索引分块吗？', {
          name: deletingDoc?.name || deletingDoc?.fileName || '',
        })}
      </DeleteConfirmation>
    </>
  );
}
