import type {AnalyticsTargetPage, DashboardView} from '@simplepoint/components/DashboardDesigner/types';
import DataTable from '@simplepoint/components/DataTable';
import {
  PortalDesigner,
  PortalNavigationDrawer,
  PortalRevisionDrawer,
  fetchPortalAudienceOrganizations,
  fetchPortalCapabilities,
  fetchPortalDefinitions,
  fetchPortalTemplates,
  fetchPortalWidgetCatalog,
  parsePortalErrorEnvelope,
  type PortalAudienceOrgOptionView,
  type PortalCapabilitiesView,
  type PortalDesignerMeta,
  type PortalDocument,
  type PortalScopeType,
  type PortalSummaryView,
  type PortalTemplateView,
  type PortalWidgetDefinition,
} from '@simplepoint/components/Portal';
import TableActions from '@simplepoint/components/Table/Actions';
import {get} from '@simplepoint/shared/api/methods';
import {
  EMPTY_QUERY_SCOPE,
  getQueryScopeSnapshot,
  subscribeQueryScope,
} from '@simplepoint/shared/api/queryScope';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {usePageRetention} from '@simplepoint/shared/page/hooks';
import {DEFAULT_TABLE_PAGE_SIZE} from '@simplepoint/shared/types/pagination';
import {App, Input, Segmented, Typography} from 'antd';
import {useCallback, useEffect, useMemo, useState, useSyncExternalStore} from 'react';
import {buildPortalManageColumns} from './portalManageColumns';
import {
  buildBlankPortalMeta,
  buildDefinitionPortalMeta,
  buildTemplatePortalMeta,
  defaultStarterDocument,
  type StatusFilter,
} from './portalManageHelpers';
import {PortalTemplatePickerModal} from './PortalTemplatePickerModal';
import {usePortalManageActions} from './usePortalManageActions';

function extractErrorMessage(err: unknown, t: (key: string, fallback?: string) => string, fallback: string): string {
  const envelope = parsePortalErrorEnvelope(err);
  const key = envelope.messageKey;
  if (key) {
    return t(key, envelope.message ?? fallback);
  }
  return envelope.message ?? fallback;
}

export default function PortalManagePage() {
  const scope = useSyncExternalStore(
    subscribeQueryScope,
    getQueryScopeSnapshot,
    () => EMPTY_QUERY_SCOPE,
  );
  return <PortalManageWorkspace key={scope} scope={scope} />;
}

