import {emptyPage, type Page} from '@simplepoint/shared/types/request';
import type {IChangeEvent} from '@rjsf/core';
import Table from '../Table';
import DeleteConfirmation from '../Table/DeleteConfirmation';
import type {TableButtonProps} from '../Table';
import TreeTable from '../TreeTable';
import {Alert, Button, Drawer, Empty, Modal, Space} from 'antd';
import {LoadingBoundary, LoadingPlaceholder} from '../LoadingFeedback';
import {createIcon} from '@simplepoint/shared/types/icon';
import type {TableSchema} from '@simplepoint/shared/hooks/useSchema';
import type {ControlledSimpleTableProps, SimpleTableFormData, SimpleTableProps, SimpleTableRecord} from './types';
import {useSimpleTableController} from './useSimpleTableController';
import {hasRecordIdentity} from './recordIdentity';
import {projectedFormData} from './formSchema';
import {lazy, Suspense, useEffect, useMemo, useRef, useState} from 'react';
import {serverErrorSchema} from '../../shared/validation/server';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';

const SForm = lazy(() => import('../SForm'));

function SchemaTable<
  T extends object = SimpleTableRecord,
  TFormData = SimpleTableFormData,
  TEditing = T,
>(props: SimpleTableProps<T, TFormData, TEditing>) {
  const selected = usePageSelected();
  const controller = useSimpleTableController<T, TFormData, TEditing>(props);
  const {t} = controller;
  const {data: schemaData, formSchema, error: schemaError, retry: retrySchema, dictionariesError, retryDictionaries} = controller.schema;
  const {bootLoading, tableLoading, submitLoading, submitError, deleteOpen, drawerSchemaLoading, hasSchemaError, hasPageError, showPageWarning} = controller.status;
  const {data: pageData, filters, buttons} = controller.table;
  const {open: drawerOpen, editingRecord, setOpen: setDrawerOpen} = controller.drawer;
  const formErrors = useMemo(() => serverErrorSchema(controller.status.submitViolations, formSchema ?? schemaData?.schema, t),
    [controller.status.submitViolations, formSchema, schemaData?.schema, t]);
  const {defaultEvents, handleFormSubmit, retryPage} = controller.actions;
  const drawerWasOpenRef = useRef(false);
  const [dirty, setDirty] = useState(false);
  const [discard, setDiscard] = useState(false);
  const discardRef = useRef(false);
  const changeDiscard = (next: boolean) => {discardRef.current = next; setDiscard(next);};
  const [formDraft, setFormDraft] = useState<TFormData>(() =>
    ((editingRecord ?? props.initialValues ?? {}) as TFormData),
  );

  const formInput = useMemo(
    () => projectedFormData(schemaData?.schema, formSchema ?? schemaData?.schema, formDraft),
    [schemaData?.schema, formSchema, formDraft],
  );

  // RJSF treats formData as controlled state. Recreating an empty object while a
  // request is in flight makes it discard the user's input when server-side
  // validation fails. Start a fresh draft only when a new drawer session opens;
  // loading/error rerenders then keep the same draft intact.
  useEffect(() => {
    if (drawerOpen && !drawerWasOpenRef.current) {
      setFormDraft((editingRecord ?? props.initialValues ?? {}) as TFormData);
      setDirty(false);
    }
    if (!drawerOpen) {setDirty(false); changeDiscard(false);}
    drawerWasOpenRef.current = drawerOpen;
  }, [drawerOpen, editingRecord, props.initialValues]);
  const hasUnidentifiableRows = pageData?.content?.some((row: unknown) => !hasRecordIdentity(row)) ?? false;
  const buttonEvents = {
    ...defaultEvents,
    ...(props.customButtonEvents ?? {}),
  };
  // The server schema already filters buttons by the current authorization context.
  // Do not infer edit permission from page-local custom buttons.
  const editButton = schemaData?.buttons?.find((button: {key?: string}) => button.key === 'edit');

  const renderPageError = () => (
    <Alert
      type="error"
      showIcon
      message={t('table.loadFail', '加载失败')}
      description={controller.status.pageErrorMessage}
      action={
        <Space wrap>
          {(Object.keys(filters).length > 0 || controller.table.sorter) && (
            <Button size="small" onClick={() => controller.table.onQueryChange(props.initialFilters ?? {}, undefined)}>
              {t('table.query.reset', '重置筛选与排序')}
            </Button>
          )}
          <Button size="small" onClick={() => void retryPage()}>
            {t('table.retry', '重试')}
          </Button>
        </Space>
      }
    />
  );

  const renderSchemaError = () => (
    <Alert
      type="error"
      showIcon
      message={t('table.loadFail', '加载失败')}
      description={(schemaError as Error)?.message ?? t('table.schemaLoadFail', '页面结构加载失败，请稍后重试。')}
      action={
        <Button size="small" onClick={() => void retrySchema()}>
          {t('table.retry', '重试')}
        </Button>
      }
    />
  );

  return (
    <div data-resource={props.baseUrl} style={{flex: 1, minHeight: 0, height: '100%', display: 'flex', flexDirection: 'column'}}>
      {bootLoading ? (
        <LoadingPlaceholder />
      ) : hasSchemaError ? (
        <div style={{padding: 16}}>
          {renderSchemaError()}
        </div>
      ) : (
        <div style={{flex: 1, minHeight: 0, display: 'flex', flexDirection: 'column'}}>
          {hasPageError || showPageWarning ? (
            <div style={{padding: '0 0 16px 0', flexShrink: 0}}>
              {renderPageError()}
            </div>
          ) : null}
          {hasUnidentifiableRows && <Alert type="info" showIcon style={{marginBottom: 12, flexShrink: 0}}
            message={t('table.restrictedRecordIdentity', '部分记录的标识不可用，无法选择、展开或执行记录操作。请检查当前角色的字段权限。')}/>}
          {(() => {
            const tableProps = {
              cards: props.cards,
              rowActions: props.rowActions,
              refresh: controller.table.refresh,
              pageable: (pageData ?? emptyPage) as Page<T>,
              schema: schemaData?.schema ?? [],
              columnOverrides: props.columnOverrides,
              filters,
              sorter: controller.table.sorter,
              onQueryChange: controller.table.onQueryChange,
              virtual: props.virtual ?? true,
              onChange: controller.table.onChange,
              onFilterChange: controller.table.onFilterChange,
              storageKey: props.storageKey ?? `${props.baseUrl}:${props.name}`,
              onButtonEvents: buttonEvents,
              isButtonVisible: props.isButtonVisible,
              isButtonDisabled: (button: TableButtonProps, keys: React.Key[], rows: T[]) =>
                tableLoading || submitLoading || deleteOpen || props.isButtonVisible?.(button, rows) === false || !!props.isButtonDisabled?.(button, keys, rows),
              onRowDoubleClick: props.onRowDoubleClick ?? (editButton && buttonEvents[editButton.key]
                ? (record: T, key: React.Key) => {
                  if (props.isButtonVisible?.(editButton, [record]) === false || props.isButtonDisabled?.(editButton, [key], [record])) return;
                  if (tableLoading || submitLoading || deleteOpen) return;
                  buttonEvents[editButton.key]([key], [record], editButton);
                }
                : undefined),
              onRowClick: props.onRowClick,
              rowSelection: {
                ...props.rowSelection,
                isRowSelectable: (record: T) => !submitLoading && !deleteOpen && hasRecordIdentity(record)
                  && props.rowSelection?.isRowSelectable?.(record) !== false,
              },
              onSelectionChange: props.onSelectionChange,
              selectionResetKey: controller.table.selectionResetKey,
              buttons,
              loading: tableLoading || submitLoading,
              refreshDisabled: controller.table.refreshDisabled || deleteOpen,
            };
            if (props.renderContent) return props.renderContent({
              data: pageData, buttons, onButtonEvents: buttonEvents,
              isButtonVisible: tableProps.isButtonVisible, isButtonDisabled: tableProps.isButtonDisabled,
              loading: tableLoading || submitLoading, failed: hasPageError || showPageWarning,
            });
            return props.tree
              ? <TreeTable<T> {...tableProps} {...props.tree} />
              : <Table<T> {...tableProps} />;
          })()}
        </div>
      )}

      <Drawer
        rootClassName="sp-simple-table-drawer"
        closable={!submitLoading && !props.formCloseDisabled}
        title={props.drawerTitle ?? (
          <span style={{display: 'inline-flex', alignItems: 'center', justifyContent: 'center', width: 32, height: 32}}>
            {createIcon(editingRecord ? 'EditOutlined' : 'PlusOutlined')}
          </span>
        )}
        placement="right"
        width={props.drawerWidth ?? 480}
        open={drawerOpen && selected}
        maskClosable={!submitLoading && !props.formCloseDisabled && !discard}
        keyboard={!submitLoading && !props.formCloseDisabled && !discard}
        onClose={() => {
          if (discardRef.current || !controller.drawer.canClose()) {
            return;
          }
          if (props.confirmDiscard && dirty) changeDiscard(true);
          else setDrawerOpen(false);
        }}
        destroyOnHidden={!drawerOpen}
      >
        <LoadingBoundary local label={t('loading', '加载中...')}>
        {drawerSchemaLoading ? (
          <LoadingPlaceholder />
        ) : schemaError ? (
          renderSchemaError()
        ) : dictionariesError ? (
          <Alert
            type="error"
            showIcon
            title={t('table.loadFail', '加载失败')}
            description={(dictionariesError as Error).message}
            action={<Button onClick={() => void retryDictionaries()}>{t('table.retry', '重试')}</Button>}
          />
        ) : !schemaData ? (
          <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={t('table.noSchema', '暂无可用表单')} />
        ) : (
          <Suspense fallback={<LoadingPlaceholder />}>
            {submitError && <Alert type="error" showIcon title={submitError} />}
            {props.renderForm ? props.renderForm({
              formData: formInput, editingRecord, disabled: submitLoading || discard || !drawerOpen || !selected,
              readOnly: Boolean(props.formReadOnly), submitting: submitLoading,
              onChange: (next, options) => {
                if (controller.status.isSubmitting() || discardRef.current) return;
                controller.actions.clearFormViolations(); setFormDraft(next);
                if (options?.dirty !== false) setDirty(true);
              },
              onSubmit: async formData => {
                if (!discardRef.current && controller.actions.beginFormSubmit()) {
                  await handleFormSubmit({formData} as IChangeEvent);
                }
              },
            }) : <SForm
              fields={props.formFields}
              schema={formSchema ?? schemaData.schema}
              uiSchema={typeof props.formUiSchema === 'function' ? props.formUiSchema(formDraft, (formSchema ?? schemaData.schema) as TableSchema, editingRecord) : props.formUiSchema}
              formData={formInput}
              extraErrors={formErrors}
              onChange={(event, id) => {
                if (controller.status.isSubmitting() || discardRef.current) return;
                const next = (event.formData ?? {}) as TFormData;
                controller.actions.clearFormViolations();
                setFormDraft(props.formDataTransform ? props.formDataTransform(next, formDraft) : next);
                // RJSF fires onChange without an id during initial/schema default hydration;
                // keep the hydrated defaults in formDraft without falsely marking the drawer dirty.
                if (id !== undefined) setDirty(true);
              }}
              onSubmit={handleFormSubmit}
              onBeforeSubmit={() => !discardRef.current && controller.actions.beginFormSubmit()}
              onError={controller.actions.handleFormError}
              submitLoading={submitLoading}
              submitDisabled={discard}
              readonly={props.formReadOnly}
              disabled={submitLoading || discard}
              customValidate={props.formCustomValidate}
            />}
          </Suspense>
        )}
        </LoadingBoundary>
        {/* Keep the confirmation in its owning drawer's overlay context, including nested drawers. */}
        <Modal wrapClassName="sp-simple-table-discard" open={discard && selected && drawerOpen} title={t('personal.discard', '放弃未保存的修改？')}
          onCancel={() => {if (controller.drawer.canClose()) changeDiscard(false);}}
          onOk={() => {if (controller.drawer.canClose()) {changeDiscard(false); setDrawerOpen(false);}}}
          okText={t('personal.discardConfirm', '放弃修改')} cancelText={t('personal.continueEditing', '继续编辑')} />
      </Drawer>
      <DeleteConfirmation className="sp-simple-table-delete" open={controller.deletion.open}
        pending={submitLoading} error={controller.deletion.error}
        onConfirm={() => void controller.deletion.confirm()} onCancel={controller.deletion.cancel}>
        {props.permanentDelete
          ? t('table.confirmPermanentDeleteContent', '永久删除选中的 {count} 条记录？', {count: controller.deletion.count})
          : t('table.confirmDeleteContent', '确定要删除选中的 {count} 条数据吗？', {count: controller.deletion.count})}
      </DeleteConfirmation>
    </div>
  );
}

function ControlledTable<T extends object = SimpleTableRecord>({mode: _mode, ...props}: ControlledSimpleTableProps<T>) {
  const {ensure, locale} = useI18n();
  useEffect(() => { void ensure(['table']); }, [ensure, locale]);
  return <Table<T> {...props} />;
}

/** Keep the schema-driven and externally controlled lifecycles in separate components. */
const App = <
  T extends object = SimpleTableRecord,
  TFormData = SimpleTableFormData,
  TEditing = T,
>(props: SimpleTableProps<T, TFormData, TEditing> | ControlledSimpleTableProps<T>) => {
  if ('mode' in props) {
    return <ControlledTable<T> {...props} />;
  }
  return <SchemaTable<T, TFormData, TEditing> {...props} />;
};

export default App;
