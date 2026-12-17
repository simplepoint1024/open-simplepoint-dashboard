import DataTable from '@simplepoint/components/DataTable';
import TraceabilityDrawer from '@simplepoint/components/FormComponents/Invoice/TraceabilityDrawer';
import TableActions from '@simplepoint/components/Table/Actions';
import DeleteConfirmation from '@simplepoint/components/Table/DeleteConfirmation';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {usePageRetention, usePageSelected} from '@simplepoint/shared/page/hooks';
import {Alert, App, Tabs, theme, Typography} from 'antd';
import {useCallback, useEffect, useMemo, useState} from 'react';
import {
  type CreateManualInvoiceRequest,
  formatInvoiceMoney,
  getVerifyStatusPresentation,
  type InvoiceRecordView,
  invoiceApi,
  invoicePageUrls,
  type ShareGrantView,
  toMoneyString,
} from '@/api/invoice';
import {buildInvoiceRecordEnumOptions, buildWalletColumns} from '../components/invoiceColumns';
import {useInvoiceCapabilities} from '../components/useInvoiceCapabilities';
import {useScopedInvoiceList} from '../components/useScopedRemoteList';
import WalletEditorDrawer, {
  defaultManualInvoiceForm,
  type ManualInvoiceFormValues,
  toManualInvoiceFormValues,
} from '../components/WalletEditorDrawer';
import WalletShareDrawer, {type ShareFormValues} from '../components/WalletShareDrawer';
import WalletUploadDrawer, {type WalletUploadNotice} from '../components/WalletUploadDrawer';

type WalletQueueScope = 'MINE' | 'SHARED' | 'ALL';

const I18N_NAMESPACES = ['invoice', 'table', 'common'];

