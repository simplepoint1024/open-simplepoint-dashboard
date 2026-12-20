import useDesignerCalculationPreview, {useDesignerCalculationTrial} from './useDesignerCalculationPreview';
import useDesignerRelations from './useDesignerRelations';
import type {DesignerCalculations} from '@simplepoint/components/FormDesigner/CalculationFieldEditor';
import {lazy, Suspense, useEffect, useMemo, useState} from 'react';
import {Alert, Card, Modal, Space, Spin, Tag, Typography} from 'antd';
import FormDesigner, {
  type FormDraft,
  type FormSummary,
  type DesignerContract,
} from '@simplepoint/components/FormDesigner';
import TableActions from '@simplepoint/components/Table/Actions';
import {useRegisterPageAiContext} from '@simplepoint/components/AiCopilot/pageContext';
import {get, useData} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOwnedData} from '@simplepoint/shared/hooks/useOwnedData';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {resolveLocalizedText} from '@simplepoint/shared/i18n/localizedText';
import {createIcon} from '@simplepoint/shared/types/icon';
import {applicationsUrl, type ApplicationDetail, type ApplicationPage} from '../model';
import useFormDraft from './useFormDraft';
import FormPublication from './FormPublication';
import PublishedFormData from './PublishedFormData';
import ReleaseHistory from './ReleaseHistory';
import type {DesignPage} from './designPage';
import {designFields} from '@simplepoint/components/FormDesigner/fieldAnalysis';
import './style.css';

const ExecutionRuleDrawer = lazy(() => import('./ExecutionRuleDrawer'));
const EventSubscriptionDrawer = lazy(() => import('./EventSubscriptionDrawer'));

type Props = {
  applicationId: string;
  applicationName?: string;
  form: FormSummary;
  contract: DesignerContract;
  page?: DesignPage;
  runtimePages?: ApplicationPage[];
  publishedTargets?: ApplicationPage[];
  onClose: () => void;
};

export default function FormEditor(props: Props) {
  const {t} = useI18n();
  const endpoint = `/app/applications/${encodeURIComponent(props.applicationId)}/forms/${encodeURIComponent(props.form.id)}/draft`;
  const [loaded, setLoaded] = useState<FormDraft>();
  const query = useOwnedData(
    ['app', 'form-draft', props.applicationId, props.form.id],
    ({signal}) => get<FormDraft>(endpoint, undefined, {signal}),
    {enabled: !loaded, retry: false, refetchOnWindowFocus: false, refetchOnMount: 'always'},
  );
  useEffect(() => {
    if (!loaded && query.data && !query.isFetching && !query.error) setLoaded(query.data);
  }, [loaded, query.data, query.isFetching, query.error]);
  if (!loaded)
    return (
      <div className="app-form-editor-loading">
        <div className="app-form-editor-loading-bar">
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'back',
                type: 'text',
                icon: 'ArrowLeftOutlined',
                sort: 0,
                text: t('app.designer.actionBack', '返回'),
              },
            ]}
            onButtonEvents={{back: props.onClose}}
          />
          <span className="app-form-editor-name">{props.form.name}</span>
        </div>
        <div className="app-form-editor-loading-body">
          {query.error ? (
            <Alert
              type="error"
              showIcon
              title={t('app.designer.loadFailed', '草稿加载失败')}
              action={
                <TableActions
                  selectedKeys={[]}
                  selectedRows={[]}
                  buttons={[{key: 'retry', icon: 'ReloadOutlined', sort: 0, text: t('app.retry', '重试')}]}
                  onButtonEvents={{retry: () => void query.refetch()}}
                />
              }
            />
          ) : (
            <Spin size="large" />
          )}
        </div>
      </div>
    );
  return <EditorSession key={endpoint} {...props} endpoint={endpoint} initial={loaded} />;
}

