import {lazy, Suspense, useCallback, useMemo, useRef, useState} from 'react';
import {Alert, Modal, Spin} from 'antd';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import SForm from '@simplepoint/components/SForm/Lazy';
import type {SFormHandle} from '@simplepoint/components/SForm';
import TableActions from '@simplepoint/components/Table/Actions';
import DeleteConfirmation from '@simplepoint/components/Table/DeleteConfirmation';
import {get, post} from '@simplepoint/shared/api/methods';
import {request, resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useOwnedData} from '@simplepoint/shared/hooks/useOwnedData';
import {usePageRetention} from '@simplepoint/shared/page/hooks';
import {localizedTextSchema} from '@simplepoint/shared/i18n/localizedSchema';
import {resolveLocalizedText, type LocalizedText} from '@simplepoint/shared/i18n/localizedText';
import {createIcon} from '@simplepoint/shared/types/icon';
import type {DesignerContract, FormSummary} from '@simplepoint/components/FormDesigner';
import {ApplicationInformation, ApplicationMenu, useApplicationNavigation} from './ApplicationNavigation';
import {applicationsUrl, draftPage, type ApplicationDetail, type ApplicationPage, type Permissions} from './model';
import './details.css';

const ApplicationForms = lazy(() => import('./forms/ApplicationForms'));
type CreatePage = {nameLocalization: LocalizedText; description?: string};
export type ActiveFormDesigner = {
  applicationId: string;
  applicationName?: string;
  form: FormSummary;
  contract: DesignerContract;
  pages: ApplicationPage[];
};

