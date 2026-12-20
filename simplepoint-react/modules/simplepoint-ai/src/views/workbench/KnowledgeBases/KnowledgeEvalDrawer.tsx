import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {post} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {Alert, App as AntdApp, Checkbox, Divider, Input, InputNumber, Space, Tag, Typography} from 'antd';
import {useEffect, useMemo, useRef, useState} from 'react';
import {knowledgeRetrievalModeLabel} from './labels';
import type {
  KnowledgeBaseRow,
  KnowledgeDocument,
  RagEvalCase,
  RagEvalCaseResult,
  RagEvalModeSummary,
  RagEvalRequest,
  RagEvalResult,
  RetrievalMode,
} from './types';

const MAX_EVAL_CASES = 25;

interface DraftEvalCase {
  id: string;
  query: string;
  expectedKeywordsText: string;
  expectedDocumentIdsText: string;
  topK?: number;
}

interface EvalCaseDetailRow extends RagEvalCaseResult {
  rowKey: string;
  mode: RetrievalMode;
}

function splitTokens(raw: string): string[] {
  return raw
    .split(/[,，\n]/)
    .map(item => item.trim())
    .filter(Boolean);
}

function createEmptyDraft(seq: number): DraftEvalCase {
  return {
    id: `case-${seq}`,
    query: '',
    expectedKeywordsText: '',
    expectedDocumentIdsText: '',
    topK: undefined,
  };
}

function buildSampleDrafts(
  knowledgeBase: KnowledgeBaseRow | null,
  documents: KnowledgeDocument[],
  nextId: () => string,
): DraftEvalCase[] {
  const readyDocs = documents.filter(doc => doc.status === 'READY').slice(0, 3);
  if (readyDocs.length > 0) {
    return readyDocs.map(doc => {
      const title = (doc.name || doc.fileName || doc.id).replace(/\.[^.]+$/, '');
      const keyword = title.slice(0, 24).trim();
      return {
        id: nextId(),
        query: `${title} 的核心内容是什么？`,
        expectedKeywordsText: keyword,
        expectedDocumentIdsText: doc.id,
        topK: knowledgeBase?.topK ?? 10,
      };
    });
  }
  const kbName = knowledgeBase?.name || '当前知识库';
  return [
    {
      id: nextId(),
      query: `${kbName} 的主要制度与核心流程是什么？`,
      expectedKeywordsText: '流程, 规范',
      expectedDocumentIdsText: '',
      topK: knowledgeBase?.topK ?? 10,
    },
    {
      id: nextId(),
      query: '常见异常如何排查与处理？',
      expectedKeywordsText: '排查, 异常',
      expectedDocumentIdsText: '',
      topK: knowledgeBase?.topK ?? 10,
    },
  ];
}