function EditorSession({
  applicationId,
  applicationName,
  form,
  contract,
  page,
  runtimePages: initialRuntimePages,
  publishedTargets: initialPublishedTargets,
  onClose,
  endpoint,
  initial,
}: Props & {endpoint: string; initial: FormDraft}) {
  const {t, locale} = useI18n(),
    selected = usePageSelected(),
    scope = useQueryScope();
  useRegisterPageAiContext(
    {
      domain: 'APP',
      route: '/app/workbench',
      title: `${t('menu.app.workbench', '应用管理')} · ${form.name}`,
      applicationId,
      formId: form.id,
      pageId: page?.id ?? null,
      preferredAgentCode: 'app-copilot',
      suggestedPrompts: [
        '检视当前表单字段设计并提出完整性优化建议',
        '帮我规划计算公式与审批流节点配置',
        '列出当前应用内其他业务表单便于建立关联',
      ],
    },
    selected,
  );
  const relations = useDesignerRelations(form.applicationId, form.id);
  const detailQuery = useOwnedData<ApplicationDetail>(
    ['app', 'detail', applicationId],
    ({signal}) =>
      get(applicationsUrl + '/' + encodeURIComponent(applicationId), undefined, {signal, notifyOnError: false}),
    {enabled: selected, retry: false, refetchOnWindowFocus: false},
  );
  const catalog = useData(
    ['app', 'calculation-catalog', form.applicationId, form.id],
    ({signal}) =>
      get<NonNullable<DesignerCalculations>>(
        `/app/applications/${encodeURIComponent(form.applicationId)}/forms/${encodeURIComponent(form.id)}/calculations/catalog`,
        undefined,
        {signal},
      ),
    {retry: false, enabled: contract.canEdit && selected, refetchOnWindowFocus: false},
  );
  const [confirm, setConfirm] = useState<'close' | 'reload'>();
  const [publishing, setPublishing] = useState(false),
    [publishOpen, setPublishOpen] = useState(false);
  const [dataPageId, setDataPageId] = useState<string>();
  const [historyOpen, setHistoryOpen] = useState(false);
  const [executionRuleOpen, setExecutionRuleOpen] = useState(false);
  const [subscriptionOpen, setSubscriptionOpen] = useState(false);
  const [fullscreen, setFullscreen] = useState(false);
  const overlayOpen =
    Boolean(confirm) || publishOpen || historyOpen || Boolean(dataPageId) || executionRuleOpen || subscriptionOpen;
  const editor = useFormDraft(endpoint, initial, contract.canEdit && form.status !== 'ARCHIVED', overlayOpen);
  const calculationPreview = useDesignerCalculationPreview(
    form.applicationId,
    form.id,
    editor.document,
    contract.canEdit,
  );
  const calculationTrial = useDesignerCalculationTrial(
    form.applicationId,
    form.id,
    contract.canEdit && form.status !== 'ARCHIVED',
  );

  const resolvedPages = useMemo<ApplicationPage[]>(() => {
    if (!detailQuery.data?.pages) return [];
    return detailQuery.data.pages.map((item) => ({
      ...item,
      name: resolveLocalizedText(item.nameLocalization, locale, undefined, 'TENANT', item.name).text,
    }));
  }, [detailQuery.data, locale]);

  const runtimePages = useMemo(() => {
    if (resolvedPages.length) {
      return resolvedPages.filter(
        (item) => item.formId === form.id && item.status === 'PUBLISHED' && item.canOpen && item.runtimePath,
      );
    }
    return initialRuntimePages ?? [];
  }, [resolvedPages, form.id, initialRuntimePages]);

  const publishedTargets = useMemo(() => {
    if (resolvedPages.length) {
      return resolvedPages.filter((item) => item.formId && item.canOpen && item.status === 'PUBLISHED');
    }
    return initialPublishedTargets ?? [];
  }, [resolvedPages, initialPublishedTargets]);

  const activePage = useMemo(() => {
    if (resolvedPages.length) {
      const formPages = resolvedPages.filter((item) => item.formId === form.id);
      if (formPages.length === 1) return formPages[0];
    }
    return page;
  }, [resolvedPages, form.id, page]);

  const close = () => {
    if (editor.busy) return;
    if (editor.dirty || editor.retry) setConfirm('close');
    else onClose();
  };
  const reload = () => {
    if (editor.busy) return;
    if (editor.dirty || editor.retry) setConfirm('reload');
    else void editor.reload();
  };
  const canPublishForm = contract.canEdit && contract.canPublish && form.status !== 'ARCHIVED';
  const saveAndPublish = async () => {
    if (editor.busy || editor.conflict || publishing || !selected || !canPublishForm) return;
    if (editor.dirty || editor.retry) {
      const saved = await editor.save();
      if (!saved) return;
    }
    setPublishOpen(true);
  };

  const statusColor = editor.busy ? 'processing' : editor.dirty || editor.retry ? 'warning' : 'success';
  const statusText = editor.busy
    ? t('app.designer.saving', '正在保存')
    : editor.dirty || editor.retry
      ? t('app.designer.unsaved', '未保存')
      : t('app.designer.saved', '已保存');

  const automationPanel = (
    <div className="app-form-automation-section">
      <div className="app-form-automation-header">
        <Typography.Title level={5} style={{margin: 0}}>
          {createIcon('ThunderboltOutlined')} {t('app.designer.automationTitle', '业务自动化与集成')}
        </Typography.Title>
        <Typography.Text type="secondary">
          {t(
            'app.designer.automationDesc',
            '表单发布上线后，可在这里配置审批/提交后的自动回写联动与外部事件推送，无需退出设计器。',
          )}
        </Typography.Text>
      </div>
      {!runtimePages.length && (
        <Alert
          type="info"
          showIcon
          title={t(
            'app.designer.automationNeedPublish',
            '当前表单尚未发布上线，发布后即可配置提交后自动联动与数据事件订阅。',
          )}
          action={
            canPublishForm ? (
              <TableActions
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[
                  {
                    key: 'publishNow',
                    sort: 0,
                    type: 'primary',
                    icon: 'CloudUploadOutlined',
                    text:
                      editor.dirty || editor.retry
                        ? t('app.designer.saveAndPublish', '保存并发布')
                        : t('app.designer.actionPublish', '发布'),
                    disabled: editor.busy || editor.conflict || publishing || !selected,
                  },
                ]}
                onButtonEvents={{publishNow: () => void saveAndPublish()}}
              />
            ) : undefined
          }
        />
      )}
      <div className="app-form-automation-grid">
        <Card size="small" className="app-form-automation-card">
          <Space orientation="vertical" size={8} style={{width: '100%'}}>
            <div className="app-form-automation-card-title">
              {createIcon('DeploymentUnitOutlined')}
              <span>{t('app.designer.executionRuleTitle', '提交与审批后动作（执行规则）')}</span>
            </div>
            <Typography.Text type="secondary">
              {t(
                'app.designer.executionRuleDesc',
                '在记录保存、提交或审批通过后，自动在其他业务表单中新增/更新记录或回写金额与状态。',
              )}
            </Typography.Text>
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'openExecutionRule',
                  sort: 0,
                  icon: 'SettingOutlined',
                  text: t('app.designer.configureExecutionRule', '配置执行规则'),
                  disabled: !selected || !runtimePages.length || editor.busy,
                },
              ]}
              onButtonEvents={{openExecutionRule: () => setExecutionRuleOpen(true)}}
            />
          </Space>
        </Card>
        <Card size="small" className="app-form-automation-card">
          <Space orientation="vertical" size={8} style={{width: '100%'}}>
            <div className="app-form-automation-card-title">
              {createIcon('ApiOutlined')}
              <span>{t('app.designer.eventSubscriptionTitle', '数据事件订阅与推送')}</span>
            </div>
            <Typography.Text type="secondary">
              {t(
                'app.designer.eventSubscriptionDesc',
                '当表单数据发生提交、审批通过、驳回或撤回时，向订阅的服务模块推送标准化业务事件。',
              )}
            </Typography.Text>
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'openSubscription',
                  sort: 0,
                  icon: 'ShareAltOutlined',
                  text: t('app.designer.configureEventSubscription', '配置事件订阅'),
                  disabled: !selected || !runtimePages.length || editor.busy,
                },
              ]}
              onButtonEvents={{openSubscription: () => setSubscriptionOpen(true)}}
            />
          </Space>
        </Card>
      </div>
    </div>
  );

  return (
    <div className={`app-form-editor${fullscreen ? ' is-fullscreen' : ''}`}>
      {catalog.error && (
        <Alert
          type="error"
          showIcon
          title={t('app.calculation.catalogFailed', '计算函数加载失败')}
          action={
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'retry',
                  icon: 'ReloadOutlined',
                  sort: 0,
                  text: t('app.retry', '重试'),
                  disabled: !selected || catalog.isFetching,
                },
              ]}
              onButtonEvents={{retry: () => void catalog.refetch()}}
            />
          }
        />
      )}
      {editor.error && (
        <Alert
          type="error"
          showIcon
          title={editor.error}
          action={
            editor.retry && (
              <TableActions
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[
                  {
                    key: 'retry',
                    icon: 'ReloadOutlined',
                    sort: 0,
                    text: t('app.retry', '重试'),
                    disabled: editor.busy || !selected,
                  },
                ]}
                onButtonEvents={{retry: () => void editor.save()}}
              />
            )
          }
        />
      )}
      <FormDesigner
        numbering={{
          timeZones: contract.numberingTimeZones,
          businessZone: contract.numberingBusinessZone,
          published: editor.serialRules,
          publicationUnknown: editor.publicationUnknown,
        }}
        relations={
          relations && {
            ...relations,
            convertibleRelationIds: editor.convertibleRelationIds,
            publishedCollections: editor.publishedCollections,
          }
        }
        calculationTrial={calculationTrial}
        calculationPreview={calculationPreview}
        calculations={catalog.data?.languageVersion === '1' ? catalog.data : undefined}
        key={editor.reset}
        document={editor.document}
        components={contract.components}
        automationPanel={automationPanel}
        toolbar={{
          leading: (
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'back',
                  type: 'text',
                  icon: 'ArrowLeftOutlined',
                  sort: 0,
                  text: t('app.designer.actionBack', '返回'),
                  disabled: editor.busy || !selected,
                },
              ]}
              onButtonEvents={{back: close}}
            />
          ),
          title: (
            <div className="app-form-editor-identity">
              {applicationName && (
                <span className="app-form-editor-app" title={applicationName}>
                  {applicationName}
                </span>
              )}
              {applicationName && <span className="app-form-editor-sep">/</span>}
              <span className="app-form-editor-name" title={form.name}>
                {form.name}
              </span>
            </div>
          ),
          beforePreview: (
            <Tag color={statusColor} className="app-form-editor-save-status">
              {statusText}
            </Tag>
          ),
          renderActions: ({buttons, onButtonEvents, active}) => (
            <div className="app-form-editor-actions">
              <TableActions
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[
                  ...buttons.map((button) => ({...button, type: 'text' as const, iconOnly: true})),
                  ...(contract.canEdit
                    ? [
                        {
                          key: 'save',
                          icon: 'SaveOutlined',
                          sort: 10,
                          text: t('app.designer.actionSave', '保存'),
                          loading: editor.busy,
                          disabled: editor.busy || editor.conflict || !selected || (!editor.dirty && !editor.retry),
                        },
                      ]
                    : []),
                  ...(canPublishForm
                    ? [
                        {
                          key: 'publish',
                          icon: 'CloudUploadOutlined',
                          sort: 11,
                          type: 'primary' as const,
                          text:
                            editor.dirty || editor.retry
                              ? t('app.designer.saveAndPublish', '保存并发布')
                              : t('app.designer.actionPublish', '发布'),
                          loading: publishing,
                          disabled: editor.busy || editor.conflict || publishing || !selected,
                        },
                      ]
                    : []),
                  {
                    key: 'fullscreen',
                    type: 'text' as const,
                    iconOnly: true,
                    icon: fullscreen ? 'FullscreenExitOutlined' : 'FullscreenOutlined',
                    sort: 12,
                    text: fullscreen
                      ? t('app.designer.exitFullscreen', '退出全屏')
                      : t('app.designer.fullscreen', '全屏聚焦'),
                    disabled: !selected,
                  },
                ]}
                onButtonEvents={{
                  ...onButtonEvents,
                  save: () => void editor.save(),
                  publish: () => void saveAndPublish(),
                  fullscreen: () => setFullscreen((current) => !current),
                }}
              />
              <TableActions
                selectedKeys={[]}
                selectedRows={[]}
                menu={{
                  trigger: ['click'],
                  label: t('app.designer.moreActions', '更多'),
                  disabled: editor.busy || !active || overlayOpen,
                }}
                buttons={[
                  {
                    key: 'reload',
                    icon: 'ReloadOutlined',
                    sort: 0,
                    text: t('app.designer.actionReload', '重新加载草稿'),
                    disabled: editor.busy || !selected,
                  },
                  {
                    key: 'history',
                    icon: 'HistoryOutlined',
                    sort: 1,
                    text: t('app.designer.actionHistory', '发布历史'),
                    disabled: editor.busy || !selected,
                  },
                ]}
                onButtonEvents={{reload, history: () => setHistoryOpen(true)}}
              />
            </div>
          ),
        }}
        writePolicies={contract.writePolicies}
        disabled={editor.disabled || overlayOpen}
        onChange={editor.change}
      />
      <FormPublication
        applicationId={form.applicationId}
        formId={form.id}
        revision={editor.revision}
        checksum={editor.checksum}
        document={editor.document}
        fields={designFields(editor.document)}
        initialPage={activePage}
        open={publishOpen}
        enabled={canPublishForm}
        onClose={() => {
          setPublishOpen(false);
          void editor.refreshPublication();
          void detailQuery.refetch();
        }}
        onViewData={setDataPageId}
        onBusyChange={setPublishing}
      />
      {historyOpen && (
        <ReleaseHistory
          applicationId={form.applicationId}
          formId={form.id}
          onClose={() => setHistoryOpen(false)}
          onViewData={setDataPageId}
        />
      )}
      {dataPageId && (
        <PublishedFormData
          applicationId={form.applicationId}
          formId={form.id}
          pageId={dataPageId}
          onClose={() => setDataPageId(undefined)}
        />
      )}
      {executionRuleOpen && runtimePages.length > 0 && (
        <Suspense fallback={<Spin />}>
          <ExecutionRuleDrawer
            key={JSON.stringify([scope, applicationId, form.id])}
            applicationId={applicationId}
            sources={runtimePages}
            targets={publishedTargets}
            onClose={() => setExecutionRuleOpen(false)}
          />
        </Suspense>
      )}
      {subscriptionOpen && runtimePages.length > 0 && (
        <Suspense fallback={<Spin />}>
          <EventSubscriptionDrawer
            key={JSON.stringify([scope, applicationId, form.id])}
            applicationId={applicationId}
            pages={runtimePages}
            onClose={() => setSubscriptionOpen(false)}
          />
        </Suspense>
      )}
      <Modal
        open={Boolean(confirm) && selected}
        title={t('app.draft.discardTitle', '放弃未保存的修改？')}
        onCancel={() => setConfirm(undefined)}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {key: 'continue', icon: 'EditOutlined', sort: 0, text: t('app.draft.continue', '继续编辑')},
              {key: 'discard', icon: 'DeleteOutlined', sort: 1, text: t('app.draft.discard', '放弃修改'), danger: true},
            ]}
            onButtonEvents={{
              continue: () => setConfirm(undefined),
              discard: () => {
                const action = confirm;
                setConfirm(undefined);
                if (action === 'close') onClose();
                else void editor.reload();
              },
            }}
          />
        }
      />
    </div>
  );
}
