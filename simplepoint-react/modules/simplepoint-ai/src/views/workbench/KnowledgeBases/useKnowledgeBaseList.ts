import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {get, post} from '@simplepoint/shared/api/methods';
import {normalizePage, type Page, type RawPage} from '@simplepoint/shared/types/request';
import {useCallback, useEffect, useRef, useState} from 'react';
import {localizeWorkbenchOperationError} from '../workbenchErrorCodes';
import type {KnowledgeBaseRow, KnowledgeDocument, RetrievalResult} from './types';

const KB_PAGE_SIZE = 20;

export const EMPTY_DOCUMENTS_PAGE: Page<KnowledgeDocument> = {
  content: [],
  page: {number: 0, size: 50, totalElements: 0, totalPages: 0},
};

export function defaultKbFormValues(): Record<string, unknown> {
  return {
    retrievalMode: 'KEYWORD',
    chunkSize: 1000,
    chunkOverlap: 150,
    topK: 10,
    scoreThreshold: 0,
    vectorWeight: 0.7,
    keywordWeight: 0.3,
    enabled: true,
  };
}

export function useKnowledgeBaseList({
  baseUrl,
  pageSelected,
  t,
  onError,
}: {
  baseUrl: string;
  pageSelected: boolean;
  t: (key: string, fallback?: string) => string;
  onError: (msg: string) => void;
}) {
  const [keyword, setKeyword] = useState('');
  const [debouncedKeyword, setDebouncedKeyword] = useState('');
  const [kbItems, setKbItems] = useState<KnowledgeBaseRow[]>([]);
  const [kbTotal, setKbTotal] = useState(0);
  const [kbPage, setKbPage] = useState(0);
  const [kbHasMore, setKbHasMore] = useState(false);
  const [kbLoading, setKbLoading] = useState(false);
  const [kbLoadingMore, setKbLoadingMore] = useState(false);
  const [selectedKb, setSelectedKb] = useState<KnowledgeBaseRow | null>(null);
  const kbFetchSeq = useRef(0);

  useEffect(() => {
    const timer = window.setTimeout(() => setDebouncedKeyword(keyword.trim()), 260);
    return () => window.clearTimeout(timer);
  }, [keyword]);

  const fetchKbPage = useCallback(
    async (pageNum: number, append: boolean, searchTerm: string) => {
      const seq = ++kbFetchSeq.current;
      if (append) setKbLoadingMore(true);
      else setKbLoading(true);
      try {
        const raw = await get<RawPage<KnowledgeBaseRow>>(baseUrl, {
          page: pageNum,
          size: KB_PAGE_SIZE,
          sort: 'createdAt,desc',
          ...(searchTerm ? {name: `like:${searchTerm}`} : {}),
        });
        if (seq !== kbFetchSeq.current) return;
        const normalized = normalizePage(raw);
        setKbTotal(normalized.page.totalElements);
        setKbPage(pageNum);
        setKbHasMore(pageNum + 1 < normalized.page.totalPages);
        setKbItems(prev => {
          const next = append
            ? [...prev, ...normalized.content.filter(item => !prev.some(p => p.id === item.id))]
            : normalized.content;
          setSelectedKb(curr => {
            if (curr) {
              const refreshed = next.find(item => item.id === curr.id);
              if (refreshed) return refreshed;
            }
            return next[0] ?? null;
          });
          return next;
        });
      } catch (err) {
        if (seq === kbFetchSeq.current) {
          onError(
            localizeWorkbenchOperationError(t, err, {
              key: 'ai.error.operationFailed',
              fallback: '知识库列表加载失败',
            }),
          );
        }
      } finally {
        if (seq === kbFetchSeq.current) {
          setKbLoading(false);
          setKbLoadingMore(false);
        }
      }
    },
    [baseUrl, onError, t],
  );

  useEffect(() => {
    if (!pageSelected) return;
    void fetchKbPage(0, false, debouncedKeyword);
  }, [debouncedKeyword, fetchKbPage, pageSelected]);

  const refreshKbList = useCallback(() => {
    void fetchKbPage(0, false, debouncedKeyword);
  }, [debouncedKeyword, fetchKbPage]);

  const loadMoreKbs = useCallback(() => {
    if (kbLoading || kbLoadingMore || !kbHasMore) return;
    void fetchKbPage(kbPage + 1, true, debouncedKeyword);
  }, [debouncedKeyword, fetchKbPage, kbHasMore, kbLoading, kbLoadingMore, kbPage]);

  return {
    keyword,
    setKeyword,
    kbItems,
    kbTotal,
    kbHasMore,
    kbLoading,
    kbLoadingMore,
    selectedKb,
    setSelectedKb,
    refreshKbList,
    loadMoreKbs,
  };
}

export function useKbRetrieve({
  baseUrl,
  t,
  onEmpty,
}: {
  baseUrl: string;
  t: (key: string, fallback?: string) => string;
  onEmpty: (msg: string) => void;
}) {
  const [retrieveOpen, setRetrieveOpen] = useState(false);
  const [retrieveTargetKb, setRetrieveTargetKb] = useState<KnowledgeBaseRow | null>(null);
  const [retrieveValues, setRetrieveValues] = useState<Record<string, unknown>>({});
  const [retrieving, setRetrieving] = useState(false);
  const [retrieveResult, setRetrieveResult] = useState<RetrievalResult | null>(null);
  const [retrieveError, setRetrieveError] = useState('');

  const openRetrieveForKb = useCallback((kb: KnowledgeBaseRow) => {
    setRetrieveTargetKb(kb);
    setRetrieveResult(null);
    setRetrieveError('');
    setRetrieveValues({
      query: '',
      mode: kb.retrievalMode || 'KEYWORD',
      topK: kb.topK ?? 10,
      scoreThreshold: kb.scoreThreshold ?? 0,
    });
    setRetrieveOpen(true);
  }, []);

  const handleRetrieve = useCallback(
    async (values: Record<string, unknown>) => {
      if (!retrieveTargetKb) return;
      setRetrieving(true);
      setRetrieveError('');
      try {
        const res = await post<RetrievalResult>(
          `${baseUrl}/${encodeURIComponent(retrieveTargetKb.id)}/retrieve`,
          values,
          {notifyOnError: false},
        );
        setRetrieveResult(res);
        if (!res.hits?.length) {
          onEmpty(t('ai.knowledge-bases.retrieve.empty', '没有找到达到相关度要求的内容'));
        }
      } catch (err) {
        setRetrieveError(resolveApiErrorMessage(err, t('ai.knowledge-bases.error.retrieve', '知识检索失败')));
      } finally {
        setRetrieving(false);
      }
    },
    [baseUrl, onEmpty, retrieveTargetKb, t],
  );

  return {
    retrieveOpen,
    setRetrieveOpen,
    retrieveTargetKb,
    retrieveValues,
    setRetrieveValues,
    retrieving,
    retrieveResult,
    retrieveError,
    openRetrieveForKb,
    handleRetrieve,
  };
}