export function KnowledgeEvalDrawer({
  open,
  knowledgeBase,
  documents,
  baseUrl,
  onClose,
}: {
  open: boolean;
  knowledgeBase: KnowledgeBaseRow | null;
  documents: KnowledgeDocument[];
  baseUrl: string;
  onClose: () => void;
}) {
  const {t} = useI18n();
  const {message} = AntdApp.useApp();
  const pageSelected = usePageSelected();
  const seqRef = useRef(1);
  const nextId = () => `case-${seqRef.current++}`;

  const [modes, setModes] = useState<RetrievalMode[]>(['KEYWORD']);
  const [defaultTopK, setDefaultTopK] = useState<number>(10);
  const [scoreThreshold, setScoreThreshold] = useState<number>(0);
  const [drafts, setDrafts] = useState<DraftEvalCase[]>(() => [createEmptyDraft(0)]);
  const [running, setRunning] = useState(false);
  const [error, setError] = useState('');
  const [result, setResult] = useState<RagEvalResult | null>(null);

  const kbId = knowledgeBase?.id ?? null;

  useEffect(() => {
    if (!open || !knowledgeBase) return;
    const initialModes: RetrievalMode[] = knowledgeBase.embeddingModelId
      ? ['KEYWORD', 'VECTOR', 'HYBRID']
      : [knowledgeBase.retrievalMode || 'KEYWORD'];
    setModes(initialModes);
    setDefaultTopK(Math.min(50, Math.max(1, knowledgeBase.topK ?? 10)));
    setScoreThreshold(knowledgeBase.scoreThreshold ?? 0);
    setError('');
    setResult(null);
    setDrafts(prev => (prev.length > 0 && prev.some(item => item.query.trim()) ? prev : [createEmptyDraft(seqRef.current++)]));
  }, [open, kbId, knowledgeBase]);

  const handleUpdateDraft = (id: string, patch: Partial<DraftEvalCase>) => {
    setDrafts(prev => prev.map(item => (item.id === id ? {...item, ...patch} : item)));
  };

  const handleAddDraft = () => {
    if (drafts.length >= MAX_EVAL_CASES) {
      message.warning(t('ai.knowledge-bases.eval.maxCases', `单次批量评测最多支持 ${MAX_EVAL_CASES} 条用例`));
      return;
    }
    setDrafts(prev => [...prev, createEmptyDraft(seqRef.current++)]);
  };

  const handleRemoveDraft = (id: string) => {
    setDrafts(prev => (prev.length <= 1 ? [createEmptyDraft(seqRef.current++)] : prev.filter(item => item.id !== id)));
  };

  const handleLoadSamples = () => {
    setDrafts(buildSampleDrafts(knowledgeBase, documents, nextId));
    setError('');
  };

  const handleRunEval = async () => {
    if (!knowledgeBase) return;
    if (modes.length === 0) {
      setError(t('ai.knowledge-bases.eval.selectMode', '请至少选择一种检索模式'));
      return;
    }
    const cases: RagEvalCase[] = drafts
      .map(item => ({
        query: item.query.trim(),
        expectedKeywords: splitTokens(item.expectedKeywordsText),
        expectedDocumentIds: splitTokens(item.expectedDocumentIdsText),
        ...(typeof item.topK === 'number' && Number.isFinite(item.topK) ? {topK: item.topK} : {}),
      }))
      .filter(item => item.query.length > 0);

    if (cases.length === 0) {
      setError(t('ai.knowledge-bases.eval.emptyCases', '请至少填写一条有效评测问题'));
      return;
    }

    const payload: RagEvalRequest = {
      cases,
      modes,
      defaultTopK,
      scoreThreshold,
    };

    setRunning(true);
    setError('');
    try {
      const res = await post<RagEvalResult>(
        `${baseUrl}/${encodeURIComponent(knowledgeBase.id)}/evaluate`,
        payload,
        {notifyOnError: false},
      );
      setResult(res);
    } catch (err) {
      setError(resolveApiErrorMessage(err, t('ai.knowledge-bases.error.retrieve', 'RAG 召回评测执行失败')));
    } finally {
      setRunning(false);
    }
  };

  const modeColumns = useMemo<ColumnsType<RagEvalModeSummary>>(
    () => [
      {
        title: t('ai.knowledge-bases.retrieve.mode', '检索模式'),
        dataIndex: 'mode',
        key: 'mode',
        width: 130,
        render: (val: RetrievalMode) => <Tag color="blue">{knowledgeRetrievalModeLabel(t, val)}</Tag>,
      },
      {
        title: t('ai.knowledge-bases.eval.recallAtK', 'Recall@K'),
        dataIndex: 'recallAtK',
        key: 'recallAtK',
        width: 120,
        render: (val: number) => (
          <Typography.Text strong>{`${(Number(val || 0) * 100).toFixed(1)}%`}</Typography.Text>
        ),
      },
      {
        title: t('ai.knowledge-bases.eval.mrr', 'MRR'),
        dataIndex: 'mrr',
        key: 'mrr',
        width: 110,
        render: (val: number) => Number(val || 0).toFixed(4),
      },
      {
        title: t('ai.knowledge-bases.eval.avgLatencyMs', '平均耗时 (ms)'),
        dataIndex: 'avgLatencyMs',
        key: 'avgLatencyMs',
        width: 130,
        render: (val: number) => `${Number(val || 0).toFixed(1)} ms`,
      },
      {
        title: t('ai.knowledge-bases.eval.passed', '通过数'),
        dataIndex: 'passedCount',
        key: 'passedCount',
        width: 130,
        render: (val: number, row) => (
          <StatusTag
            tone={val === row.totalCount && row.totalCount > 0 ? 'success' : val > 0 ? 'warning' : 'error'}
            label={`${val} / ${row.totalCount}`}
          />
        ),
      },
    ],
    [t],
  );

  const detailRows = useMemo<EvalCaseDetailRow[]>(() => {
    if (!result?.modes) return [];
    return result.modes.flatMap(summary =>
      (summary.cases ?? []).map(item => ({
        ...item,
        mode: summary.mode,
        rowKey: `${summary.mode}:${item.caseIndex}`,
      })),
    );
  }, [result]);

  const detailColumns = useMemo<ColumnsType<EvalCaseDetailRow>>(
    () => [
      {
        title: t('ai.knowledge-bases.retrieve.mode', '检索模式'),
        dataIndex: 'mode',
        key: 'mode',
        width: 112,
        render: (val: RetrievalMode) => <Tag color="geekblue">{knowledgeRetrievalModeLabel(t, val)}</Tag>,
      },
      {
        title: '#',
        dataIndex: 'caseIndex',
        key: 'caseIndex',
        width: 52,
        render: (val: number) => val + 1,
      },
      {
        title: t('ai.knowledge-bases.eval.query', '评测问题'),
        dataIndex: 'query',
        key: 'query',
        width: 220,
        ellipsis: true,
      },
      {
        title: t('ai.knowledge-bases.eval.status', '命中'),
        dataIndex: 'passed',
        key: 'passed',
        width: 88,
        render: (val: boolean) => (
          <StatusTag
            tone={val ? 'success' : 'error'}
            label={val ? t('ai.knowledge-bases.eval.hit', '命中') : t('ai.knowledge-bases.eval.miss', '未命中')}
          />
        ),
      },
      {
        title: t('ai.knowledge-bases.eval.firstHitRank', '首命中排名'),
        dataIndex: 'firstHitRank',
        key: 'firstHitRank',
        width: 100,
        render: (val: number) => (val > 0 ? `#${val}` : '—'),
      },
      {
        title: 'RR',
        dataIndex: 'reciprocalRank',
        key: 'reciprocalRank',
        width: 80,
        render: (val: number) => Number(val || 0).toFixed(4),
      },
      {
        title: t('ai.knowledge-bases.eval.latency', '延迟'),
        dataIndex: 'latencyMs',
        key: 'latencyMs',
        width: 84,
        render: (val: number) => `${val} ms`,
      },
      {
        title: t('ai.knowledge-bases.eval.retrieved', '召回数'),
        dataIndex: 'retrievedCount',
        key: 'retrievedCount',
        width: 78,
      },
      {
        title: t('ai.knowledge-bases.eval.matched', '命中关键词 / 文档'),
        key: 'matched',
        width: 240,
        render: (_: unknown, row) => {
          if (row.errorMessage) {
            return <Typography.Text type="danger">{row.errorMessage}</Typography.Text>;
          }
          const items = [
            ...(row.matchedKeywords ?? []).map(kw => ({key: `kw-${kw}`, label: kw, color: 'green'})),
            ...(row.matchedDocumentIds ?? []).map(id => ({key: `doc-${id}`, label: `doc:${id.slice(0, 8)}`, color: 'blue'})),
          ];
          if (items.length === 0) return <Typography.Text type="secondary">—</Typography.Text>;
          return (
            <Space size={[4, 4]} wrap>
              {items.map(item => (
                <Tag key={item.key} color={item.color} style={{margin: 0}}>
                  {item.label}
                </Tag>
              ))}
            </Space>
          );
        },
      },
    ],
    [t],
  );

  return (
    <ResourceDrawer
      open={open && pageSelected}
      placement="right"
      defaultWidth={1040}
      minWidth={640}
      locked={running}
      title={`${knowledgeBase?.name || ''} · ${t('ai.knowledge-bases.eval.title', 'RAG 批量召回评测')}`}
      onClose={() => {
        if (!running) onClose();
      }}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {key: 'close', sort: 0, text: t('common.close', '关闭'), disabled: running, onClick: onClose},
            {
              key: 'runEval',
              sort: 1,
              type: 'primary',
              icon: 'ExperimentOutlined',
              loading: running,
              disabled: !knowledgeBase,
              text: t('ai.knowledge-bases.eval.run', '运行评测'),
              onClick: () => void handleRunEval(),
            },
          ]}
        />
      }
    >
      <Space orientation="vertical" size={14} style={{width: '100%'}}>
        {error ? <Alert type="error" showIcon title={error} /> : null}

        <Space size={16} wrap align="center" style={{justifyContent: 'space-between', width: '100%'}}>
          <Space size={12} wrap align="center">
            <Typography.Text strong>{t('ai.knowledge-bases.retrieve.mode', '检索模式')}:</Typography.Text>
            <Checkbox.Group
              disabled={running}
              value={modes}
              onChange={vals => setModes(vals as RetrievalMode[])}
              options={[
                {label: knowledgeRetrievalModeLabel(t, 'KEYWORD'), value: 'KEYWORD'},
                {label: knowledgeRetrievalModeLabel(t, 'VECTOR'), value: 'VECTOR'},
                {label: knowledgeRetrievalModeLabel(t, 'HYBRID'), value: 'HYBRID'},
              ]}
            />
            <Space size={6} align="center">
              <Typography.Text type="secondary">Top K:</Typography.Text>
              <InputNumber
                size="small"
                min={1}
                max={50}
                style={{width: 70}}
                disabled={running}
                value={defaultTopK}
                onChange={val => setDefaultTopK(typeof val === 'number' ? val : 10)}
              />
            </Space>
            <Space size={6} align="center">
              <Typography.Text type="secondary">{t('ai.knowledge-bases.retrieve.threshold', '阈值')}:</Typography.Text>
              <InputNumber
                size="small"
                min={0}
                max={1}
                step={0.05}
                style={{width: 76}}
                disabled={running}
                value={scoreThreshold}
                onChange={val => setScoreThreshold(typeof val === 'number' ? val : 0)}
              />
            </Space>
          </Space>

          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'loadSamples',
                sort: 0,
                size: 'small',
                icon: 'ExperimentOutlined',
                disabled: running,
                text: t('ai.knowledge-bases.eval.loadSamples', '加载示例用例'),
                onClick: handleLoadSamples,
              },
              {
                key: 'addCase',
                sort: 1,
                size: 'small',
                icon: 'PlusOutlined',
                disabled: running || drafts.length >= MAX_EVAL_CASES,
                text: t('ai.knowledge-bases.eval.addCase', '新增用例'),
                onClick: handleAddDraft,
              },
            ]}
          />
        </Space>

        <Space orientation="vertical" size={8} style={{width: '100%'}}>
          {drafts.map((item, idx) => (
            <div
              key={item.id}
              style={{
                display: 'grid',
                gridTemplateColumns: '28px minmax(200px, 1.4fr) minmax(150px, 1fr) minmax(140px, 0.9fr) 74px 36px',
                gap: 8,
                alignItems: 'center',
              }}
            >
              <Typography.Text type="secondary" style={{textAlign: 'center'}}>
                #{idx + 1}
              </Typography.Text>
              <Input
                size="small"
                disabled={running}
                value={item.query}
                placeholder={t('ai.knowledge-bases.eval.queryPlaceholder', '输入评测问题')}
                onChange={e => handleUpdateDraft(item.id, {query: e.target.value})}
              />
              <Input
                size="small"
                disabled={running}
                value={item.expectedKeywordsText}
                placeholder={t('ai.knowledge-bases.eval.keywordsPlaceholder', '期望关键词（逗号分隔）')}
                onChange={e => handleUpdateDraft(item.id, {expectedKeywordsText: e.target.value})}
              />
              <Input
                size="small"
                disabled={running}
                value={item.expectedDocumentIdsText}
                placeholder={t('ai.knowledge-bases.eval.docIdsPlaceholder', '期望文档 ID（可选）')}
                onChange={e => handleUpdateDraft(item.id, {expectedDocumentIdsText: e.target.value})}
              />
              <InputNumber
                size="small"
                min={1}
                max={50}
                style={{width: '100%'}}
                disabled={running}
                placeholder="Top K"
                value={item.topK}
                onChange={val =>
                  handleUpdateDraft(item.id, {topK: typeof val === 'number' ? val : undefined})
                }
              />
              <TableActions
                appearance="row"
                selectedKeys={[item.id]}
                selectedRows={[item]}
                buttons={[
                  {
                    key: 'remove',
                    sort: 0,
                    size: 'small',
                    icon: 'DeleteOutlined',
                    iconOnly: true,
                    danger: true,
                    disabled: running,
                    text: t('table.button.delete', '移除'),
                    onClick: () => handleRemoveDraft(item.id),
                  },
                ]}
              />
            </div>
          ))}
        </Space>

        {result ? (
          <>
            <Divider style={{margin: '4px 0'}} />
            <DataTable<RagEvalModeSummary>
              rowKey="mode"
              storageKey="ai.knowledge-eval.modes"
              size="small"
              selectable={false}
              defaultOrder="provided"
              settings={false}
              cards={false}
              loading={running}
              columns={modeColumns}
              dataSource={result.modes ?? []}
              pagination={false}
              scroll={{y: 200}}
              query={{
                mode: 'local',
                scope: 'result',
                contextKey: `${result.knowledgeBaseId}:${result.totalCases}:${result.modes.length}`,
                fields: {
                  mode: {type: 'string'},
                  recallAtK: {type: 'number'},
                  mrr: {type: 'number'},
                  avgLatencyMs: {type: 'number'},
                  passedCount: {type: 'integer'},
                },
              }}
            />
            <DataTable<EvalCaseDetailRow>
              rowKey="rowKey"
              storageKey="ai.knowledge-eval.cases"
              size="small"
              selectable={false}
              defaultOrder="provided"
              loading={running}
              columns={detailColumns}
              dataSource={detailRows}
              pagination={false}
              scroll={{x: 1020, y: 320}}
              query={{
                mode: 'local',
                scope: 'result',
                contextKey: `cases:${result.knowledgeBaseId}:${detailRows.length}`,
                fields: {
                  mode: {type: 'string'},
                  query: {type: 'string'},
                  passed: {type: 'boolean'},
                  firstHitRank: {type: 'integer'},
                  reciprocalRank: {type: 'number'},
                  latencyMs: {type: 'integer'},
                  retrievedCount: {type: 'integer'},
                },
              }}
            />
          </>
        ) : null}
      </Space>
    </ResourceDrawer>
  );
}
