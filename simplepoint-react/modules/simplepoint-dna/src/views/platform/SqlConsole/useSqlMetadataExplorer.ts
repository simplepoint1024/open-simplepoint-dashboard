import api from '@/api';
import {get, post} from '@simplepoint/shared/api/methods';
import type {TranslateFn} from '@simplepoint/shared/i18n/translator';
import {normalizePage, type Page} from '@simplepoint/shared/types/request';
import {App as AntApp} from 'antd';
import {useCallback, useEffect, useMemo, useRef, useState, type Key, type MouseEvent, type RefObject} from 'react';
import {enabledSources, sourceCodeFilter, type JdbcSourceOption} from '../JdbcDataSource/select';
import {
  normalizeMetadataTreeNodes,
  renderMetadataTreeTitle,
  replaceMetadataTreeChildren,
  type MetadataNodeType,
  type MetadataPathSegment,
  type MetadataTreeNode,
} from '../metadataTree';
import {resolveErrorMessage} from '../shared';
import type {SqlCompletionCatalog, SqlCompletionDataSource, SqlCompletionMetadataProvider, SqlCompletionPathSegment, SqlMetadataTarget} from './sqlCompletion';
import {assertConsoleResponse, buildTableSqlTemplate, quoteSqlPath, type SqlTemplateKind} from './sqlConsoleUtils';
import type {SqlEditorRef} from './SqlEditor';
import {resolveDataSourceLabel} from './sqlWorksheetState';
import type {
  BuildSqlConsolePayloadOptions,
  JdbcDataSourceOption,
  MetadataDdlResult,
  MetadataSearchHit,
  MetadataTableStructure,
  MetadataTableTarget,
  SqlExecutionMode,
} from './types';

const dataSourceConfig = api['platform.dna-data-sources'];
const metadataConfig = api['platform.dna-metadata'];

export type DdlModalState = {
  open: boolean;
  title: string;
  loading: boolean;
  ddl: MetadataDdlResult | null;
  error: string | null;
};

type UseSqlMetadataExplorerOptions = {
  aliveRef: RefObject<boolean>;
  busyRef: RefObject<boolean>;
  catalogCode?: string;
  catalogCodeRef: RefObject<string | undefined>;
  defaultSchema: string;
  editorRef: RefObject<SqlEditorRef | null>;
  executionMode: SqlExecutionMode;
  resolveNodeTypeLabel: (type: MetadataNodeType, fallback?: string | null) => string;
  setCatalogCode: (next: string | undefined | ((cur?: string) => string | undefined)) => void;
  setDefaultSchema: (next: string) => void;
  submit: (mode: 'explain' | 'query', options?: BuildSqlConsolePayloadOptions) => Promise<void>;
  t: TranslateFn;
};

const buildDataSourceTreeNodes = (
  dataSources: JdbcDataSourceOption[],
  resolveLabel: (type: MetadataNodeType, fallback?: string | null) => string,
): MetadataTreeNode[] =>
  dataSources.map(dataSource => {
    const title = resolveDataSourceLabel(dataSource);
    return {
      key: `data-source-${dataSource.id}`,
      title: renderMetadataTreeTitle('DATA_SOURCE', title, resolveLabel),
      rawTitle: title,
      type: 'DATA_SOURCE',
      path: [],
      leaf: false,
      isLeaf: false,
      loaded: false,
      dataSourceId: dataSource.id,
    };
  });