export default function ApplicationDetails({
  applicationId,
  permissions,
  onClose,
  onChanged,
  onOpenFormDesigner,
}: {
  applicationId: string;
  permissions?: Permissions;
  onClose: () => void;
  onChanged: () => void;
  onOpenFormDesigner?: (target: ActiveFormDesigner) => void;
}) {
  const {t, locale} = useI18n();
  const operation = useOperationScope(applicationId);
  const [menuEditing, setMenuEditing] = useState(false);
  const [formsLocked, setFormsLocked] = useState(false);
  const [createOpen, setCreateOpen] = useState(false);
  const [pageDraft, setPageDraft] = useState<Partial<CreatePage>>({});
  const [deleteTarget, setDeleteTarget] = useState<ApplicationPage>();
  const [discard, setDiscard] = useState<'application' | 'page'>();
  const [error, setError] = useState('');
  const basicForm = useRef<SFormHandle>(null),
    pageForm = useRef<SFormHandle>(null);
  const url = applicationsUrl + '/' + encodeURIComponent(applicationId);
  const detail = useOwnedData<ApplicationDetail>(
    ['app', 'detail', applicationId],
    ({signal}) => get(url, undefined, {signal}),
    {
      enabled: operation.selected,
      retry: false,
      refetchInterval: (query) => (query.state.data?.pages.some((page) => page.status === 'OFFLINING') ? 2500 : false),
    },
  );
  const {refetch: refetchDetail} = detail;
  const refresh = useCallback(() => {
    void refetchDetail();
    onChanged();
  }, [refetchDetail, onChanged]);
  const canEdit = permissions?.canDesignForm === true;
  const navigation = useApplicationNavigation(applicationId, canEdit, refresh);
  const application = useMemo(() => {
    const value = detail.data?.application;
    if (!value) return;
    return {
      ...value,
      name: resolveLocalizedText(value.nameLocalization, locale, undefined, 'TENANT', value.name).text,
      mainPageName: resolveLocalizedText(
        value.mainPageNameLocalization,
        locale,
        undefined,
        'TENANT',
        value.mainPageName,
      ).text,
    };
  }, [detail.data, locale]);
  const pages = useMemo(
    () =>
      detail.data?.pages.map((page) => ({
        ...page,
        name: resolveLocalizedText(page.nameLocalization, locale, undefined, 'TENANT', page.name).text,
      })) ?? [],
    [detail.data, locale],
  );

  const locked =
    operation.busy || navigation.busy || menuEditing || formsLocked || createOpen || !!deleteTarget || !!discard;
  usePageRetention(!locked, locked || navigation.dirty || navigation.pending);
  const pageMutationAvailable = !navigation.dirty && !navigation.pending && !navigation.busy && !detail.error;
  const close = () => {
    if (locked) return;
    if (navigation.dirty) setDiscard('application');
    else onClose();
  };
  const closePage = (force = false) => {
    if (operation.isBusy() || (!force && !operation.isSelected())) return;
    if (!force && (pageDraft.nameLocalization || pageDraft.description)) {
      setDiscard('page');
      return;
    }
    setCreateOpen(false);
    setPageDraft({});
    setError('');
  };
  const mutatePage = async (values?: CreatePage) => {
    if (
      !pageMutationAvailable ||
      (values
        ? !createOpen || !permissions?.canAddPage
        : !deleteTarget || !permissions?.canDeletePage || !draftPage(deleteTarget))
    )
      return;
    const controller = operation.begin();
    if (!controller) return;
    setError('');
    try {
      const options = {signal: controller.signal, notifyOnError: false};
      if (values) await post(url + '/pages', {...values, name: values.nameLocalization.defaultValue}, options);
      else
        await request(url + '/pages', {
          ...options,
          method: 'DELETE',
          json: [{id: deleteTarget!.id, expectedUpdatedAt: deleteTarget!.updatedAt}],
        });
      if (!operation.current(controller.signal)) return;
      setCreateOpen(false);
      setPageDraft({});
      setDeleteTarget(undefined);
      refresh();
      void navigation.query.refetch();
    } catch (cause) {
      if (operation.current(controller.signal))
        setError(
          resolveApiErrorMessage(
            cause,
            values ? t('app.page.createFailed', '添加页面失败') : t('app.deleteFailed', '删除失败'),
          ),
        );
    } finally {
      operation.finish(controller);
    }
  };
  const save = () => {
    if (locked) return;
    if (navigation.pending) void navigation.write();
    else basicForm.current?.submit();
  };
  const retry = (event: () => void) => (
    <TableActions
      selectedKeys={[]}
      selectedRows={[]}
      buttons={[{key: 'retry', sort: 0, text: t('app.retry', '重试')}]}
      onButtonEvents={{retry: event}}
    />
  );

  const showForms = permissions?.canManageForms === true;

  return (
    <ResourceDrawer
      open
      locked={locked}
      rootClassName="app-application-details"
      title={application?.name ?? t('app.application.detail', '应用详情')}
      placement="right"
      defaultWidth={1080}
      push={false}
      onClose={close}
    >
      {detail.error && (
        <Alert
          type="error"
          showIcon
          title={t('app.application.detailFailed', '应用详情加载失败')}
          action={retry(() => void detail.refetch())}
        />
      )}
      {!application && !detail.error && <Spin />}
      {application && (
        <div className={'app-details-content' + (showForms ? '' : ' app-details-no-forms')}>
          {navigation.query.error && (
            <Alert
              type="error"
              showIcon
              title={t('app.navigation.loadFailed', '目录配置加载失败')}
              action={retry(() => void navigation.query.refetch())}
            />
          )}
          {navigation.error && <Alert type="error" showIcon title={navigation.error} />}
          {canEdit && navigation.pending && (
            <Alert
              type="warning"
              showIcon
              title={t('app.navigation.pending', '有待同步的目录配置。可重试同步，或取消尚未生效的操作。')}
            />
          )}

          <section className="app-details-section app-details-overview">
            {canEdit && (navigation.dirty || navigation.pending) && (
              <div className="app-details-save-bar">
                <TableActions
                  selectedKeys={[]}
                  selectedRows={[]}
                  buttons={[
                    ...(navigation.stale
                      ? [
                          {
                            key: 'reload',
                            sort: 0,
                            icon: 'ReloadOutlined',
                            text: t('app.navigation.reload', '重新载入并放弃修改'),
                            disabled: locked,
                          },
                        ]
                      : [
                          {
                            key: 'save',
                            sort: 0,
                            icon: 'SaveOutlined',
                            type: 'primary' as const,
                            text: navigation.pending ? t('app.retry', '重试') : t('app.navigation.save', '保存'),
                            disabled: locked || !!navigation.query.error || !!detail.error,
                          },
                          ...(navigation.pending
                            ? [
                                {
                                  key: 'cancel',
                                  sort: 1,
                                  text: t('app.navigation.cancelPending', '取消待同步操作'),
                                  disabled: locked || !!navigation.query.error,
                                },
                              ]
                            : []),
                        ]),
                  ]}
                  onButtonEvents={{
                    save,
                    cancel: () => void navigation.write(true),
                    reload: () => void navigation.reload(),
                  }}
                />
              </div>
            )}

            <div className="app-details-overview-grid">
              <div className="app-details-panel">
                <h4 className="app-details-panel-title">
                  {createIcon('InfoCircleOutlined')}
                  <span>{t('app.application.information', '基础信息')}</span>
                </h4>
                <ApplicationInformation
                  application={application}
                  navigation={navigation}
                  canEdit={canEdit}
                  form={basicForm}
                />
              </div>

              <div className="app-details-panel app-details-menu-panel">
                <div className="app-details-panel-header">
                  <h4 className="app-details-panel-title">
                    {createIcon('ApartmentOutlined')}
                    <span>{t('app.application.menu', '菜单设置')}</span>
                  </h4>
                  <span className="app-details-panel-summary">
                    {t('app.navigation.summary', '{pages} 个页面 · {dirs} 个目录', {
                      pages: pages.length,
                      dirs: navigation.configuration?.directories.length ?? 0,
                    })}
                  </span>
                </div>
                <ApplicationMenu
                  applicationId={applicationId}
                  pages={pages}
                  navigation={navigation}
                  canEdit={canEdit}
                  canAddPage={permissions?.canAddPage === true}
                  canDeletePage={permissions?.canDeletePage === true}
                  locked={locked || !!detail.error}
                  onEditingChange={setMenuEditing}
                  onAddPage={() => {
                    if (locked || !pageMutationAvailable || !operation.isSelected()) return;
                    setError('');
                    setCreateOpen(true);
                  }}
                  onDeletePage={(page) => {
                    if (locked || !pageMutationAvailable || !operation.isSelected()) return;
                    setError('');
                    setDeleteTarget(page);
                  }}
                />
              </div>
            </div>
          </section>

          {showForms && (
            <section className="app-details-section app-details-forms-section">
              <h4 className="app-details-panel-title">
                {createIcon('FormOutlined')}
                <span>{t('app.form.manage', '表单管理')}</span>
              </h4>
              <Suspense fallback={<Spin />}>
                <ApplicationForms
                  applicationId={applicationId}
                  applicationName={application.name}
                  pages={pages}
                  active={showForms}
                  detailFailed={!!detail.error}
                  locked={operation.busy || menuEditing || navigation.busy}
                  onInteractionLockChange={setFormsLocked}
                  onChanged={refresh}
                  onOpenFormDesigner={onOpenFormDesigner}
                />
              </Suspense>
            </section>
          )}
        </div>
      )}
      <ResourceDrawer
        rootClassName="app-page-create"
        title={t('app.page.create', '添加页面')}
        open={createOpen}
        locked={operation.busy || discard === 'page'}
        placement="right"
        defaultWidth={520}
        push={false}
        onClose={() => closePage()}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'cancel',
                sort: 0,
                text: t('app.cancel', '取消'),
                disabled: operation.busy || discard === 'page' || !operation.selected,
              },
              {
                key: 'create',
                sort: 1,
                type: 'primary',
                text: t('app.create', '创建'),
                loading: operation.busy,
                disabled:
                  operation.busy ||
                  discard === 'page' ||
                  !operation.selected ||
                  !permissions?.canAddPage ||
                  !pageMutationAvailable,
              },
            ]}
            onButtonEvents={{
              cancel: () => closePage(),
              create: () => {
                if (!operation.isBusy()) pageForm.current?.submit();
              },
            }}
          />
        }
      >
        <div style={{display: 'flex', flexDirection: 'column', gap: 12}}>
          {error && <Alert showIcon type="error" title={error} />}
          <SForm
            ref={pageForm}
            hideSubmit
            disabled={operation.busy || discard === 'page'}
            schema={{
              type: 'object',
              required: ['nameLocalization'],
              properties: {
                nameLocalization: localizedTextSchema(t('app.page.name', '页面名称'), 100),
                description: {type: 'string', maxLength: 500, title: t('app.page.description', '说明')},
              },
            }}
            uiSchema={{description: {'ui:widget': 'textarea'}}}
            formData={pageDraft}
            onChange={({formData}, changed) => {
              if (changed && !operation.isBusy()) setPageDraft(formData ?? {});
            }}
            onSubmit={({formData}) => {
              if (formData) void mutatePage(formData as CreatePage);
            }}
          />
        </div>
      </ResourceDrawer>
      <DeleteConfirmation
        open={!!deleteTarget && operation.selected}
        pending={operation.busy}
        error={error}
        onConfirm={() => void mutatePage()}
        onCancel={() => {
          if (!operation.isBusy()) setDeleteTarget(undefined);
        }}
      >
        {deleteTarget && t('app.page.deleteConfirmation', '永久删除附属页面「{name}」？', {name: deleteTarget.name})}
      </DeleteConfirmation>
      <Modal
        wrapClassName="app-discard-draft"
        open={!!discard && operation.selected}
        destroyOnHidden={!discard}
        title={t('app.draft.discardTitle', '放弃未保存的修改？')}
        onCancel={() => setDiscard(undefined)}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {key: 'continue', sort: 0, text: t('app.draft.continue', '继续编辑')},
              {key: 'discard', sort: 1, text: t('app.draft.discard', '放弃修改'), danger: true, type: 'primary'},
            ]}
            onButtonEvents={{
              continue: () => setDiscard(undefined),
              discard: () => {
                const target = discard;
                setDiscard(undefined);
                if (target === 'page') closePage(true);
                else onClose();
              },
            }}
          />
        }
      />
    </ResourceDrawer>
  );
}
