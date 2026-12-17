import type {AnalyticsTargetPage, DashboardView} from '@simplepoint/components/DashboardDesigner/types';
import {
  PortalDesigner,
  PortalNavigationDrawer,
  PortalRevisionDrawer,
  fetchPortalAudienceOrganizations,
  fetchPortalCapabilities,
  fetchPortalTemplates,
  fetchPortalWidgetCatalog,
  parsePortalErrorEnvelope,
  resolvePortalText,
  type PortalAudienceOrgOptionView,
  type PortalCapabilitiesView,
  type PortalDesignerMeta,
  type PortalDocument,
  type PortalScopeType,
  type PortalSummaryView,
  type PortalTemplateView,
  type PortalWidgetDefinition,
} from '@simplepoint/components/Portal';
import SimpleTable from '@simplepoint/components/SimpleTable';
import {hasRecordIdentity} from '@simplepoint/components/SimpleTable/recordIdentity';
import type {TableButtonProps} from '@simplepoint/components/Table';
import {get} from '@simplepoint/shared/api/methods';
import {scopedQueryKey} from '@simplepoint/shared/api/queryScope';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {useSchema, type TableSchema} from '@simplepoint/shared/hooks/useSchema';
import {usePageRetention} from '@simplepoint/shared/page/hooks';
import {useQueryClient} from '@tanstack/react-query';
import {useCallback, useEffect, useMemo, useState, type Key} from 'react';
import {
  buildPortalManageColumnOverrides,
  enrichPortalTableSchema,
} from './portalManageColumns';
import {
  buildBlankPortalMeta,
  buildDefinitionPortalMeta,
  buildTemplatePortalMeta,
  defaultStarterDocument,
} from './portalManageHelpers';
import {PortalTemplatePickerModal} from './PortalTemplatePickerModal';
import {usePortalManageActions} from './usePortalManageActions';

const PAGE_BASE_URL = '/common/portal/definitions/page';
const TABLE_NAME = 'portal-manage';
const I18N_NAMESPACES = ['portal', 'table', 'common'];

function extractErrorMessage(
  err: unknown,
  t: (key: string, fallback?: string) => string,
  fallback: string,
): string {
  const envelope = parsePortalErrorEnvelope(err);
  const key = envelope.messageKey;
  if (key) {
    return t(key, envelope.message ?? fallback);
  }
  return envelope.message ?? fallback;
}

export default function PortalManagePage() {
  return <PortalManageWorkspace key={JSON.stringify(useQueryScope())} />;
}

