import ApplicationDetails, {type ActiveFormDesigner} from './ApplicationDetails';
import {ExportApplicationModal, ImportApplicationModal, RebindApplicationModal} from './ApplicationBundleModals';
import {applicationsUrl as endpoint, type ApplicationDetail, type ApplicationSummary, type Permissions} from './model';
import {localizedTextSchema, localizedDraft} from '@simplepoint/shared/i18n/localizedSchema';
import {resolveLocalizedText, type LocalizedText} from '@simplepoint/shared/i18n/localizedText';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import DataTable from '@simplepoint/components/DataTable';
import {useRemoteList} from '@simplepoint/components/DataTable/useRemoteList';
import PluginExtensionDesigner from '@simplepoint/components/PluginExtensionDesigner/Lazy';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import TableActions from '@simplepoint/components/Table/Actions';
import DeleteConfirmation from '@simplepoint/components/Table/DeleteConfirmation';
import SForm from '@simplepoint/components/SForm/Lazy';
import type {SFormHandle} from '@simplepoint/components/SForm';
import {get, post, useData} from '@simplepoint/shared/api/methods';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {useOwnedData} from '@simplepoint/shared/hooks/useOwnedData';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {usePageRetention} from '@simplepoint/shared/page/hooks';
import {request, resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {Alert, App, Modal, Space, Spin, Tag} from 'antd';
import type {ColumnsType} from 'antd/es/table';
import {lazy, Suspense, useCallback, useEffect, useMemo, useRef, useState} from 'react';

const FormEditor = lazy(() => import('./forms/FormEditor'));

type CreateApplicationValues = {
  name: string;
  description?: string;
  mainPageName: string;
  navigationGroup?: boolean;
  nameLocalization?: LocalizedText;
  mainPageNameLocalization?: LocalizedText;
};
type DeleteTarget = {
  rows: {id: string; name: string; updatedAt: string}[];
  removal?: {applicationId: string; expectedUpdatedAt: string; id: string}[];
};
type Removal = {applicationId: string; id: string; phase: 'STORAGE' | 'AUTHORIZATION' | 'COMPLETED'};

export default function Workbench() {
  const scope = useQueryScope();
  return <WorkbenchSession key={JSON.stringify(scope)} />;
}

function WorkbenchSession() {
  const {t, ensure, locale} = useI18n();
  const {message} = App.useApp();
  const operation = useOperationScope();
  const appForm = useRef<SFormHandle>(null);
  const [applicationValues, setApplicationValues] = useState<Partial<CreateApplicationValues>>({});
  const [createOpen, setCreateOpen] = useState(false);
  const [saving, setSaving] = useState(false);
  const savingRef = useRef(false);
  const [detailId, setDetailId] = useState<string>();
  const [writeError, setWriteError] = useState('');
  const [dirty, setDirty] = useState(false);
  const [discard, setDiscard] = useState(false);
  const [selectedApplications, setSelectedApplications] = useState<ApplicationSummary[]>([]);
  const [deleteTarget, setDeleteTarget] = useState<DeleteTarget>();
  const [deleteError, setDeleteError] = useState('');
  const [removals, setRemovals] = useState<Removal[]>([]);
  const [exportTarget, setExportTarget] = useState<ApplicationSummary>();
  const [rebindTarget, setRebindTarget] = useState<ApplicationSummary>();
  const [importOpen, setImportOpen] = useState(false);
  const [extensionDesignerOpen, setExtensionDesignerOpen] = useState(false);
  const [extensionDesignerBusy, setExtensionDesignerBusy] = useState(false);
  const [activeFormDesigner, setActiveFormDesigner] = useState<ActiveFormDesigner>();
  const locked =
    operation.busy ||
    createOpen ||
    !!detailId ||
    !!activeFormDesigner ||
    !!deleteTarget ||
    !!exportTarget ||
    !!rebindTarget ||
    importOpen ||
    extensionDesignerOpen;
  usePageRetention(
    !locked,
    createOpen ||
      operation.busy ||
      !!activeFormDesigner ||
      !!deleteTarget ||
      !!exportTarget ||
      !!rebindTarget ||
      importOpen ||
      extensionDesignerOpen ||
      extensionDesignerBusy,
  );

  useEffect(() => {
    void ensure(['app-workbench', 'plugins']);
  }, [ensure, locale]);

  const permissionsQuery = useData(
    ['app', 'permissions'],
    ({signal}) => get<Permissions>(endpoint + '/permissions', undefined, {signal}),
    {retry: false, staleTime: 30_000},
  );
  const permissions = permissionsQuery.data;
  const capability = useOwnedData(
    ['app', 'application-removal-capability'],
    ({signal}) => get<{enabled: boolean}>(endpoint + '/removals/capability', undefined, {signal, notifyOnError: false}),
    {enabled: permissions?.canDeleteApplication === true, retry: false, staleTime: 30_000},
  );
  const hasRemoval = capability.data?.enabled === true;
  const canRemove = useCallback(
    (row: ApplicationSummary) => row.status === 'DRAFT' || (hasRemoval && row.status === 'OFFLINE'),
    [hasRemoval],
  );
  const table = useRemoteList<ApplicationSummary>(endpoint, operation.selected);
  const error = !!table.error;
  const load = table.refresh;
  const progress = useOwnedData(
    ['app', 'application-removals', removals.map((row) => row.id)],
    ({signal}) =>
      get<Removal[]>(
        endpoint + '/removals',
        {applicationIds: removals.map((row) => row.applicationId)},
        {signal, notifyOnError: false},
      ),
    {
      enabled: removals.length > 0 && operation.selected,
      retry: false,
      refetchInterval: (query) =>
        query.state.data?.length === removals.length && query.state.data.every((row) => row.phase === 'COMPLETED')
          ? false
          : 2000,
    },
  );
  const removed = (progress.data ?? removals).filter((row) => row.phase === 'COMPLETED').length;
  const complete = removals.length > 0 && removed === removals.length;
  useEffect(() => {
    if (complete) void load();
  }, [complete, load]);
  const refresh = useCallback(() => {
    void load();
  }, [load]);
  const openDetail = useCallback(
    (id: string) => {
      if (!locked && operation.isSelected() && !error && id) setDetailId(id);
    },
    [locked, operation.isSelected, error],
  );
  const chooseDelete = useCallback(
    (target: DeleteTarget) => {
      if (!operation.isSelected() || operation.isBusy()) return;
      setDeleteError('');
      setDeleteTarget(target);
    },
    [operation.isSelected, operation.isBusy],
  );
  const chooseApplications = useCallback(
    (rows: ApplicationSummary[]) => {
      if (!rows.every(canRemove)) return;
      chooseDelete({
        rows: rows.map((row) => ({
          ...row,
          name: resolveLocalizedText(row.nameLocalization, locale, undefined, 'TENANT', row.name).text,
        })),
        removal: hasRemoval
          ? rows.map((row) => ({applicationId: row.id, expectedUpdatedAt: row.updatedAt, id: crypto.randomUUID()}))
          : undefined,
      });
    },
    [canRemove, chooseDelete, hasRemoval, locale],
  );

  const confirmDelete = async () => {
    if (!deleteTarget || permissionsQuery.error || !permissions?.canDeleteApplication) return;
    const controller = operation.begin();
    if (!controller) return;
    setDeleteError('');
    try {
      const accepted = deleteTarget.removal
        ? await post<Removal[]>(endpoint + '/removals', deleteTarget.removal, {
            signal: controller.signal,
            notifyOnError: false,
          })
        : await request<void>(endpoint, {
            method: 'DELETE',
            json: deleteTarget.rows.map((row) => ({id: row.id, expectedUpdatedAt: row.updatedAt})),
            signal: controller.signal,
            notifyOnError: false,
          });
      if (!operation.current(controller.signal)) return;
      if (accepted) setRemovals(accepted);
      setDeleteTarget(undefined);
      setSelectedApplications([]);
      await load();
      if (!accepted && operation.current(controller.signal)) message.success(t('table.deleteSuccess', '删除成功'));
    } catch (cause) {
      if (operation.current(controller.signal)) {
        setDeleteError(resolveApiErrorMessage(cause, t('app.deleteFailed', '删除失败')));
      }
    } finally {
      operation.finish(controller);
    }
  };

  const closeDraft = (force = false) => {
    if (savingRef.current || !operation.isSelected()) return;
    if (dirty && !force) {
      setDiscard(true);
      return;
    }
    setDiscard(false);
    setDirty(false);
    setWriteError('');
    setCreateOpen(false);
    setApplicationValues({});
  };

  const createApplication = async (values: CreateApplicationValues) => {
    if (!createOpen || !permissions?.canCreateApplication || permissionsQuery.error || savingRef.current || error)
      return;
    const controller = operation.begin();
    if (!controller) return;
    setWriteError('');
    savingRef.current = true;
    setSaving(true);
    try {
      const created = await post<ApplicationDetail>(
        endpoint,
        {
          ...values,
          name: values.nameLocalization?.defaultValue ?? values.name,
          mainPageName: values.mainPageNameLocalization?.defaultValue ?? values.mainPageName,
        },
        {notifyOnError: false, signal: controller.signal},
      );
      if (!operation.current(controller.signal)) return;
      setCreateOpen(false);
      setApplicationValues({});
      setDirty(false);
      setDetailId(created.application.id);
      await load();
      message.success(t('app.application.created', '应用已创建'));
    } catch (cause) {
      if (operation.current(controller.signal))
        setWriteError(resolveApiErrorMessage(cause, t('app.application.createFailed', '创建应用失败')));
    } finally {
      savingRef.current = false;
      operation.finish(controller);
      if (operation.current()) setSaving(false);
    }
  };

  const statusTag = (status: ApplicationSummary['status']) =>
    status === 'DELETING' ? (
      <Tag color="processing">{t('app.application.deleting', '删除中')}</Tag>
    ) : status === 'OFFLINING' ? (
      <Tag color="processing">{t('app.resource.offlining', '下线中')}</Tag>
    ) : status === 'OFFLINE' ? (
      <Tag>{t('app.resource.offline', '已下线')}</Tag>
    ) : status !== 'DRAFT' && status !== 'PUBLISHED' ? (
      '—'
    ) : (
      <Tag color={status === 'PUBLISHED' ? 'green' : 'default'}>
        {status === 'PUBLISHED' ? t('app.status.published', '已发布') : t('app.status.draft', '草稿')}
      </Tag>
    );

  const columns: ColumnsType<ApplicationSummary> = useMemo(
    () => [
      {
        title: t('app.application.name', '应用名称'),
        dataIndex: 'name',
        key: 'name',
        render: (name: string, row) =>
          resolveLocalizedText(row.nameLocalization, locale, undefined, 'TENANT', name).text,
      },
      {
        title: t('app.application.description', '说明'),
        dataIndex: 'description',
        key: 'description',
        ellipsis: true,
        render: (value?: string) => value || '—',
      },
      {
        title: t('app.application.mainPage', '主页面'),
        dataIndex: 'mainPageName',
        key: 'mainPageName',
        width: 180,
        render: (name: string, row) =>
          resolveLocalizedText(row.mainPageNameLocalization, locale, undefined, 'TENANT', name).text,
      },
      {
        title: t('app.application.attachedPages', '附属页面'),
        dataIndex: 'attachedPageCount',
        key: 'attachedPageCount',
        width: 120,
      },
      {title: t('app.application.status', '状态'), dataIndex: 'status', key: 'status', width: 110, render: statusTag},
      {
        title: t('app.application.updatedAt', '更新时间'),
        dataIndex: 'updatedAt',
        key: 'updatedAt',
        width: 190,
        render: (value: string) => (value ? formatDateTime(value, locale) : '—'),
      },
      {
        title: t('app.application.actions', '操作'),
        key: 'actions',
        width: 296,
        render: (_, record) => (
          <TableActions<ApplicationSummary>
            appearance="row"
            selectedKeys={[record.id]}
            selectedRows={[record]}
            buttons={[
              {key: 'view', sort: 0, text: t('app.application.view', '查看'), argumentMinSize: 1, argumentMaxSize: 1},
              ...(permissions?.canExportApplication && !permissionsQuery.error
                ? [
                    {
                      key: 'export',
                      sort: 1,
                      icon: 'DownloadOutlined',
                      text: t('app.bundle.export', '导出'),
                      argumentMinSize: 1,
                      argumentMaxSize: 1,
                      disabled: record.status === 'DELETING',
                    },
                  ]
                : []),
              ...(permissions?.canImportApplication && !permissionsQuery.error
                ? [
                    {
                      key: 'rebind',
                      sort: 2,
                      icon: 'LinkOutlined',
                      text: t('app.bundle.rebindAction', '自动重绑'),
                      argumentMinSize: 1,
                      argumentMaxSize: 1,
                      disabled: record.status === 'DELETING',
                    },
                  ]
                : []),
              ...(permissions?.canDeleteApplication && !permissionsQuery.error
                ? [
                    {
                      key: 'delete',
                      sort: 3,
                      danger: true,
                      argumentMinSize: 1,
                      argumentMaxSize: 1,
                      disabled: !canRemove(record),
                    },
                  ]
                : []),
            ]}
            isButtonDisabled={() => locked || error || !operation.selected}
            onButtonEvents={{
              view: () => openDetail(record.id),
              export: () => {
                if (!locked && operation.isSelected() && !error && record.status !== 'DELETING')
                  setExportTarget(record);
              },
              rebind: () => {
                if (!locked && operation.isSelected() && !error && record.status !== 'DELETING')
                  setRebindTarget(record);
              },
              delete: () => chooseApplications([record]),
            }}
          />
        ),
      },
    ],
    [
      locale,
      openDetail,
      chooseApplications,
      canRemove,
      t,
      locked,
      error,
      operation.selected,
      operation.isSelected,
      permissions?.canDeleteApplication,
      permissions?.canExportApplication,
      permissions?.canImportApplication,
      permissionsQuery.error,
    ],
  );

  if (activeFormDesigner) {
    const formPages = activeFormDesigner.pages.filter((page) => page.formId === activeFormDesigner.form.id);
    const runtimePages = formPages.filter((page) => page.status === 'PUBLISHED' && page.canOpen && page.runtimePath);
    const publishedTargets = activeFormDesigner.pages.filter(
      (page) => page.formId && page.canOpen && page.status === 'PUBLISHED',
    );
    return (
      <section className="app-form-fullscreen-workspace">
        <Suspense
          fallback={
            <div className="app-form-fullscreen-loading">
              <Spin size="large" />
            </div>
          }
        >
          <FormEditor
            key={`${activeFormDesigner.applicationId}:${activeFormDesigner.form.id}`}
            applicationId={activeFormDesigner.applicationId}
            applicationName={activeFormDesigner.applicationName}
            form={activeFormDesigner.form}
            contract={activeFormDesigner.contract}
            page={formPages.length === 1 ? formPages[0] : undefined}
            runtimePages={runtimePages}
            publishedTargets={publishedTargets}
            onClose={() => {
              setActiveFormDesigner(undefined);
              refresh();
            }}
          />
        </Suspense>
      </section>
    );
  }

  return (
    <section
      className="app-workbench"
      style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column', overflow: 'hidden'}}
    >
      {removals.length > 0 && (
        <Alert
          showIcon
          type={complete ? 'success' : 'info'}
          style={{flexShrink: 0, marginBottom: 12}}
          title={t('app.application.removalProgress', '已永久删除 {completed}/{total} 个应用', {
            completed: removed,
            total: removals.length,
          })}
        />
      )}
      {permissionsQuery.error && (
        <Alert
          showIcon
          type="error"
          style={{flexShrink: 0, marginBottom: 12}}
          title={t('app.permissions.failed', '操作权限加载失败')}
          action={
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[{key: 'retryPermissions', sort: 1, text: t('app.retry', '重试')}]}
              onButtonEvents={{retryPermissions: () => void permissionsQuery.refetch()}}
            />
          }
        />
      )}
      {error && (
        <Alert
          showIcon
          type="error"
          style={{flexShrink: 0, marginBottom: 16}}
          message={t('app.application.loadFailed', '应用列表加载失败')}
          action={
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[{key: 'retry', sort: 0, text: t('app.retry', '重试')}]}
              onButtonEvents={{retry: table.retry}}
            />
          }
        />
      )}
      <div style={{flex: 1, minHeight: 0, display: 'flex', flexDirection: 'column', overflow: 'hidden'}}>
        <DataTable<ApplicationSummary>
          {...table.tableProps}
          fitContainer
          rowKey="id"
          storageKey="app.workbench.applications"
          columns={table.columns(columns)}
          refresh={() => {
            if (!locked) void load();
          }}
          rowSelection={{
            selectedRowKeys: selectedApplications.map((row) => row.id),
            onChange: (_, rows) => setSelectedApplications(rows),
            getCheckboxProps: (row) => ({disabled: locked || !canRemove(row)}),
          }}
          selectable={permissions?.canDeleteApplication === true && !permissionsQuery.error}
          toolbarExtra={
            <Space wrap>
              {permissions?.canCreateApplication && !permissionsQuery.error && (
                <TableActions
                  selectedKeys={[]}
                  selectedRows={[]}
                  buttons={[
                    {
                      key: 'add',
                      sort: 0,
                      text: t('app.application.create', '新建应用'),
                      icon: 'PlusOutlined',
                      type: 'primary',
                      argumentMinSize: 0,
                      argumentMaxSize: 0,
                      disabled: locked || !!error || !operation.selected,
                    },
                  ]}
                  onButtonEvents={{
                    add: () => {
                      if (locked || error || !operation.isSelected()) return;
                      setDirty(false);
                      setWriteError('');
                      setApplicationValues({mainPageName: t('app.page.defaultMain', '首页')});
                      setCreateOpen(true);
                    },
                  }}
                />
              )}
              {permissions?.canImportApplication && !permissionsQuery.error && (
                <TableActions
                  selectedKeys={[]}
                  selectedRows={[]}
                  buttons={[
                    {
                      key: 'import',
                      sort: 1,
                      text: t('app.bundle.import', '导入应用'),
                      icon: 'UploadOutlined',
                      argumentMinSize: 0,
                      argumentMaxSize: 0,
                      disabled: locked || !!error || !operation.selected,
                    },
                  ]}
                  onButtonEvents={{
                    import: () => {
                      if (locked || error || !operation.isSelected()) return;
                      setImportOpen(true);
                    },
                  }}
                />
              )}
              {(permissions?.canCreateApplication ||
                permissions?.canManageForms ||
                permissions?.canImportApplication) &&
                !permissionsQuery.error && (
                  <TableActions
                    selectedKeys={[]}
                    selectedRows={[]}
                    buttons={[
                      {
                        key: 'extensionDesigner',
                        sort: 2,
                        text: t('plugins.designer.workbenchAction', '低代码扩展包设计器'),
                        icon: 'CodeOutlined',
                        argumentMinSize: 0,
                        argumentMaxSize: 0,
                        disabled: locked || !!error || !operation.selected,
                      },
                    ]}
                    onButtonEvents={{
                      extensionDesigner: () => {
                        if (locked || error || !operation.isSelected()) return;
                        setExtensionDesignerOpen(true);
                      },
                    }}
                  />
                )}
              {permissions?.canDeleteApplication && !permissionsQuery.error && (
                <TableActions
                  selectedKeys={selectedApplications.map((row) => row.id)}
                  selectedRows={selectedApplications}
                  buttons={[
                    {
                      key: 'delete',
                      icon: 'DeleteOutlined',
                      danger: true,
                      sort: 3,
                      argumentMinSize: 1,
                      argumentMaxSize: hasRemoval ? 100 : 500,
                      disabled:
                        locked || error || !operation.selected || selectedApplications.some((row) => !canRemove(row)),
                    },
                  ]}
                  onButtonEvents={{delete: (_, rows) => chooseApplications(rows)}}
                />
              )}
            </Space>
          }
          pagination={
            table.tableProps.pagination === false ? false : {...table.tableProps.pagination, disabled: locked}
          }
        />
      </div>

      <ResourceDrawer
        rootClassName="app-application-create"
        title={t('app.application.create', '新建应用')}
        open={createOpen}
        locked={saving || discard}
        placement="right"
        defaultWidth={520}
        push={false}
        onClose={() => closeDraft()}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'cancel',
                sort: 0,
                text: t('app.cancel', '取消'),
                disabled: saving || discard || !operation.selected,
              },
              {
                key: 'create',
                sort: 1,
                type: 'primary',
                text: t('app.create', '创建'),
                loading: saving,
                disabled:
                  saving ||
                  discard ||
                  !operation.selected ||
                  !permissions?.canCreateApplication ||
                  !!permissionsQuery.error ||
                  error,
              },
            ]}
            onButtonEvents={{
              cancel: () => closeDraft(),
              create: () => {
                if (!savingRef.current) appForm.current?.submit();
              },
            }}
          />
        }
      >
        <div style={{display: 'flex', flexDirection: 'column', gap: 12}}>
          {writeError && <Alert showIcon type="error" title={writeError} />}
          <SForm
            ref={appForm}
            hideSubmit
            disabled={saving || discard}
            schema={{
              type: 'object',
              required: ['nameLocalization', 'mainPageNameLocalization'],
              properties: {
                nameLocalization: localizedTextSchema(t('app.application.name', '应用名称'), 100),
                description: {type: 'string', maxLength: 500, title: t('app.application.description', '说明')},
                mainPageNameLocalization: localizedTextSchema(t('app.application.mainPage', '主页面'), 100),
                navigationGroup: {
                  type: 'boolean',
                  default: false,
                  title: t('app.application.navigationGroup', '独立菜单目录'),
                },
              },
            }}
            uiSchema={{description: {'ui:widget': 'textarea'}}}
            formData={{
              ...applicationValues,
              mainPageNameLocalization: localizedDraft(
                applicationValues.mainPageName ?? '',
                applicationValues.mainPageNameLocalization,
                locale,
              ),
            }}
            onChange={({formData}) => {
              if (!savingRef.current) {
                setApplicationValues(formData ?? {});
                setDirty(true);
              }
            }}
            onSubmit={({formData}) => void createApplication(formData as CreateApplicationValues)}
          />
        </div>
      </ResourceDrawer>

      {detailId && (
        <ApplicationDetails
          key={detailId}
          applicationId={detailId}
          permissions={permissionsQuery.error ? undefined : permissions}
          onClose={() => setDetailId(undefined)}
          onChanged={refresh}
          onOpenFormDesigner={(target) => setActiveFormDesigner(target)}
        />
      )}

      <DeleteConfirmation
        open={!!deleteTarget && operation.selected}
        pending={operation.busy}
        error={deleteError}
        onConfirm={() => void confirmDelete()}
        onCancel={() => {
          if (!operation.isBusy()) setDeleteTarget(undefined);
        }}
      >
        {deleteTarget?.removal
          ? t(
              'app.application.permanentRemovalConfirmation',
              '永久删除选中的 {count} 个应用及其页面、表单、业务数据和专属数据表？请先下线已发布页面并清理关联审批历史。',
              {count: deleteTarget.rows.length},
            )
          : deleteTarget &&
            (deleteTarget.rows.length > 1
              ? t('app.application.deleteSelection', '永久删除选中的 {count} 个应用及其草稿页面、表单？', {
                  count: deleteTarget.rows.length,
                })
              : t('app.application.deleteConfirmation', '永久删除应用「{name}」及其草稿页面、表单？', {
                  name: deleteTarget.rows[0].name,
                }))}
      </DeleteConfirmation>

      <Modal
        wrapClassName="app-discard-draft"
        open={!!discard && operation.selected}
        destroyOnHidden={!discard}
        title={t('app.draft.discardTitle', '放弃未保存的修改？')}
        onCancel={() => setDiscard(false)}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {key: 'continue', sort: 1, text: t('app.draft.continue', '继续编辑')},
              {key: 'discard', sort: 2, text: t('app.draft.discard', '放弃修改'), danger: true, type: 'primary'},
            ]}
            onButtonEvents={{continue: () => setDiscard(false), discard: () => closeDraft(true)}}
          />
        }
      />

      <ExportApplicationModal
        application={exportTarget}
        visible={operation.selected}
        operation={operation}
        onClose={() => setExportTarget(undefined)}
      />

      <RebindApplicationModal
        application={rebindTarget}
        visible={operation.selected}
        operation={operation}
        onClose={() => setRebindTarget(undefined)}
        onRebound={async () => {
          await load();
        }}
      />

      <ImportApplicationModal
        open={importOpen}
        visible={operation.selected}
        canImport={permissions?.canImportApplication === true && !permissionsQuery.error}
        operation={operation}
        onClose={() => setImportOpen(false)}
        onImported={async (created) => {
          setImportOpen(false);
          setDetailId(created.applicationId);
          await load();
        }}
      />

      <ResourceDrawer
        rootClassName="app-lowcode-extension-designer-drawer"
        placement="right"
        defaultWidth={typeof window === 'undefined' ? 1360 : Math.round(window.innerWidth * 0.92)}
        bodyPadding={0}
        open={extensionDesignerOpen}
        locked={extensionDesignerBusy}
        title={t('plugins.designer.drawerTitle', '低代码扩展包设计器 (Tier 3)')}
        onClose={() => {
          if (!extensionDesignerBusy) setExtensionDesignerOpen(false);
        }}
      >
        {extensionDesignerOpen ? (
          <PluginExtensionDesigner
            scope="tenant"
            onBusyChange={setExtensionDesignerBusy}
            onCancel={() => setExtensionDesignerOpen(false)}
            onPublished={() => {
              setExtensionDesignerOpen(false);
            }}
          />
        ) : null}
      </ResourceDrawer>
    </section>
  );
}
