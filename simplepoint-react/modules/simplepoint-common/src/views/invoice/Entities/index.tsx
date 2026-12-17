import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import {useRemoteList} from '@simplepoint/components/DataTable/useRemoteList';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import DeleteConfirmation from '@simplepoint/components/Table/DeleteConfirmation';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {usePageRetention, usePageSelected} from '@simplepoint/shared/page/hooks';
import {Alert, App, Space, Tag, Typography} from 'antd';
import {useCallback, useEffect, useMemo, useState} from 'react';
import {type BudgetBasis, type InvoiceEntityView, invoiceApi, invoicePageUrls, type TaxpayerType} from '@/api/invoice';
import {enrichQuerySchemaEnums} from '../components/invoiceSchema';
import {useInvoiceCapabilities} from '../components/useInvoiceCapabilities';
import EntityDrawer, {defaultEntityFormValues, type EntityFormValues, toEntityFormValues} from './EntityDrawer';

const I18N_NAMESPACES = ['invoice', 'table', 'common'];

function InvoiceEntitiesSession() {
  const {t, locale, ensure} = useI18n();
  const {message} = App.useApp();
  const pageSelected = usePageSelected();
  const operation = useOperationScope(invoicePageUrls.entities);

  useEffect(() => {
    void ensure(I18N_NAMESPACES);
  }, [ensure, locale]);

  const {capabilities, loading: loadingCaps} = useInvoiceCapabilities(pageSelected);
  const list = useRemoteList<InvoiceEntityView>(invoicePageUrls.entities, pageSelected);

  const [drawerOpen, setDrawerOpen] = useState(false);
  const [editingEntity, setEditingEntity] = useState<InvoiceEntityView | null>(null);
  const [formData, setFormData] = useState<EntityFormValues>(() => defaultEntityFormValues(false));
  const [saving, setSaving] = useState(false);

  const [deletingEntity, setDeletingEntity] = useState<InvoiceEntityView | null>(null);
  const [deletingBusy, setDeletingBusy] = useState(false);
  const [deleteError, setDeleteError] = useState('');

  const hasActiveOverlay = drawerOpen || Boolean(deletingEntity);
  const busy = saving || deletingBusy || operation.busy;
  usePageRetention(!hasActiveOverlay && !busy, hasActiveOverlay || busy);

  const canManage = capabilities.canManageEntities;

  const enrichedQuery = useMemo(() => {
    const baseQuery = list.tableProps.query;
    if (!baseQuery || baseQuery.mode !== 'remote') return baseQuery;
    const schema = enrichQuerySchemaEnums(baseQuery.schema, {
      taxpayerType: [
        {const: 'GENERAL', title: t('invoice.entities.taxpayer.general', '一般纳税人')},
        {const: 'SMALL_SCALE', title: t('invoice.entities.taxpayer.smallScale', '小规模纳税人')},
      ],
      defaultBudgetBasis: [
        {const: 'GROSS', title: t('invoice.budgetBasis.grossShort', '价税合计（含税）')},
        {
          const: 'EXCL_DEDUCTIBLE_TAX',
          title: t('invoice.budgetBasis.exclTaxShort', '不含税（进项税单列）'),
        },
      ],
    });
    return schema ? {...baseQuery, schema} : baseQuery;
  }, [list.tableProps.query, t]);

  const openCreate = useCallback(() => {
    if (!canManage || busy || hasActiveOverlay || !operation.isSelected()) return;
    setEditingEntity(null);
    setFormData(defaultEntityFormValues(list.page.page.totalElements === 0));
    setDrawerOpen(true);
  }, [busy, canManage, hasActiveOverlay, list.page.page.totalElements, operation]);

  const openEdit = useCallback(
    (row: InvoiceEntityView) => {
      if (!canManage || busy || hasActiveOverlay || !operation.isSelected()) return;
      setEditingEntity(structuredClone(row));
      setFormData(toEntityFormValues(row));
      setDrawerOpen(true);
    },
    [busy, canManage, hasActiveOverlay, operation],
  );

  const closeDrawer = useCallback(() => {
    if (saving) return;
    setDrawerOpen(false);
    setEditingEntity(null);
  }, [saving]);

  const handleSave = useCallback(
    async (values: EntityFormValues) => {
      if (!canManage) return;
      const req = operation.begin();
      if (!req) return;
      setSaving(true);
      try {
        const payload = {
          entityName: values.entityName.trim(),
          taxNo: values.taxNo.trim(),
          taxpayerType: values.taxpayerType,
          defaultBudgetBasis: values.defaultBudgetBasis,
          defaultEntity: values.defaultEntity === true,
          enabled: values.enabled !== false,
        };
        if (editingEntity) {
          await invoiceApi.updateEntity(editingEntity.id, payload, req.signal);
        } else {
          await invoiceApi.createEntity(payload, req.signal);
        }
        if (!operation.current(req.signal)) return;
        if (operation.isSelected()) {
          message.success(
            editingEntity
              ? t('invoice.entities.updated', '核算主体抬头已更新')
              : t('invoice.entities.created', '核算主体抬头已创建'),
          );
        }
        setDrawerOpen(false);
        setEditingEntity(null);
        await list.refresh();
      } catch (cause) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(resolveApiErrorMessage(cause, t('invoice.entities.saveFailed', '保存核算主体失败')));
        }
      } finally {
        operation.finish(req);
        if (operation.current()) setSaving(false);
      }
    },
    [canManage, editingEntity, list, message, operation, t],
  );

  const handleConfirmDelete = useCallback(async () => {
    if (!deletingEntity || !canManage) return;
    const req = operation.begin();
    if (!req) return;
    setDeletingBusy(true);
    setDeleteError('');
    try {
      await invoiceApi.deleteEntity(deletingEntity.id, req.signal);
      if (!operation.current(req.signal)) return;
      if (operation.isSelected()) {
        message.success(t('invoice.entities.deleted', '已删除核算主体'));
      }
      setDeletingEntity(null);
      await list.refresh();
    } catch (cause) {
      if (operation.current(req.signal) && operation.isSelected()) {
        setDeleteError(resolveApiErrorMessage(cause, t('invoice.entities.deleteFailed', '删除核算主体失败')));
      }
    } finally {
      operation.finish(req);
      if (operation.current()) setDeletingBusy(false);
    }
  }, [canManage, deletingEntity, list, message, operation, t]);

  const columns = useMemo<ColumnsType<InvoiceEntityView>>(
    () => [
      {
        title: t('invoice.entities.entityName', '核算主体抬头'),
        dataIndex: 'entityName',
        key: 'entityName',
        width: 260,
        render: (name: string, row) => (
          <Space wrap size={6}>
            <Typography.Text strong>{name}</Typography.Text>
            {row.defaultEntity ? <Tag color="blue">{t('invoice.entities.defaultBadge', '默认抬头')}</Tag> : null}
          </Space>
        ),
      },
      {
        title: t('invoice.entities.taxNo', '纳税人识别号'),
        dataIndex: 'taxNo',
        key: 'taxNo',
        width: 220,
        render: (val: string) => <Typography.Text copyable>{val || '—'}</Typography.Text>,
      },
      {
        title: t('invoice.entities.taxpayerType', '纳税人资格'),
        dataIndex: 'taxpayerType',
        key: 'taxpayerType',
        width: 140,
        render: (val: TaxpayerType) => (
          <Tag color={val === 'GENERAL' ? 'green' : 'default'}>
            {val === 'GENERAL'
              ? t('invoice.entities.taxpayer.general', '一般纳税人')
              : t('invoice.entities.taxpayer.smallScale', '小规模纳税人')}
          </Tag>
        ),
      },
      {
        title: t('invoice.entities.defaultBudgetBasis', '默认预算扣减口径'),
        dataIndex: 'defaultBudgetBasis',
        key: 'defaultBudgetBasis',
        width: 195,
        render: (val: BudgetBasis) => (
          <Tag color={val === 'EXCL_DEDUCTIBLE_TAX' ? 'purple' : 'blue'}>
            {val === 'EXCL_DEDUCTIBLE_TAX'
              ? t('invoice.budgetBasis.exclTaxShort', '不含税（进项税单列）')
              : t('invoice.budgetBasis.grossShort', '价税合计（含税）')}
          </Tag>
        ),
      },
      {
        title: t('invoice.entities.defaultEntity', '默认抬头'),
        dataIndex: 'defaultEntity',
        key: 'defaultEntity',
        width: 100,
        render: (val: boolean) => (
          <StatusTag label={val ? t('common.yes', '是') : t('common.no', '否')} tone={val ? 'processing' : 'neutral'} />
        ),
      },
      {
        title: t('invoice.entities.enabled', '状态'),
        dataIndex: 'enabled',
        key: 'enabled',
        width: 100,
        render: (enabled: boolean) => (
          <StatusTag
            label={enabled ? t('common.enabled', '启用') : t('common.disabled', '停用')}
            tone={enabled ? 'success' : 'neutral'}
          />
        ),
      },
      {
        title: t('invoice.field.createdAt', '创建时间'),
        dataIndex: 'createdAt',
        key: 'createdAt',
        width: 175,
        render: (val: string | null | undefined) => (val ? formatDateTime(val, locale) : '—'),
      },
      ...(canManage
        ? [
            {
              title: t('table.actions', '操作'),
              key: 'actions',
              fixed: 'right' as const,
              width: 155,
              render: (_: unknown, row: InvoiceEntityView) => (
                <TableActions
                  appearance="row"
                  selectedKeys={[row.id]}
                  selectedRows={[row]}
                  buttons={[
                    {
                      key: 'edit',
                      sort: 0,
                      icon: 'EditOutlined',
                      text: t('invoice.entities.edit', '编辑'),
                      disabled: busy || hasActiveOverlay,
                      onClick: () => openEdit(row),
                    },
                    {
                      key: 'delete',
                      sort: 1,
                      danger: true,
                      icon: 'DeleteOutlined',
                      text: t('invoice.entities.delete', '删除'),
                      disabled: busy || hasActiveOverlay,
                      onClick: () => {
                        setDeleteError('');
                        setDeletingEntity(structuredClone(row));
                      },
                    },
                  ]}
                />
              ),
            },
          ]
        : []),
    ],
    [busy, canManage, hasActiveOverlay, locale, openEdit, t],
  );

  return (
    <div
      style={{
        height: '100%',
        minHeight: 0,
        minWidth: 0,
        display: 'flex',
        flexDirection: 'column',
        gap: 10,
        overflow: 'hidden',
      }}
    >
      {list.error ? (
        <Alert
          type="error"
          showIcon
          style={{flexShrink: 0}}
          title={resolveApiErrorMessage(list.error, t('invoice.entities.loadFailed', '加载核算主体抬头失败'))}
          action={
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'retry',
                  sort: 0,
                  text: t('table.retry', '重试'),
                  disabled: busy,
                  onClick: list.retry,
                },
              ]}
            />
          }
        />
      ) : null}

      <DataTable<InvoiceEntityView>
        {...list.tableProps}
        fitContainer
        defaultOrder="provided"
        selectable={false}
        rowKey="id"
        storageKey="invoice.entities"
        query={enrichedQuery}
        loading={Boolean(list.tableProps.loading) || loadingCaps}
        columns={list.columns(columns)}
        scroll={{x: 1180}}
        refresh={() => {
          if (!busy) void list.refresh();
        }}
        toolbarExtra={
          canManage ? (
            <TableActions
              appearance="toolbar"
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'add',
                  sort: 0,
                  type: 'primary',
                  icon: 'PlusOutlined',
                  text: t('invoice.entities.add', '新增核算主体抬头'),
                  disabled: busy || hasActiveOverlay,
                  onClick: openCreate,
                },
              ]}
            />
          ) : undefined
        }
      />

      <EntityDrawer
        open={drawerOpen}
        editing={editingEntity}
        formData={formData}
        saving={saving}
        onChange={setFormData}
        onSubmit={(values) => void handleSave(values)}
        onClose={closeDrawer}
      />

      <DeleteConfirmation
        open={Boolean(deletingEntity)}
        pending={deletingBusy}
        error={deleteError || undefined}
        title={t('invoice.entities.deleteConfirmTitle', '确认删除核算主体')}
        onConfirm={() => void handleConfirmDelete()}
        onCancel={() => {
          if (!deletingBusy) {
            setDeletingEntity(null);
            setDeleteError('');
          }
        }}
      >
        <Typography.Paragraph style={{marginBottom: 0}}>
          {t('invoice.entities.deleteConfirmContent', '确定删除核算主体“{name}”（税号 {taxNo}）吗？', {
            name: deletingEntity?.entityName ?? '',
            taxNo: deletingEntity?.taxNo ?? '—',
          })}
        </Typography.Paragraph>
      </DeleteConfirmation>
    </div>
  );
}

export default function InvoiceEntitiesPage() {
  const scope = useQueryScope();
  return <InvoiceEntitiesSession key={JSON.stringify(scope)} />;
}
