import {lazy, Suspense, useEffect, useMemo, useRef, useState} from 'react';
import {Alert, Modal, Spin, Tag} from 'antd';
import {useQueryClient} from '@tanstack/react-query';
import {useNavigate} from 'react-router';
import SimpleTable from '@simplepoint/components/SimpleTable';
import TableActions from '@simplepoint/components/Table/Actions';
import type {DesignerContract, FormSummary} from '@simplepoint/components/FormDesigner';
import {get, post} from '@simplepoint/shared/api/methods';
import {request} from '@simplepoint/shared/api/client';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {useOwnedData} from '@simplepoint/shared/hooks/useOwnedData';
import {scopedQueryKey} from '@simplepoint/shared/api/queryScope';
import type {ActiveFormDesigner} from '../ApplicationDetails';
import {applicationsUrl, type ApplicationPage} from '../model';
import FormOffline from './FormOffline';
import './style.css';

const FormEditor = lazy(() => import('./FormEditor'));
const ExecutionRuleDrawer = lazy(() => import('./ExecutionRuleDrawer'));
const EventSubscriptionDrawer = lazy(() => import('./EventSubscriptionDrawer'));
type Removal = {id: string; formId: string; version: number; completed: boolean};
type RemovalMember = {formId: string; version: number; draftRevision?: number};
const isDraft = (row: FormSummary) => row.status === 'DRAFT' && row.latestVersion === 0;