export function useSqlMetadataExplorer({
  aliveRef,
  busyRef,
  catalogCode,
  catalogCodeRef,
  defaultSchema,
  editorRef,
  executionMode,
  resolveNodeTypeLabel,
  setCatalogCode,
  setDefaultSchema,
  submit,
  t,
}: UseSqlMetadataExplorerOptions) {
  const {message} = AntApp.useApp();
  const translateRef = useRef(t);
  translateRef.current = t;

  const [dataSources, setDataSources] = useState<JdbcDataSourceOption[]>([]);
  const [schemas, setSchemas] = useState<string[]>([]);
  const [treeData, setTreeData] = useState<MetadataTreeNode[]>([]);
  const [selectedKeys, setSelectedKeys] = useState<Key[]>([]);
  const [expandedKeys, setExpandedKeys] = useState<Key[]>([]);
  const expandedKeysRef = useRef<Key[]>([]);
  expandedKeysRef.current = expandedKeys;
  const [selectedTreeNode, setSelectedTreeNode] = useState<MetadataTreeNode | null>(null);
  const [treeLoading, setTreeLoading] = useState(false);
  const [treeError, setTreeError] = useState<string | null>(null);
  const [failedTreeNode, setFailedTreeNode] = useState<MetadataTreeNode | null>(null);
  const [retryingTree, setRetryingTree] = useState(false);
  const [treeRevision, setTreeRevision] = useState(0);
  const [search, setSearch] = useState('');
  const [searchHits, setSearchHits] = useState<MetadataSearchHit[]>([]);
  const [searchLoading, setSearchLoading] = useState(false);
  const [ddlModal, setDdlModal] = useState<DdlModalState>({
    open: false,
    title: '',
    loading: false,
    ddl: null,
    error: null,
  });

  const treeGeneration = useRef(0);
  const sourceRequest = useRef<AbortController | undefined>(undefined);
  const pendingNodes = useRef(new Set<Key>());
  const tableStructureCache = useRef(new Map<string, Promise<MetadataTableStructure>>());
  const completionCatalogCache = useRef(new Map<string, Promise<SqlCompletionCatalog>>());
  const treeContainerRef = useRef<HTMLDivElement>(null);
  const treeClickTimer = useRef<number | null>(null);

  const activeDataSource = useMemo(
    () => dataSources.find(item => item.code === catalogCode),
    [catalogCode, dataSources],
  );

  const invalidateMetadata = useCallback(() => {
    tableStructureCache.current.clear();
    completionCatalogCache.current.clear();
  }, []);

  useEffect(() => {
    return () => {
      treeGeneration.current += 1;
      sourceRequest.current?.abort();
      if (treeClickTimer.current !== null) window.clearTimeout(treeClickTimer.current);
    };
  }, []);

  useEffect(() => {
    if (!activeDataSource?.id) {
      setSchemas([]);
      return;
    }
    let cancelled = false;
    void get<string[]>(`${metadataConfig.baseUrl}/${encodeURIComponent(activeDataSource.id)}/schemas`)
      .then(list => {
        if (!cancelled && Array.isArray(list)) setSchemas(list);
      })
      .catch(() => {
        if (!cancelled) setSchemas([]);
      });
    return () => {
      cancelled = true;
    };
  }, [activeDataSource?.id]);

  const loadDataSources = useCallback(async () => {
    const tr = translateRef.current;
    const generation = ++treeGeneration.current;
    sourceRequest.current?.abort();
    const abort = new AbortController();
    sourceRequest.current = abort;
    setTreeLoading(true);
    tableStructureCache.current.clear();
    completionCatalogCache.current.clear();
    setTreeError(null);
    setFailedTreeNode(null);
    try {
      const page = normalizePage(
        await get<Page<JdbcDataSourceOption>>(
          dataSourceConfig.baseUrl,
          {page: 0, size: 20, sort: 'name,asc', ...enabledSources},
          {signal: abort.signal},
        ),
        20,
      );
      if (!aliveRef.current || generation !== treeGeneration.current) return;
      const items = [...page.content];
      const currentCode = catalogCodeRef.current;
      if (currentCode && !items.some(source => source.code === currentCode)) {
        const selectedPage = normalizePage(
          await get<Page<JdbcDataSourceOption>>(
            dataSourceConfig.baseUrl,
            {page: 0, size: 1, ...sourceCodeFilter(currentCode), ...enabledSources},
            {signal: abort.signal},
          ),
        );
        if (!aliveRef.current || generation !== treeGeneration.current) return;
        items.push(...selectedPage.content);
      }
      const enabled = items.filter(
        source => source.enabled !== false && Boolean(source.code) && source.code !== '***' && source.id !== '***',
      );
      setDataSources(enabled);
      setCatalogCode(current => (enabled.some(source => source.code === current) ? current : enabled[0]?.code));
      setTreeData(buildDataSourceTreeNodes(enabled, resolveNodeTypeLabel));
      setTreeRevision(value => value + 1);
      setSelectedKeys([]);
      setExpandedKeys([]);
      setSelectedTreeNode(null);
    } catch (error) {
      if (aliveRef.current && generation === treeGeneration.current && !abort.signal.aborted) {
        setTreeError(
          resolveErrorMessage(error, tr('dna.federation.sqlConsole.page.error.loadDataSources', '数据源树加载失败')),
        );
      }
    } finally {
      if (aliveRef.current && generation === treeGeneration.current) setTreeLoading(false);
    }
  }, [aliveRef, catalogCodeRef, resolveNodeTypeLabel, setCatalogCode]);

  useEffect(() => {
    void loadDataSources();
  }, [loadDataSources]);

  const selectDataSource = useCallback(
    (code?: string, row?: JdbcSourceOption) => {
      if (busyRef.current || !code || !row?.id) return;
      setCatalogCode(code);
      setDefaultSchema('');
      setSelectedKeys([]);
      setSelectedTreeNode(null);
      setSearchHits([]);
      setDataSources(current => [...current.filter(source => source.id !== row.id).slice(-39), row]);
      setTreeData(current =>
        current.some(node => node.dataSourceId === row.id)
          ? current
          : [...current.slice(-39), ...buildDataSourceTreeNodes([row], resolveNodeTypeLabel)],
      );
    },
    [busyRef, resolveNodeTypeLabel, setCatalogCode, setDefaultSchema],
  );

  const loadChildren = useCallback(
    async (dataSourceId: string, path: MetadataPathSegment[]) => {
      const data = await post<MetadataTreeNode[]>(`${metadataConfig.baseUrl}/${dataSourceId}/children`, {path});
      assertConsoleResponse(data, translateRef.current('dna.federation.sqlConsole.page.error.loadChildren', '树节点加载失败'));
      if (!Array.isArray(data)) {
        throw new Error(translateRef.current('dna.federation.sqlConsole.page.error.loadChildren', '树节点加载失败'));
      }
      return normalizeMetadataTreeNodes(data, resolveNodeTypeLabel, {dataSourceId});
    },
    [resolveNodeTypeLabel],
  );

  const handleLoadData = useCallback(
    async (treeNode: object) => {
      const node = treeNode as MetadataTreeNode;
      if (node.isLeaf || node.loaded || !node.dataSourceId || pendingNodes.current.has(node.key)) {
        return;
      }
      const generation = treeGeneration.current;
      pendingNodes.current.add(node.key);
      try {
        const children = await loadChildren(node.dataSourceId, node.type === 'DATA_SOURCE' ? [] : node.path);
        if (aliveRef.current && generation === treeGeneration.current) {
          setTreeData(current => replaceMetadataTreeChildren(current, node.key, children));
          setTreeError(null);
          setFailedTreeNode(null);
          setExpandedKeys(keys => (keys.includes(node.key) ? keys : [...keys, node.key]));
        }
      } catch (error) {
        if (aliveRef.current && generation === treeGeneration.current) {
          setTreeError(resolveErrorMessage(error, t('dna.federation.sqlConsole.page.error.loadChildren', '树节点加载失败')));
          setFailedTreeNode(node);
          setExpandedKeys(keys => keys.filter(key => key !== node.key));
        }
        throw error;
      } finally {
        pendingNodes.current.delete(node.key);
      }
    },
    [aliveRef, loadChildren, t],
  );

  const handleSelectTreeNode = useCallback(
    (_keys: Key[], info: {node: object}) => {
      const node = info.node as MetadataTreeNode;
      setSelectedKeys([node.key]);
      setSelectedTreeNode(node);
      if (treeClickTimer.current !== null) window.clearTimeout(treeClickTimer.current);
      if (node.isLeaf) return;
      treeClickTimer.current = window.setTimeout(() => {
        treeClickTimer.current = null;
        if (expandedKeysRef.current.includes(node.key)) {
          setExpandedKeys(keys => keys.filter(key => key !== node.key));
        } else if (node.loaded) {
          setExpandedKeys(keys => (keys.includes(node.key) ? keys : [...keys, node.key]));
        } else {
          void handleLoadData(node).catch(() => undefined);
        }
      }, 220);
    },
    [handleLoadData],
  );

  const resolveMetadataTableTarget = useCallback(
    (node: MetadataTreeNode): MetadataTableTarget | null => {
      if (!node.dataSourceId || !node.path.length) return null;
      const source = dataSources.find(item => item.id === node.dataSourceId);
      if (!source?.code) return null;
      return {
        catalogCode: source.code,
        path: [source.code, ...node.path.map(segment => segment.name)],
      };
    },
    [dataSources],
  );

  const selectedTreePath = useMemo(() => {
    if (!selectedTreeNode) return null;
    const target = resolveMetadataTableTarget(selectedTreeNode);
    if (target) return quoteSqlPath(target.path);
    if (!selectedTreeNode.dataSourceId) return null;
    const dataSource = dataSources.find(item => item.id === selectedTreeNode.dataSourceId);
    const rootCode = dataSource?.code || dataSource?.name || selectedTreeNode.dataSourceId;
    if (selectedTreeNode.type === 'DATA_SOURCE') {
      return quoteSqlPath([rootCode]);
    }
    return quoteSqlPath([rootCode, ...selectedTreeNode.path.map(segment => segment.name)]);
  }, [dataSources, resolveMetadataTableTarget, selectedTreeNode]);

  const loadTableStructureByPath = useCallback(
    async (dataSourceId: string, path: readonly (MetadataPathSegment | SqlCompletionPathSegment)[]) => {
      const cacheKey = `${dataSourceId}:${JSON.stringify(path)}`;
      let request = tableStructureCache.current.get(cacheKey);
      if (!request) {
        request = post<MetadataTableStructure>(`${metadataConfig.baseUrl}/${dataSourceId}/structure`, {path}).then(
          result => {
            assertConsoleResponse(result, translateRef.current('dna.federation.sqlConsole.page.error.loadStructure', '表结构加载失败'));
            return result;
          },
        );
        tableStructureCache.current.set(cacheKey, request);
      }
      try {
        return await request;
      } catch (error) {
        tableStructureCache.current.delete(cacheKey);
        throw error;
      }
    },
    [],
  );

  const loadTableStructure = useCallback(
    async (node: MetadataTreeNode) => {
      if (!node.dataSourceId) {
        throw new Error(t('dna.federation.sqlConsole.page.error.loadStructure', '表结构加载失败'));
      }
      return loadTableStructureByPath(node.dataSourceId, node.path);
    },
    [loadTableStructureByPath, t],
  );

  const loadCompletionCatalog = useCallback(async (dataSourceId: string) => {
    let request = completionCatalogCache.current.get(dataSourceId);
    if (!request) {
      request = get<SqlCompletionCatalog>(`${metadataConfig.baseUrl}/${dataSourceId}/completion-catalog`).then(
        result => {
          assertConsoleResponse(
            result,
            translateRef.current('dna.federation.sqlConsole.page.error.loadCompletion', 'SQL 补全元数据加载失败'),
          );
          if (!Array.isArray(result.relations)) {
            throw new Error(
              translateRef.current('dna.federation.sqlConsole.page.error.loadCompletion', 'SQL 补全元数据加载失败'),
            );
          }
          return result;
        },
      );
      completionCatalogCache.current.set(dataSourceId, request);
    }
    try {
      return await request;
    } catch (error) {
      completionCatalogCache.current.delete(dataSourceId);
      throw error;
    }
  }, []);

  const completionDataSources = useMemo<SqlCompletionDataSource[]>(
    () =>
      dataSources.flatMap(source =>
        source.code
          ? [{id: source.id, code: source.code, name: source.name, databaseProductName: source.databaseProductName}]
          : [],
      ),
    [dataSources],
  );

  const sqlCompletion = useMemo<SqlCompletionMetadataProvider>(
    () => ({
      dataSources: completionDataSources,
      catalogCode,
      defaultSchema,
      loadCatalog: loadCompletionCatalog,
      loadStructure: loadTableStructureByPath,
    }),
    [catalogCode, completionDataSources, defaultSchema, loadCompletionCatalog, loadTableStructureByPath],
  );

  useEffect(() => {
    const selectedSource = completionDataSources.find(source => source.code === catalogCode);
    if (selectedSource) void loadCompletionCatalog(selectedSource.id).catch(() => undefined);
  }, [catalogCode, completionDataSources, loadCompletionCatalog]);

  const revealMetadata = useCallback(
    async (target: SqlMetadataTarget) => {
      const root = treeData.find(node => node.type === 'DATA_SOURCE' && node.dataSourceId === target.dataSourceId);
      if (!root) {
        message.error(t('dna.federation.sqlConsole.page.error.revealMetadata', '定位元数据失败'));
        return;
      }
      try {
        setSearch('');
        setSearchHits([]);
        let parent = root;
        const ancestorKeys: Key[] = [root.key];
        for (const segment of target.path) {
          let children = parent.loaded ? parent.children ?? [] : [];
          let child = children.find(node => node.type === segment.type && node.rawTitle === segment.name);
          if (!child) {
            children = await loadChildren(target.dataSourceId, parent.type === 'DATA_SOURCE' ? [] : parent.path);
            setTreeData(current => replaceMetadataTreeChildren(current, parent.key, children));
            child = children.find(node => node.type === segment.type && node.rawTitle === segment.name);
          }
          if (!child) {
            throw new Error(t('dna.federation.sqlConsole.page.error.revealMetadata', '定位元数据失败'));
          }
          parent = child;
          if (!parent.isLeaf) ancestorKeys.push(parent.key);
        }

        const selectedNode = parent;
        const source = dataSources.find(item => item.id === target.dataSourceId);
        if (source?.code) setCatalogCode(source.code);
        setSelectedKeys([selectedNode.key]);
        setSelectedTreeNode(selectedNode);
        setExpandedKeys(keys => [...new Set([...keys, ...ancestorKeys])]);
        window.requestAnimationFrame(() =>
          window.requestAnimationFrame(() => {
            treeContainerRef.current
              ?.querySelector<HTMLElement>('.ant-tree-node-selected')
              ?.scrollIntoView({block: 'nearest'});
          }),
        );
      } catch (error) {
        message.error(
          resolveErrorMessage(error, t('dna.federation.sqlConsole.page.error.revealMetadata', '定位元数据失败')),
        );
      }
    },
    [dataSources, loadChildren, message, setCatalogCode, t, treeData],
  );

  const handleRevealMetadata = useCallback((target: SqlMetadataTarget) => {
    void revealMetadata(target);
  }, [revealMetadata]);

  const handleServerSearch = useCallback(
    async (keyword: string) => {
      const trimmed = keyword.trim();
      if (!trimmed) {
        setSearchHits([]);
        return;
      }
      const targetSource = activeDataSource ?? dataSources[0];
      if (!targetSource?.id) return;
      setSearchLoading(true);
      try {
        const hits = await get<MetadataSearchHit[]>(
          `${metadataConfig.baseUrl}/${encodeURIComponent(targetSource.id)}/search-objects`,
          {keyword: trimmed, limit: 30},
        );
        if (aliveRef.current) setSearchHits(Array.isArray(hits) ? hits : []);
      } catch (error) {
        message.error(
          resolveErrorMessage(error, t('dna.federation.sqlConsole.page.error.searchObjects', '元数据搜索失败')),
        );
      } finally {
        if (aliveRef.current) setSearchLoading(false);
      }
    },
    [activeDataSource, aliveRef, dataSources, message, t],
  );

  const handleSelectSearchHit = useCallback(
    (hit: MetadataSearchHit) => {
      const targetSource = activeDataSource ?? dataSources[0];
      if (!targetSource?.code) return;
      const segments = hit.path.map(seg => seg.name);
      const statement =
        executionMode === 'NATIVE'
          ? `SELECT * FROM ${quoteSqlPath(segments)} LIMIT 100;`
          : buildTableSqlTemplate('SELECT', [targetSource.code, ...segments]);
      editorRef.current?.appendStatement(statement);
      void revealMetadata({
        dataSourceId: targetSource.id,
        path: hit.path.map(seg => ({type: seg.type as SqlCompletionPathSegment['type'], name: seg.name})),
      });
    },
    [activeDataSource, dataSources, editorRef, executionMode, revealMetadata],
  );

  const selectMetadataNode = useCallback((node: MetadataTreeNode) => {
    setSelectedKeys([node.key]);
    setSelectedTreeNode(node);
  }, []);

  const openNodeDdl = useCallback(
    async (node: MetadataTreeNode) => {
      if (!node.dataSourceId || !node.path.length) return;
      const objectName = node.path.map(p => p.name).join('.');
      setDdlModal({
        open: true,
        title: `${t('dna.federation.sqlConsole.page.context.viewDdl', '查看建表 DDL')} · ${objectName}`,
        loading: true,
        ddl: null,
        error: null,
      });
      try {
        const result = await post<MetadataDdlResult>(
          `${metadataConfig.baseUrl}/${encodeURIComponent(node.dataSourceId)}/ddl`,
          {path: node.path},
        );
        setDdlModal(prev => ({...prev, loading: false, ddl: result}));
      } catch (error) {
        setDdlModal(prev => ({
          ...prev,
          loading: false,
          error: resolveErrorMessage(error, t('dna.federation.sqlConsole.page.error.loadDdl', '读取建表 DDL 失败')),
        }));
      }
    },
    [t],
  );

  const closeDdlModal = useCallback(() => {
    setDdlModal(prev => ({...prev, open: false}));
  }, []);

  const generateTableSql = useCallback(
    async (node: MetadataTreeNode, kind: SqlTemplateKind) => {
      const target = resolveMetadataTableTarget(node);
      if (!target) return;
      selectMetadataNode(node);
      setCatalogCode(target.catalogCode);
      setDefaultSchema('');
      const messageKey = 'dna-sql-console-generate-template';
      try {
        let structure: MetadataTableStructure | undefined;
        if (kind !== 'SELECT') {
          message.open({
            key: messageKey,
            type: 'loading',
            duration: 0,
            content: t('dna.federation.sqlConsole.page.progress.generateSql', '正在读取表结构并生成 SQL...'),
          });
          structure = await loadTableStructure(node);
        }
        const sqlPath = executionMode === 'NATIVE' ? node.path.map(s => s.name) : target.path;
        editorRef.current?.appendStatement(
          buildTableSqlTemplate(kind, sqlPath, structure, {
            missingPrimaryKeyComment: t(
              'dna.federation.sqlConsole.page.template.missingPrimaryKey',
              'TODO: 执行前补充精确的过滤条件',
            ),
          }),
        );
        if (kind !== 'SELECT') {
          message.success({
            key: messageKey,
            content: t('dna.federation.sqlConsole.page.success.generateSql', 'SQL 模板已生成'),
          });
        }
      } catch (error) {
        message.error({
          key: messageKey,
          content: resolveErrorMessage(error, t('dna.federation.sqlConsole.page.error.generateSql', 'SQL 模板生成失败')),
        });
      }
    },
    [
      editorRef,
      executionMode,
      loadTableStructure,
      message,
      resolveMetadataTableTarget,
      selectMetadataNode,
      setCatalogCode,
      setDefaultSchema,
      t,
    ],
  );

  const previewTable = useCallback(
    (node: MetadataTreeNode) => {
      if (node.type !== 'TABLE' && node.type !== 'VIEW') return;
      const target = resolveMetadataTableTarget(node);
      if (!target) return;
      const sqlPath = executionMode === 'NATIVE' ? node.path.map(s => s.name) : target.path;
      const statement = buildTableSqlTemplate('SELECT', sqlPath);
      selectMetadataNode(node);
      setCatalogCode(target.catalogCode);
      setDefaultSchema('');
      editorRef.current?.appendStatement(statement);
      void submit('query', {
        catalogCode: target.catalogCode,
        executionSql: statement,
        ignoreParameters: true,
      });
    },
    [editorRef, executionMode, resolveMetadataTableTarget, selectMetadataNode, setCatalogCode, setDefaultSchema, submit],
  );

  const handleTreeNodeDoubleClick = useCallback(
    (_event: MouseEvent, node: MetadataTreeNode) => {
      if (treeClickTimer.current !== null) {
        window.clearTimeout(treeClickTimer.current);
        treeClickTimer.current = null;
      }
      previewTable(node);
    },
    [previewTable],
  );

  const retryMetadataTree = useCallback(() => {
    setRetryingTree(true);
    void (failedTreeNode ? handleLoadData(failedTreeNode) : loadDataSources())
      .catch(() => undefined)
      .finally(() => setRetryingTree(false));
  }, [failedTreeNode, handleLoadData, loadDataSources]);

  const handleSearchChange = useCallback((val: string) => {
    setSearch(val);
    if (!val.trim()) setSearchHits([]);
  }, []);

  const dismissTreeError = useCallback(() => setTreeError(null), []);

  return {
    activeDataSource,
    schemas,
    treeData,
    selectedKeys,
    expandedKeys,
    setExpandedKeys,
    selectedTreePath,
    treeLoading,
    treeError,
    dismissTreeError,
    retryingTree,
    treeRevision,
    search,
    searchHits,
    searchLoading,
    treeContainerRef,
    ddlModal,
    closeDdlModal,
    sqlCompletion,
    invalidateMetadata,
    loadDataSources,
    selectDataSource,
    handleLoadData,
    handleSelectTreeNode,
    handleTreeNodeDoubleClick,
    handleRevealMetadata,
    handleServerSearch,
    handleSelectSearchHit,
    handleSearchChange,
    selectMetadataNode,
    openNodeDdl,
    generateTableSql,
    retryMetadataTree,
  };
}