function PortalManageWorkspace({scope}: {scope: string}) {
  const {t, locale, ensure} = useI18n();
  const {message} = App.useApp();

  const [items, setItems] = useState<PortalSummaryView[]>([]);
  const [total, setTotal] = useState(0);
  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState(DEFAULT_TABLE_PAGE_SIZE);
  const [statusFilter, setStatusFilter] = useState<StatusFilter>('ALL');
  const [keyword, setKeyword] = useState('');
  const [loading, setLoading] = useState(true);

  const [editing, setEditing] = useState<{meta: PortalDesignerMeta; document: PortalDocument} | null>(null);
  const [catalog, setCatalog] = useState<PortalWidgetDefinition[]>([]);
  const [dashboards, setDashboards] = useState<DashboardView[]>([]);
  const [targets, setTargets] = useState<AnalyticsTargetPage[]>([]);
  const [organizations, setOrganizations] = useState<PortalAudienceOrgOptionView[]>([]);
  const [templates, setTemplates] = useState<PortalTemplateView[]>([]);
  const [templateModalOpen, setTemplateModalOpen] = useState(false);
  const [loadingTemplates, setLoadingTemplates] = useState(false);
  const [revisionTarget, setRevisionTarget] = useState<{id: string; name: string} | null>(null);
  const [navigationOpen, setNavigationOpen] = useState(false);
  const [capabilities, setCapabilities] = useState<PortalCapabilitiesView | null>(null);

  const activeScope: PortalScopeType = capabilities?.scopeType ?? 'TENANT';
  const isTenantScope = activeScope === 'TENANT';

  const extractError = useCallback(
    (err: unknown, fallback: string) => extractErrorMessage(err, t, fallback),
    [t],
  );

  useEffect(() => {
    void ensure(['portal', 'menu', 'common', 'table']);
  }, [ensure, locale]);

  useEffect(() => {
    const controller = new AbortController();
    fetchPortalCapabilities(controller.signal)
      .then(caps => {
        if (!controller.signal.aborted) setCapabilities(caps);
      })
      .catch(() => {
        if (!controller.signal.aborted) setCapabilities(null);
      });
    return () => controller.abort();
  }, [scope]);

  const loadList = useCallback(
    (signal?: AbortSignal) => {
      setLoading(true);
      fetchPortalDefinitions(
        {
          status: statusFilter === 'ALL' ? undefined : statusFilter,
          keyword: keyword.trim() || undefined,
          page,
          size: pageSize,
        },
        signal,
      )
        .then(res => {
          if (signal?.aborted) return;
          setItems(res.content ?? []);
          setTotal(res.totalElements ?? 0);
        })
        .catch(err => {
          if (!signal?.aborted) {
            message.error(extractError(err, '加载门户列表失败'));
          }
        })
        .finally(() => {
          if (!signal?.aborted) setLoading(false);
        });
    },
    [statusFilter, keyword, page, pageSize, message, extractError],
  );

  useEffect(() => {
    const controller = new AbortController();
    loadList(controller.signal);
    return () => controller.abort();
  }, [scope, loadList]);

  const loadDesignerAssets = useCallback(
    async (scopeOverride?: PortalScopeType) => {
      const targetScope = scopeOverride ?? activeScope;
      const tenantMode = targetScope === 'TENANT';
      const [catRes, orgRes, dashRes, targetRes] = await Promise.all([
        fetchPortalWidgetCatalog().catch(() => [] as PortalWidgetDefinition[]),
        tenantMode
          ? fetchPortalAudienceOrganizations().catch(() => [] as PortalAudienceOrgOptionView[])
          : Promise.resolve([] as PortalAudienceOrgOptionView[]),
        tenantMode
          ? get<DashboardView[]>('/app/analytics/dashboards', undefined, {notifyOnError: false}).catch(
              () => [] as DashboardView[],
            )
          : Promise.resolve([] as DashboardView[]),
        tenantMode
          ? get<AnalyticsTargetPage[]>('/app/analytics/targets', undefined, {notifyOnError: false}).catch(
              () => [] as AnalyticsTargetPage[],
            )
          : Promise.resolve([] as AnalyticsTargetPage[]),
      ]);
      setCatalog(catRes ?? []);
      setOrganizations(orgRes ?? []);
      setDashboards(dashRes ?? []);
      setTargets(targetRes ?? []);
    },
    [activeScope],
  );

  const {
    busyId,
    savingDesign,
    openEditDesigner,
    persistPortal,
    handlePublishRow,
    handleArchiveRow,
    handleDuplicateRow,
    handleDeleteRow,
  } = usePortalManageActions({
    t,
    extractError,
    loadList,
    loadDesignerAssets,
    onOpenEditing: setEditing,
  });

  usePageRetention(!editing && !savingDesign);

  const openNewFromTemplatePicker = async () => {
    setTemplateModalOpen(true);
    setLoadingTemplates(true);
    try {
      const [tplList] = await Promise.all([
        fetchPortalTemplates().catch(() => [] as PortalTemplateView[]),
        loadDesignerAssets(),
      ]);
      setTemplates(tplList ?? []);
    } finally {
      setLoadingTemplates(false);
    }
  };

  const openNewDesigner = async (template?: PortalTemplateView) => {
    setTemplateModalOpen(false);
    if (catalog.length === 0) {
      await loadDesignerAssets();
    }
    if (template) {
      setEditing({
        meta: buildTemplatePortalMeta(template, activeScope, locale),
        document: template.document,
      });
      return;
    }
    setEditing({
      meta: buildBlankPortalMeta(activeScope),
      document: defaultStarterDocument(activeScope),
    });
  };

  const columns = useMemo(
    () =>
      buildPortalManageColumns({
        t,
        locale,
        busyId,
        capabilities,
        onEdit: row => void openEditDesigner(row),
        onPublish: handlePublishRow,
        onArchive: handleArchiveRow,
        onOpenRevisions: setRevisionTarget,
        onDuplicate: row => void handleDuplicateRow(row),
        onDelete: handleDeleteRow,
      }),
    [t, locale, busyId, capabilities, openEditDesigner, handlePublishRow, handleArchiveRow, handleDuplicateRow, handleDeleteRow],
  );

  if (editing) {
    return (
      <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column'}}>
        <PortalDesigner
          meta={editing.meta}
          document={editing.document}
          catalog={catalog}
          dashboards={dashboards}
          targets={targets}
          organizations={organizations}
          capabilities={capabilities}
          locale={locale}
          saving={savingDesign}
          t={t}
          onSaveDraft={(meta, doc) => persistPortal(meta, doc, false)}
          onSaveAndPublish={(meta, doc) => persistPortal(meta, doc, true)}
          onRolledBack={updated => {
            setEditing({
              meta: buildDefinitionPortalMeta(updated),
              document: updated.draftDocument,
            });
            loadList();
          }}
          onCancel={() => setEditing(null)}
        />
      </div>
    );
  }

  return (
    <div style={{height: '100%', display: 'flex', flexDirection: 'column', gap: 12, padding: 16}}>
      <div style={{display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 12, flexWrap: 'wrap'}}>
        <div>
          <Typography.Title level={4} style={{margin: 0}}>
            {t('portal.manage.title', '门户配置')}
          </Typography.Title>
          <Typography.Text type="secondary" style={{fontSize: 13}}>
            {t('portal.manage.subtitle', '按角色与部门编排发布默认门户，配置展示优先级与嵌入经营分析驾驶舱')}
          </Typography.Text>
        </div>
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'refresh',
              sort: 0,
              icon: 'ReloadOutlined',
              text: t('portal.action.retry', '刷新'),
              disabled: loading,
              onClick: () => loadList(),
            },
            ...(isTenantScope && (capabilities?.manageNavigation ?? false)
              ? [
                  {
                    key: 'navigation',
                    sort: 0.5,
                    icon: 'ApartmentOutlined',
                    text: t('portal.nav.button', '目录与菜单'),
                    onClick: () => setNavigationOpen(true),
                  },
                ]
              : []),
            ...((capabilities?.manageCreate ?? true)
              ? [
                  {
                    key: 'create',
                    sort: 1,
                    icon: 'PlusOutlined',
                    type: 'primary' as const,
                    text: t('portal.action.create', '新建门户'),
                    onClick: () => void openNewFromTemplatePicker(),
                  },
                ]
              : []),
          ]}
        />
      </div>

      <div style={{display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 12, flexWrap: 'wrap'}}>
        <Segmented
          value={statusFilter}
          options={[
            {value: 'ALL', label: t('portal.status.ALL', '全部')},
            {value: 'PUBLISHED', label: t('portal.status.PUBLISHED', '已发布')},
            {value: 'DRAFT', label: t('portal.status.DRAFT', '草稿')},
            {value: 'ARCHIVED', label: t('portal.status.ARCHIVED', '已归档')},
          ]}
          onChange={val => {
            setStatusFilter(val as StatusFilter);
            setPage(0);
          }}
        />
        <Input.Search
          allowClear
          style={{width: 280}}
          placeholder={t('portal.field.name', '按门户名称或编码搜索')}
          value={keyword}
          onChange={e => {
            setKeyword(e.target.value);
            setPage(0);
          }}
        />
      </div>

      <div style={{flex: 1, minHeight: 0}}>
        <DataTable<PortalSummaryView>
          rowKey="id"
          loading={loading}
          columns={columns}
          dataSource={items}
          selectable={false}
          defaultOrder="provided"
          pagination={{
            current: page + 1,
            pageSize,
            total,
            onChange: (nextPage, nextSize) => {
              setPage(Math.max(0, nextPage - 1));
              if (nextSize) setPageSize(nextSize);
            },
          }}
        />
      </div>

      <PortalTemplatePickerModal
        open={templateModalOpen}
        loading={loadingTemplates}
        templates={templates}
        locale={locale}
        t={t}
        onSelect={tpl => void openNewDesigner(tpl)}
        onCancel={() => setTemplateModalOpen(false)}
      />

      <PortalRevisionDrawer
        open={Boolean(revisionTarget)}
        portalId={revisionTarget?.id}
        portalName={revisionTarget?.name}
        t={t}
        onClose={() => setRevisionTarget(null)}
        onRolledBack={() => loadList()}
      />

      <PortalNavigationDrawer
        open={navigationOpen}
        locale={locale}
        t={t}
        onClose={() => setNavigationOpen(false)}
        onSaved={() => loadList()}
      />
    </div>
  );
}