export default function ApplicationForms({
  applicationId,
  applicationName,
  pages,
  active,
  locked,
  detailFailed,
  onInteractionLockChange,
  onChanged,
  onOpenFormDesigner,
}: {
  applicationId: string;
  applicationName?: string;
  pages: ApplicationPage[];
  active: boolean;
  locked: boolean;
  detailFailed: boolean;
  onInteractionLockChange: (locked: boolean) => void;
  onChanged: () => void;
  onOpenFormDesigner?: (target: ActiveFormDesigner) => void;
}) {
  const {t} = useI18n(),
    selected = usePageSelected(),
    queries = useQueryClient(),
    scope = useQueryScope();
  const navigate = useNavigate();
  const [editor, setEditor] = useState<{form: FormSummary; contract: DesignerContract}>();
  const [tableLocked, setTableLocked] = useState(false);
  const [ruleForm, setRuleForm] = useState<FormSummary>();
  const [subscriptionForm, setSubscriptionForm] = useState<FormSummary>();
  const [offline, setOffline] = useState<FormSummary[]>();
  const [pageChoices, setPageChoices] = useState<ApplicationPage[]>();
  const [removals, setRemovals] = useState<Removal[]>([]);
  const removalIntents = useRef(new Map<string, (RemovalMember & {id: string})[]>());
  const baseUrl = applicationsUrl + '/' + encodeURIComponent(applicationId) + '/forms';
  const enabled = active && selected;
  const contractQuery = useOwnedData<DesignerContract>(
    ['app', 'form-designer-contract', applicationId],
    ({signal}) => get(baseUrl + '/designer-contract', undefined, {signal}),
    {enabled, retry: false},
  );
  const storageRemoval = useOwnedData<{enabled: boolean}>(
    ['app', 'form-removal-capability', applicationId],
    ({signal}) => get(baseUrl + '/removals/capability', undefined, {signal, notifyOnError: false}),
    {enabled, retry: false},
  );
  const progress = useOwnedData<Removal[]>(
    ['app', 'form-removals', applicationId, removals.map((row) => row.formId)],
    ({signal}) =>
      get(baseUrl + '/removals', {formIds: removals.map((row) => row.formId)}, {signal, notifyOnError: false}),
    {
      enabled: enabled && removals.length > 0,
      retry: false,
      refetchInterval: (query) =>
        query.state.data?.length === removals.length && query.state.data.every((row) => row.completed) ? false : 2500,
    },
  );
  const removed = (progress.data ?? removals).filter((row) => row.completed).length;
  const refresh = () => {
    void queries.invalidateQueries({queryKey: scopedQueryKey(scope, [baseUrl + '/catalog'])});
    onChanged();
  };
  useEffect(() => {
    if (removed > 0) {
      void queries.invalidateQueries({queryKey: scopedQueryKey(scope, [baseUrl + '/catalog'])});
      onChanged();
    }
  }, [removed, queries, scope, baseUrl, onChanged]);
  const innerLocked = tableLocked || !!editor || !!ruleForm || !!subscriptionForm || !!offline || !!pageChoices;
  useEffect(() => {
    onInteractionLockChange(innerLocked);
  }, [innerLocked, onInteractionLockChange]);
  const rowPages = useMemo(() => {
    const byForm = new Map<string, ApplicationPage[]>();
    for (const page of pages) {
      if (!page.formId) continue;
      const items = byForm.get(page.formId) ?? [];
      items.push(page);
      byForm.set(page.formId, items);
    }
    return byForm;
  }, [pages]);
  const online = (row: FormSummary) => (rowPages.get(row.id) ?? []).filter((page) => page.status === 'PUBLISHED');
  const runtimePages = (row: FormSummary) => online(row).filter((page) => page.canOpen && page.runtimePath);
  const canRemoveSelection = (records: FormSummary[]) =>
    records.every(isDraft) ||
    (storageRemoval.data?.enabled === true &&
      records.every(
        (row) =>
          isDraft(row) ||
          (row.status !== 'ARCHIVED' &&
            row.latestVersion > 0 &&
            !!row.publishedVersion &&
            !(rowPages.get(row.id) ?? []).some((page) => page.status === 'PUBLISHED' || page.status === 'OFFLINING')),
      ));
  const remove = async (records: FormSummary[], signal: AbortSignal) => {
    if (records.every(isDraft)) {
      await request<void>(baseUrl, {
        method: 'DELETE',
        json: records.map((row) => ({id: row.id, expectedRevision: row.draftRevision})),
        signal,
        notifyOnError: false,
      });
      if (!signal.aborted) onChanged();
      return;
    }
    const members = records
      .map((row) => ({
        formId: row.id,
        version: row.latestVersion,
        draftRevision: isDraft(row) ? row.draftRevision : undefined,
      }))
      .sort((left, right) => left.formId.localeCompare(right.formId));
    const key = JSON.stringify(members);
    const body = removalIntents.current.get(key) ?? members.map((row) => ({...row, id: crypto.randomUUID()}));
    removalIntents.current.set(key, body);
    const receipts = await post<Removal[]>(baseUrl + '/removals', body, {signal, notifyOnError: false});
    if (signal.aborted) return;
    removalIntents.current.delete(key);
    setRemovals(receipts);
  };
  const capability = contractQuery.data && !contractQuery.error ? contractQuery.data : undefined;
  const openDesigner = (row?: FormSummary) => {
    if (enabled && !locked && !innerLocked && capability && row && row.status !== 'ARCHIVED') {
      if (onOpenFormDesigner) {
        onOpenFormDesigner({applicationId, applicationName, form: row, contract: capability, pages});
      } else {
        setEditor({form: row, contract: capability});
      }
    }
  };
  const openRuntime = (page?: ApplicationPage) => {
    if (!enabled || !page?.runtimePath) return;
    setPageChoices(undefined);
    void navigate(page.runtimePath);
  };
  return (
    <section className="app-forms-tab">
      {contractQuery.error && (
        <Alert
          type="error"
          showIcon
          title={t('app.designer.contractFailed', '设计权限和组件目录加载失败')}
          action={
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[{key: 'retry', sort: 0, icon: 'ReloadOutlined', text: t('app.retry', '重试')}]}
              onButtonEvents={{retry: () => void contractQuery.refetch()}}
            />
          }
        />
      )}
      {removals.length > 0 && (
        <Alert
          showIcon
          type={removed === removals.length ? 'success' : 'info'}
          title={t('app.form.removalProgress', '已永久删除 {completed}/{total} 个表单', {
            completed: removed,
            total: removals.length,
          })}
        />
      )}
      <div className="app-forms-table">
        <SimpleTable<FormSummary>
          name={'app.forms.' + applicationId}
          storageKey="app.workbench.forms"
          baseUrl={baseUrl + '/catalog'}
          i18nNamespaces={['app-workbench']}
          confirmDiscard
          permanentDelete
          rowActions
          onInteractionLockChange={setTableLocked}
          isButtonVisible={(button, rows) => {
            if (['executionRule', 'eventSubscriptions'].includes(button.key))
              return !!rows[0] && runtimePages(rows[0]).length > 0;
            if (button.key === 'open') return !!rows[0] && runtimePages(rows[0]).length > 0;
            if (button.key === 'offline' && rows.length === 1) return online(rows[0]).length > 0;
            return true;
          }}
          isButtonDisabled={(button, _, rows) =>
            !enabled ||
            locked ||
            !!editor ||
            !!ruleForm ||
            !!subscriptionForm ||
            !!offline ||
            !!pageChoices ||
            (button.key === 'design' && (!capability || rows[0]?.status === 'ARCHIVED')) ||
            (button.key === 'add' && !capability?.canCreate) ||
            (['open', 'executionRule', 'eventSubscriptions'].includes(button.key) && detailFailed) ||
            (button.key === 'offline' && (detailFailed || rows.some((row) => !online(row).length))) ||
            (button.key === 'delete' && (detailFailed || !canRemoveSelection(rows)))
          }
          columnOverrides={{
            name: {
              render: (name: string, row) => {
                const targets = rowPages.get(row.id) ?? [];
                const state = targets.some((page) => page.status === 'OFFLINING')
                  ? 'OFFLINING'
                  : targets.some((page) => page.status === 'PUBLISHED')
                    ? 'PUBLISHED'
                    : targets.some((page) => page.status === 'OFFLINE')
                      ? 'OFFLINE'
                      : undefined;
                return (
                  <span className="app-form-name">
                    {name}
                    {state === 'OFFLINING' ? (
                      <Tag color="processing">{t('app.resource.offlining', '下线中')}</Tag>
                    ) : state === 'OFFLINE' ? (
                      <Tag>{t('app.resource.offline', '已下线')}</Tag>
                    ) : state === 'PUBLISHED' ? (
                      <Tag color="success">{t('app.resource.online', '已上线')}</Tag>
                    ) : null}
                  </span>
                );
              },
            },
          }}
          deleteRows={remove}
          customButtonEvents={{
            design: (_, rows) => openDesigner(rows[0]),
            executionRule: (_, rows) => {
              if (
                enabled &&
                !locked &&
                !innerLocked &&
                !detailFailed &&
                rows.length === 1 &&
                runtimePages(rows[0]).length
              ) {
                setRuleForm(rows[0]);
              }
            },
            eventSubscriptions: (_, rows) => {
              if (
                enabled &&
                !locked &&
                !innerLocked &&
                !detailFailed &&
                rows.length === 1 &&
                runtimePages(rows[0]).length
              ) {
                setSubscriptionForm(rows[0]);
              }
            },
            open: (_, rows) => {
              if (!enabled || locked || innerLocked || detailFailed || rows.length !== 1) return;
              const available = runtimePages(rows[0]);
              if (available.length === 1) openRuntime(available[0]);
              else if (available.length > 1) setPageChoices(available);
            },
            offline: (_, rows) => {
              if (
                enabled &&
                !locked &&
                !innerLocked &&
                !detailFailed &&
                rows.length &&
                rows.every((row) => online(row).length)
              )
                setOffline(rows);
            },
          }}
          onRowDoubleClick={(row) => openDesigner(row)}
          formSchemaTransform={(schema) => ({
            ...schema,
            properties: Object.fromEntries(
              Object.entries(schema.properties ?? {}).filter(([key]) => ['code', 'name', 'description'].includes(key)),
            ),
          })}
          onSubmit={(_, data, __, context) =>
            post<FormSummary>(
              baseUrl,
              {code: data.code, name: data.name, description: data.description ?? null},
              {signal: context.signal, notifyOnError: false},
            )
          }
          afterSubmit={({result}) => {
            if (selected && capability && result && typeof result === 'object' && 'id' in result) {
              const created = result as FormSummary;
              if (onOpenFormDesigner) {
                onOpenFormDesigner({applicationId, applicationName, form: created, contract: capability, pages});
              } else {
                setEditor({form: created, contract: capability});
              }
            }
          }}
        />
      </div>
      {editor && (
        <div className="app-form-fullscreen-overlay">
          <section className="app-form-fullscreen-workspace">
            <Suspense
              fallback={
                <div className="app-form-fullscreen-loading">
                  <Spin size="large" />
                </div>
              }
            >
              <FormEditor
                key={editor.form.id}
                applicationId={applicationId}
                applicationName={applicationName}
                form={editor.form}
                contract={editor.contract}
                page={(rowPages.get(editor.form.id) ?? []).length === 1 ? rowPages.get(editor.form.id)?.[0] : undefined}
                runtimePages={runtimePages(editor.form)}
                publishedTargets={pages.filter((page) => page.formId && page.canOpen && page.status === 'PUBLISHED')}
                onClose={() => {
                  setEditor(undefined);
                  refresh();
                }}
              />
            </Suspense>
          </section>
        </div>
      )}
      {ruleForm && (
        <Suspense fallback={<Spin />}>
          <ExecutionRuleDrawer
            key={JSON.stringify([scope, applicationId, ruleForm.id])}
            applicationId={applicationId}
            sources={runtimePages(ruleForm)}
            targets={pages.filter((page) => page.formId && page.canOpen && page.status === 'PUBLISHED')}
            onClose={() => setRuleForm(undefined)}
          />
        </Suspense>
      )}
      {subscriptionForm && (
        <Suspense fallback={<Spin />}>
          <EventSubscriptionDrawer
            key={JSON.stringify([scope, applicationId, subscriptionForm.id])}
            applicationId={applicationId}
            pages={runtimePages(subscriptionForm)}
            onClose={() => setSubscriptionForm(undefined)}
          />
        </Suspense>
      )}
      {offline && (
        <FormOffline
          applicationId={applicationId}
          forms={offline}
          pages={pages}
          onClose={() => setOffline(undefined)}
          onAccepted={() => {
            setOffline(undefined);
            refresh();
          }}
        />
      )}
      {pageChoices && (
        <Modal
          open={enabled}
          title={t('app.form.openPageChoice', '选择要打开的页面')}
          footer={null}
          onCancel={() => setPageChoices(undefined)}
        >
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={pageChoices.map((page, sort) => ({
              key: page.id,
              sort,
              icon: 'ExportOutlined',
              children: page.name,
            }))}
            onButtonEvents={Object.fromEntries(pageChoices.map((page) => [page.id, () => openRuntime(page)]))}
          />
        </Modal>
      )}
    </section>
  );
}