function InvoiceWalletSession() {
  const {t, locale, ensure} = useI18n();
  const {message} = App.useApp();
  const {token} = theme.useToken();
  const pageSelected = usePageSelected();
  const operation = useOperationScope(invoicePageUrls.wallet);

  useEffect(() => {
    void ensure(I18N_NAMESPACES);
  }, [ensure, locale]);

  const {capabilities, loading: loadingCaps} = useInvoiceCapabilities(pageSelected);
  const [scopeFilter, setScopeFilter] = useState<WalletQueueScope>('MINE');

  const enumOptions = useMemo(() => buildInvoiceRecordEnumOptions(), []);
  const extraParams = useMemo(() => ({scope: scopeFilter}), [scopeFilter]);
  const walletList = useScopedInvoiceList<InvoiceRecordView>(
    invoicePageUrls.wallet,
    pageSelected,
    extraParams,
    enumOptions,
  );

  const [uploadDrawerOpen, setUploadDrawerOpen] = useState(false);
  const [uploading, setUploading] = useState(false);
  const [uploadNotice, setUploadNotice] = useState<WalletUploadNotice | null>(null);

  const [editorOpen, setEditorOpen] = useState(false);
  const [editingRow, setEditingRow] = useState<InvoiceRecordView | null>(null);
  const [manualFormData, setManualFormData] = useState<ManualInvoiceFormValues>(defaultManualInvoiceForm);
  const [savingManual, setSavingManual] = useState(false);

  const [shareInvoice, setShareInvoice] = useState<InvoiceRecordView | null>(null);
  const [shareGrants, setShareGrants] = useState<ShareGrantView[]>([]);
  const [loadingShares, setLoadingShares] = useState(false);
  const [savingShare, setSavingShare] = useState(false);
  const [shareFormData, setShareFormData] = useState<ShareFormValues>({grantTargetType: 'USER'});

  const [traceInvoiceId, setTraceInvoiceId] = useState<string | null>(null);

  const [deletingRow, setDeletingRow] = useState<InvoiceRecordView | null>(null);
  const [deletingBusy, setDeletingBusy] = useState(false);
  const [deleteError, setDeleteError] = useState('');

  const hasActiveOverlay =
    uploadDrawerOpen || editorOpen || Boolean(shareInvoice) || Boolean(traceInvoiceId) || Boolean(deletingRow);
  const busy = savingManual || savingShare || deletingBusy || uploading || operation.busy;
  usePageRetention(!hasActiveOverlay && !busy, hasActiveOverlay || busy);

  const loadShares = useCallback(
    async (invoiceId: string, signal?: AbortSignal) => {
      setLoadingShares(true);
      try {
        const list = await invoiceApi.listShares(invoiceId, signal);
        if (!signal?.aborted) setShareGrants(list ?? []);
      } catch (cause) {
        if (!signal?.aborted && pageSelected) {
          message.error(resolveApiErrorMessage(cause, t('invoice.share.loadFailed', '加载共享记录失败')));
        }
      } finally {
        if (!signal?.aborted) setLoadingShares(false);
      }
    },
    [message, pageSelected, t],
  );

  useEffect(() => {
    if (!shareInvoice) {
      setShareGrants([]);
      return;
    }
    const controller = new AbortController();
    void loadShares(shareInvoice.id, controller.signal);
    return () => controller.abort();
  }, [shareInvoice, loadShares]);

  const handleUploadFile = useCallback(
    async (file: File) => {
      if (!capabilities.canUploadWallet) return false;
      const req = operation.begin();
      if (!req) return false;
      setUploading(true);
      setUploadNotice(null);
      try {
        const res = await invoiceApi.uploadInvoice(file, {autoVerify: true}, req.signal);
        if (!operation.current(req.signal)) return false;
        if (res.duplicateReusable && res.existingInvoice) {
          setUploadNotice({
            type: 'info',
            title: t(
              'invoice.wallet.duplicateReuseTitle',
              '检测到该发票已在您的票夹中，剩余可用 {amount}，已为您定位！',
              {
                amount: formatInvoiceMoney(res.existingAvailableGross ?? res.existingInvoice.availableGross),
              },
            ),
            description: `${t('invoice.field.invoiceNo', '发票号码')} ${res.existingInvoice.invoiceNo} · ${res.existingInvoice.sellerName || '—'}`,
          });
        } else if (res.savedInvoices.length > 0) {
          setUploadNotice({
            type: 'success',
            title: t('invoice.wallet.uploadSuccessTitle', '成功识别并存入 {count} 张发票', {
              count: res.savedInvoices.length,
            }),
            description: res.warnings.length > 0 ? res.warnings.join('；') : undefined,
          });
        } else {
          setUploadNotice({
            type: 'warning',
            title: t('invoice.wallet.parseFallbackTitle', '文件已归档，但未提取到完整结构化票面'),
            description:
              res.warnings.join('；') ||
              t('invoice.wallet.parseFallbackHint', '您可点击「手工补录」完善发票要素后继续使用。'),
          });
        }
        await walletList.refresh();
      } catch (cause) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(resolveApiErrorMessage(cause, t('invoice.wallet.uploadFailed', '发票上传解析失败')));
        }
      } finally {
        operation.finish(req);
        if (operation.current()) setUploading(false);
      }
      return false;
    },
    [capabilities.canUploadWallet, message, operation, t, walletList],
  );

  const handleVerifyRow = useCallback(
    async (row: InvoiceRecordView) => {
      if (!capabilities.canUploadWallet && !capabilities.canVerify) return;
      const req = operation.begin();
      if (!req) return;
      try {
        const res = await invoiceApi.verifyInvoice(row.id, {stage: 'MANUAL'}, req.signal);
        if (!operation.current(req.signal)) return;
        if (operation.isSelected()) {
          message.success(
            res.message ||
              t('invoice.wallet.verifyDone', '验真完成：{status}', {
                status: getVerifyStatusPresentation(res.verifyStatus).label,
              }),
          );
        }
        await walletList.refresh();
      } catch (cause) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(resolveApiErrorMessage(cause, t('invoice.wallet.verifyFailed', '验真请求失败')));
        }
      } finally {
        operation.finish(req);
      }
    },
    [capabilities.canUploadWallet, capabilities.canVerify, message, operation, t, walletList],
  );

  const handleSaveManual = useCallback(
    async (values: ManualInvoiceFormValues) => {
      const allowed = editingRow ? capabilities.canEditWallet : capabilities.canUploadWallet;
      if (!allowed) return;
      const req = operation.begin();
      if (!req) return;
      setSavingManual(true);
      try {
        const payload: CreateManualInvoiceRequest = {
          invoiceCategory: values.invoiceCategory,
          invoiceNo: values.invoiceNo.trim(),
          invoiceCode: values.invoiceCode?.trim() || null,
          issueDate: values.issueDate || null,
          buyerName: values.buyerName?.trim() || null,
          buyerTaxNo: values.buyerTaxNo?.trim() || null,
          sellerName: values.sellerName?.trim() || null,
          sellerTaxNo: values.sellerTaxNo?.trim() || null,
          totalAmount: toMoneyString(values.totalAmount),
          amountExclTax:
            values.amountExclTax != null && values.amountExclTax > 0 ? toMoneyString(values.amountExclTax) : null,
          taxAmount: values.taxAmount != null && values.taxAmount >= 0 ? toMoneyString(values.taxAmount) : null,
          remark: values.remark?.trim() || null,
          autoVerify: values.autoVerify !== false,
          lines: values.goodsName?.trim()
            ? [
                {
                  lineNo: 1,
                  goodsName: values.goodsName.trim(),
                  lineGross: toMoneyString(values.totalAmount),
                  lineNet:
                    values.amountExclTax != null && values.amountExclTax > 0
                      ? toMoneyString(values.amountExclTax)
                      : undefined,
                  lineTax:
                    values.taxAmount != null && values.taxAmount >= 0 ? toMoneyString(values.taxAmount) : undefined,
                },
              ]
            : undefined,
        };
        if (editingRow) {
          await invoiceApi.updateInvoice(editingRow.id, payload, req.signal);
        } else {
          await invoiceApi.createManualInvoice(payload, req.signal);
        }
        if (!operation.current(req.signal)) return;
        if (operation.isSelected()) {
          message.success(
            editingRow
              ? t('invoice.wallet.updated', '发票信息已更新')
              : t('invoice.wallet.created', '发票已存入我的票夹'),
          );
        }
        setEditorOpen(false);
        setEditingRow(null);
        await walletList.refresh();
      } catch (cause) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(resolveApiErrorMessage(cause, t('invoice.wallet.saveFailed', '保存发票失败')));
        }
      } finally {
        operation.finish(req);
        if (operation.current()) setSavingManual(false);
      }
    },
    [capabilities.canEditWallet, capabilities.canUploadWallet, editingRow, message, operation, t, walletList],
  );

  const handleCreateShare = useCallback(
    async (values: ShareFormValues) => {
      if (!shareInvoice || !capabilities.canShareWallet) return;
      const req = operation.begin();
      if (!req) return;
      setSavingShare(true);
      try {
        await invoiceApi.createShare(
          shareInvoice.id,
          {
            grantTargetType: values.grantTargetType,
            grantTargetId: values.grantTargetType === 'TENANT_POOL' ? null : values.grantTargetId?.trim() || null,
            grantTargetName: values.grantTargetName?.trim() || null,
            maxShareGross:
              values.maxShareGross != null && values.maxShareGross > 0 ? toMoneyString(values.maxShareGross) : null,
          },
          req.signal,
        );
        if (!operation.current(req.signal)) return;
        if (operation.isSelected()) {
          message.success(t('invoice.share.created', '共享授权已生效，对方可直接在报销单选用本票剩余额度'));
        }
        setShareFormData({grantTargetType: values.grantTargetType});
        await Promise.all([loadShares(shareInvoice.id), walletList.refresh()]);
      } catch (cause) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(resolveApiErrorMessage(cause, t('invoice.share.createFailed', '创建共享授权失败')));
        }
      } finally {
        operation.finish(req);
        if (operation.current()) setSavingShare(false);
      }
    },
    [capabilities.canShareWallet, loadShares, message, operation, shareInvoice, t, walletList],
  );

  const handleRevokeShare = useCallback(
    async (grant: ShareGrantView) => {
      if (!shareInvoice || !capabilities.canShareWallet) return;
      const req = operation.begin();
      if (!req) return;
      try {
        await invoiceApi.revokeShare(shareInvoice.id, grant.id, req.signal);
        if (!operation.current(req.signal)) return;
        if (operation.isSelected()) {
          message.success(t('invoice.share.revoked', '已撤回该共享授权'));
        }
        await Promise.all([loadShares(shareInvoice.id), walletList.refresh()]);
      } catch (cause) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(resolveApiErrorMessage(cause, t('invoice.share.revokeFailed', '撤回共享失败')));
        }
      } finally {
        operation.finish(req);
      }
    },
    [capabilities.canShareWallet, loadShares, message, operation, shareInvoice, t, walletList],
  );

  const handleConfirmDelete = useCallback(async () => {
    if (!deletingRow || !capabilities.canEditWallet) return;
    const req = operation.begin();
    if (!req) return;
    setDeletingBusy(true);
    setDeleteError('');
    try {
      await invoiceApi.deleteInvoice(deletingRow.id, req.signal);
      if (!operation.current(req.signal)) return;
      if (operation.isSelected()) {
        message.success(t('invoice.wallet.deleted', '已删除未使用发票'));
      }
      setDeletingRow(null);
      await walletList.refresh();
    } catch (cause) {
      if (operation.current(req.signal) && operation.isSelected()) {
        setDeleteError(resolveApiErrorMessage(cause, t('invoice.wallet.deleteFailed', '删除发票失败')));
      }
    } finally {
      operation.finish(req);
      if (operation.current()) setDeletingBusy(false);
    }
  }, [capabilities.canEditWallet, deletingRow, message, operation, t, walletList]);

  const columns = useMemo(
    () =>
      buildWalletColumns({
        t,
        locale,
        colorPrimary: token.colorPrimary,
        colorTextTertiary: token.colorTextTertiary,
        busy,
        hasActiveOverlay,
        canVerifyRow: capabilities.canUploadWallet || capabilities.canVerify,
        canShareWallet: capabilities.canShareWallet,
        canEditWallet: capabilities.canEditWallet,
        onTrace: (row) => setTraceInvoiceId(row.id),
        onVerify: (row) => void handleVerifyRow(row),
        onShare: (row) => {
          setShareFormData({grantTargetType: 'USER'});
          setShareInvoice(structuredClone(row));
        },
        onEdit: (row) => {
          setEditingRow(structuredClone(row));
          setManualFormData(toManualInvoiceFormValues(row));
          setEditorOpen(true);
        },
        onDelete: (row) => {
          setDeleteError('');
          setDeletingRow(structuredClone(row));
        },
      }),
    [
      busy,
      capabilities.canEditWallet,
      capabilities.canShareWallet,
      capabilities.canUploadWallet,
      capabilities.canVerify,
      handleVerifyRow,
      hasActiveOverlay,
      locale,
      t,
      token.colorPrimary,
      token.colorTextTertiary,
    ],
  );

  return (
    <div
      style={{
        height: '100%',
        minHeight: 0,
        minWidth: 0,
        display: 'flex',
        flexDirection: 'column',
        gap: 8,
        overflow: 'hidden',
      }}
    >
      <Tabs
        size="small"
        activeKey={scopeFilter}
        onChange={(key) => {
          if (!busy && !hasActiveOverlay) {
            setScopeFilter(key as WalletQueueScope);
          }
        }}
        tabBarStyle={{marginBottom: 0}}
        style={{flexShrink: 0}}
        items={[
          {key: 'MINE', label: t('invoice.scope.mine', '我的票夹')},
          {key: 'SHARED', label: t('invoice.scope.shared', '同事共享给我')},
          {key: 'ALL', label: t('invoice.scope.allAvailable', '全部可用')},
        ]}
      />

      {walletList.error ? (
        <Alert
          type="error"
          showIcon
          style={{flexShrink: 0}}
          title={resolveApiErrorMessage(walletList.error, t('invoice.wallet.loadFailed', '加载票夹数据失败'))}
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
                  onClick: walletList.retry,
                },
              ]}
            />
          }
        />
      ) : null}

      <DataTable<InvoiceRecordView>
        fitContainer
        defaultOrder="provided"
        selectable={false}
        rowKey="id"
        storageKey={`invoice.wallet.${scopeFilter}`}
        query={walletList.query}
        dataSource={walletList.dataSource}
        loading={walletList.loading || loadingCaps}
        pagination={walletList.pagination}
        columns={walletList.columns(columns)}
        scroll={{x: 1860}}
        refresh={() => {
          if (!busy) void walletList.refresh();
        }}
        toolbarExtra={
          capabilities.canUploadWallet ? (
            <TableActions
              appearance="toolbar"
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'upload',
                  sort: 0,
                  type: 'primary',
                  icon: 'UploadOutlined',
                  text: t('invoice.action.upload', '上传发票'),
                  disabled: busy || hasActiveOverlay,
                  onClick: () => {
                    setUploadNotice(null);
                    setUploadDrawerOpen(true);
                  },
                },
                {
                  key: 'manualCreate',
                  sort: 1,
                  icon: 'PlusOutlined',
                  text: t('invoice.action.manualEntry', '手工补录'),
                  disabled: busy || hasActiveOverlay,
                  onClick: () => {
                    setEditingRow(null);
                    setManualFormData(defaultManualInvoiceForm());
                    setEditorOpen(true);
                  },
                },
              ]}
            />
          ) : undefined
        }
      />

      <WalletUploadDrawer
        open={uploadDrawerOpen}
        uploading={uploading}
        notice={uploadNotice}
        onDismissNotice={() => setUploadNotice(null)}
        onUpload={handleUploadFile}
        onClose={() => {
          if (!uploading) setUploadDrawerOpen(false);
        }}
      />

      <WalletEditorDrawer
        open={editorOpen}
        editing={editingRow}
        formData={manualFormData}
        saving={savingManual}
        onChange={setManualFormData}
        onSubmit={(values) => void handleSaveManual(values)}
        onClose={() => {
          if (!savingManual) {
            setEditorOpen(false);
            setEditingRow(null);
          }
        }}
      />

      <WalletShareDrawer
        invoice={shareInvoice}
        grants={shareGrants}
        loadingGrants={loadingShares}
        formData={shareFormData}
        saving={savingShare}
        busy={busy}
        onChange={setShareFormData}
        onSubmit={(values) => void handleCreateShare(values)}
        onRevoke={(grant) => void handleRevokeShare(grant)}
        onClose={() => {
          if (!savingShare) setShareInvoice(null);
        }}
      />

      <DeleteConfirmation
        open={Boolean(deletingRow)}
        pending={deletingBusy}
        error={deleteError || undefined}
        title={t('invoice.wallet.deleteConfirmTitle', '确认删除发票')}
        onConfirm={() => void handleConfirmDelete()}
        onCancel={() => {
          if (!deletingBusy) {
            setDeletingRow(null);
            setDeleteError('');
          }
        }}
      >
        <Typography.Paragraph style={{marginBottom: 0}}>
          {t(
            'invoice.wallet.deleteConfirmContent',
            '确定删除未使用的发票“{name}”（票号 {invoiceNo}）吗？删除后可重新上传该原件。',
            {
              name: deletingRow?.sellerName || deletingRow?.invoiceNo || '',
              invoiceNo: deletingRow?.invoiceNo || '—',
            },
          )}
        </Typography.Paragraph>
      </DeleteConfirmation>

      <TraceabilityDrawer
        open={Boolean(traceInvoiceId) && pageSelected}
        invoiceId={traceInvoiceId}
        onClose={() => setTraceInvoiceId(null)}
      />
    </div>
  );
}

export default function InvoiceWalletPage() {
  const scope = useQueryScope();
  return <InvoiceWalletSession key={JSON.stringify(scope)} />;
}