function PortalManageWorkspace() {
  const {t, locale, ensure} = useI18n();
  const queryScope = useQueryScope();
  const queryClient = useQueryClient();
  const operation = useOperationScope(PAGE_BASE_URL);
  const permissions = useSchema(PAGE_BASE_URL, {staleTime: 30_000, retry: false});

  const [editing, setEditing] = useState<{
    meta: PortalDesignerMeta;
    document: PortalDocument;
  } | null>(null);
  const [catalog, setCatalog] = useState<PortalWidgetDefinition[]>([]);
  const [dashboards, setDashboards] = useState<DashboardView[]>([]);
  const [targets, setTargets] = useState<AnalyticsTargetPage[]>([]);
  const [organizations, setOrganizations] = useState<PortalAudienceOrgOptionView[]>([]);
  const [templates, setTemplates] = useState<PortalTemplateView[]>([]);
  const [templateDrawerOpen, setTemplateDrawerOpen] = useState(false);
  const [loadingTemplates, setLoadingTemplates] = useState(false);
  const [revisionTarget, setRevisionTarget] = useState<{id: string; name: string} | null>(null);
  const [navigationOpen, setNavigationOpen] = useState(false);
  const [capabilities, setCapabilities] = useState<PortalCapabilitiesView | null>(null);

  const activeScope: PortalScopeType = capabilities?.scopeType ?? 'TENANT';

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
  }, []);

  const refreshTable = useCallback(async () => {
    await queryClient.invalidateQueries({
      queryKey: scopedQueryKey(queryScope, [PAGE_BASE_URL, TABLE_NAME]),
    });
  }, [queryClient, queryScope]);

  const hasButtonPermission = useCallback(
    (key: string) =>
      !permissions.error && Boolean(permissions.data?.buttons?.some(button => button.key === key)),
    [permissions.data, permissions.error],
  );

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
          ? get<DashboardView[]>('/app/analytics/dashboards', undefined, {
              notifyOnError: false,
            }).catch(() => [] as DashboardView[])
          : Promise.resolve([] as DashboardView[]),
        tenantMode
          ? get<AnalyticsTargetPage[]>('/app/analytics/targets', undefined, {
              notifyOnError: false,
            }).catch(() => [] as AnalyticsTargetPage[])
          : Promise.resolve([] as AnalyticsTargetPage[]),
      ]);
      if (!operation.current()) return;
      setCatalog(catRes ?? []);
      setOrganizations(orgRes ?? []);
      setDashboards(dashRes ?? []);
      setTargets(targetRes ?? []);
    },
    [activeScope, operation],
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
    refreshTable,
    loadDesignerAssets,
    onOpenEditing: setEditing,
  });

  const hasActiveOverlay =
    Boolean(editing) || templateDrawerOpen || Boolean(revisionTarget) || navigationOpen;
  const busy = Boolean(busyId) || savingDesign;
  usePageRetention(!hasActiveOverlay && !busy, hasActiveOverlay || busy);

  const closeAllOverlays = useCallback(() => {
    setTemplateDrawerOpen(false);
    setRevisionTarget(null);
    setNavigationOpen(false);
    setEditing(null);
  }, []);

  const openNewFromTemplatePicker = useCallback(async () => {
    if (
      !operation.current() ||
      !operation.isSelected() ||
      hasActiveOverlay ||
      busy ||
      !hasButtonPermission('add')
    ) {
      return;
    }
    setTemplateDrawerOpen(true);
    setLoadingTemplates(true);
    try {
      const [tplList] = await Promise.all([
        fetchPortalTemplates().catch(() => [] as PortalTemplateView[]),
        loadDesignerAssets(),
      ]);
      if (operation.current()) {
        setTemplates(tplList ?? []);
      }
    } finally {
      if (operation.current()) {
        setLoadingTemplates(false);
      }
    }
  }, [busy, hasActiveOverlay, hasButtonPermission, loadDesignerAssets, operation]);

  const openNewDesigner = useCallback(
    async (template?: PortalTemplateView) => {
      setTemplateDrawerOpen(false);
      if (catalog.length === 0) {
        await loadDesignerAssets();
      }
      if (!operation.current()) return;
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
    },
    [activeScope, catalog.length, loadDesignerAssets, locale, operation],
  );

  const schemaTransform = useCallback(
    (schema: TableSchema) =>
      enrichPortalTableSchema(schema, {
        draft: t('portal.status.DRAFT', '草稿'),
        published: t('portal.status.PUBLISHED', '已发布'),
        archived: t('portal.status.ARCHIVED', '已归档'),
      }),
    [t],
  );

  const columnOverrides = useMemo(
    () => buildPortalManageColumnOverrides({t, locale}),
    [t, locale],
  );

  const customButtonEvents = useMemo(
    () => ({
      add: () => {
        void openNewFromTemplatePicker();
      },
      navigation: () => {
        if (
          operation.current() &&
          operation.isSelected() &&
          !hasActiveOverlay &&
          !busy &&
          hasButtonPermission('navigation')
        ) {
          setNavigationOpen(true);
        }
      },
      edit: (_keys: Key[], rows: PortalSummaryView[]) => {
        if (
          rows.length === 1 &&
          hasRecordIdentity(rows[0]) &&
          hasButtonPermission('edit') &&
          !busy
        ) {
          void openEditDesigner(rows[0]);
        }
      },
      publish: (_keys: Key[], rows: PortalSummaryView[]) => {
        if (
          rows.length === 1 &&
          hasRecordIdentity(rows[0]) &&
          rows[0].status !== 'PUBLISHED' &&
          hasButtonPermission('publish') &&
          !busy
        ) {
          handlePublishRow(rows[0]);
        }
      },
      archive: (_keys: Key[], rows: PortalSummaryView[]) => {
        if (
          rows.length === 1 &&
          hasRecordIdentity(rows[0]) &&
          rows[0].status === 'PUBLISHED' &&
          hasButtonPermission('archive') &&
          !busy
        ) {
          handleArchiveRow(rows[0]);
        }
      },
      revisions: (_keys: Key[], rows: PortalSummaryView[]) => {
        if (
          rows.length === 1 &&
          hasRecordIdentity(rows[0]) &&
          hasButtonPermission('revisions') &&
          !busy
        ) {
          setRevisionTarget({
            id: rows[0].id,
            name: resolvePortalText(rows[0].nameLocalization, rows[0].name, locale),
          });
        }
      },
      duplicate: (_keys: Key[], rows: PortalSummaryView[]) => {
        if (
          rows.length === 1 &&
          hasRecordIdentity(rows[0]) &&
          hasButtonPermission('duplicate') &&
          !busy
        ) {
          void handleDuplicateRow(rows[0]);
        }
      },
      delete: (_keys: Key[], rows: PortalSummaryView[]) => {
        if (
          rows.length === 1 &&
          hasRecordIdentity(rows[0]) &&
          hasButtonPermission('delete') &&
          !busy
        ) {
          handleDeleteRow(rows[0]);
        }
      },
    }),
    [
      busy,
      handleArchiveRow,
      handleDeleteRow,
      handleDuplicateRow,
      handlePublishRow,
      hasActiveOverlay,
      hasButtonPermission,
      locale,
      openEditDesigner,
      openNewFromTemplatePicker,
      operation,
    ],
  );

  const isButtonVisible = useCallback((button: TableButtonProps, rows: PortalSummaryView[]) => {
    if (rows.length === 1) {
      if (button.key === 'publish') {
        return rows[0].status !== 'PUBLISHED';
      }
      if (button.key === 'archive') {
        return rows[0].status === 'PUBLISHED';
      }
    }
    return true;
  }, []);

  const isButtonDisabled = useCallback(
    (button: TableButtonProps, _keys: Key[], rows: PortalSummaryView[]) => {
      if (
        hasActiveOverlay ||
        busy ||
        !operation.selected ||
        permissions.error ||
        !permissions.data
      ) {
        return true;
      }
      if (button.key === 'add' || button.key === 'navigation') {
        return false;
      }
      if (rows.length !== 1 || !hasRecordIdentity(rows[0])) {
        return true;
      }
      if (button.key === 'publish') {
        return rows[0].status === 'PUBLISHED';
      }
      if (button.key === 'archive') {
        return rows[0].status !== 'PUBLISHED';
      }
      return false;
    },
    [busy, hasActiveOverlay, operation.selected, permissions.data, permissions.error],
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
            void refreshTable();
          }}
          onCancel={() => setEditing(null)}
        />
      </div>
    );
  }

  return (
    <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column'}}>
      <SimpleTable<PortalSummaryView>
        baseUrl={PAGE_BASE_URL}
        name={TABLE_NAME}
        storageKey="common.portal-manage"
        i18nNamespaces={I18N_NAMESPACES}
        schemaStaleTime={30_000}
        rowActions
        allowTabEviction={!hasActiveOverlay && !busy}
        schemaTransform={schemaTransform}
        columnOverrides={columnOverrides}
        customButtonEvents={customButtonEvents}
        isButtonVisible={isButtonVisible}
        isButtonDisabled={isButtonDisabled}
        rowSelection={{isRowSelectable: () => !hasActiveOverlay && !busy}}
        onReadAccessDenied={closeAllOverlays}
      />

      <PortalTemplatePickerModal
        open={templateDrawerOpen}
        loading={loadingTemplates}
        templates={templates}
        locale={locale}
        t={t}
        onSelect={tpl => void openNewDesigner(tpl)}
        onCancel={() => setTemplateDrawerOpen(false)}
      />

      <PortalRevisionDrawer
        open={Boolean(revisionTarget)}
        portalId={revisionTarget?.id}
        portalName={revisionTarget?.name}
        t={t}
        onClose={() => setRevisionTarget(null)}
        onRolledBack={() => void refreshTable()}
      />

      <PortalNavigationDrawer
        open={navigationOpen}
        locale={locale}
        t={t}
        onClose={() => setNavigationOpen(false)}
        onSaved={() => void refreshTable()}
      />
    </div>
  );
}
