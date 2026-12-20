import type {StatusTone} from '@simplepoint/components/StatusTag';

export type RetrievalMode = 'VECTOR' | 'KEYWORD' | 'HYBRID';

export interface KnowledgeBaseRow {
  id: string;
  name?: string;
  code?: string;
  description?: string;
  embeddingModelId?: string;
  embeddingDimensions?: number;
  chunkSize?: number;
  chunkOverlap?: number;
  retrievalMode?: RetrievalMode;
  topK?: number;
  scoreThreshold?: number;
  vectorWeight?: number;
  keywordWeight?: number;
  enabled?: boolean;
  documentCount?: number;
  chunkCount?: number;
  createdAt?: string;
  updatedAt?: string;
}

export interface KnowledgeDocument {
  id: string;
  knowledgeBaseId?: string;
  name?: string;
  fileName?: string;
  mimeType?: string;
  fileSize?: number;
  sourceType?: 'UPLOAD' | 'TEXT' | string;
  status?: string;
  chunkCount?: number;
  processedAt?: string;
  createdAt?: string;
  errorMessage?: string;
}

export interface KnowledgeDocumentDetail extends KnowledgeDocument {
  metadataJson?: string;
  extractedText?: string;
  updatedAt?: string;
}

export interface KnowledgeChunkView {
  id: string;
  documentId: string;
  chunkIndex: number;
  content: string;
  characterCount: number;
  embeddingDimensions?: number | null;
  metadataJson?: string | null;
}

export interface SearchHit {
  chunkId: string;
  documentId: string;
  documentName?: string;
  chunkIndex?: number;
  content?: string;
  score?: number;
  vectorScore?: number;
  keywordScore?: number;
}

export interface RetrievalResult {
  query: string;
  mode: RetrievalMode;
  hits: SearchHit[];
}

export interface RagEvalCase {
  query: string;
  expectedDocumentIds?: string[];
  expectedKeywords?: string[];
  topK?: number;
}

export interface RagEvalRequest {
  cases: RagEvalCase[];
  modes?: RetrievalMode[];
  defaultTopK?: number;
  scoreThreshold?: number;
}

export interface RagEvalCaseResult {
  caseIndex: number;
  query: string;
  topK: number;
  passed: boolean;
  firstHitRank: number;
  reciprocalRank: number;
  latencyMs: number;
  retrievedCount: number;
  matchedDocumentIds: string[];
  matchedKeywords: string[];
  errorMessage?: string | null;
}

export interface RagEvalModeSummary {
  mode: RetrievalMode;
  recallAtK: number;
  mrr: number;
  avgLatencyMs: number;
  passedCount: number;
  totalCount: number;
  cases: RagEvalCaseResult[];
}

export interface RagEvalResult {
  knowledgeBaseId: string;
  knowledgeBaseName: string;
  totalCases: number;
  modes: RagEvalModeSummary[];
}

export interface EmbeddingProbeResult {
  modelId: string;
  dimensions?: number | null;
  latencyMs: number;
  status: string;
  errorMessage?: string | null;
}

export const formatBytes = (bytes?: unknown): string => {
  if (typeof bytes !== 'number' || !Number.isFinite(bytes) || bytes < 0) return '—';
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`;
};

export const scoreText = (value?: unknown): string =>
  typeof value === 'number' && Number.isFinite(value) ? value.toFixed(4) : '—';

export const documentStatusTone = (status?: string): StatusTone => {
  switch (status) {
    case 'READY':
      return 'success';
    case 'FAILED':
      return 'error';
    case 'REINDEX_FAILED':
      return 'warning';
    case 'PENDING':
    case 'PROCESSING':
    case 'REINDEXING':
      return 'processing';
    default:
      return 'neutral';
  }
};

export const isDocumentIndexing = (status?: string): boolean =>
  status === 'PENDING' || status === 'PROCESSING' || status === 'REINDEXING';

export const isDocumentFailed = (status?: string): boolean =>
  status === 'FAILED' || status === 'REINDEX_FAILED';
