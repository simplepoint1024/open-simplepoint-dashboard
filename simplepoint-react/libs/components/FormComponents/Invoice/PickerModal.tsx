import {isHttpError, request, resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {get} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {usePageRetention, usePageSelected} from '@simplepoint/shared/page/hooks';
import {InboxOutlined} from '@simplepoint/shared/types/icon';
import {DEFAULT_TABLE_PAGE_SIZE, TABLE_PAGE_SIZES} from '@simplepoint/shared/types/pagination';
import {
  Alert,
  App,
  Card,
  Empty,
  Input,
  Modal,
  Pagination,
  Progress,
  Space,
  Spin,
  Tabs,
  Tag,
  Typography,
  theme,
  Upload,
} from 'antd';
import {useCallback, useEffect, useRef, useState} from 'react';
import StatusTag from '../../StatusTag';
import InvoiceFilePreviewDrawer from './FilePreviewDrawer';
import {
  formatInvoiceCategoryLabel,
  formatInvoiceMoney,
  getBuyerLampFromReport,
  getVerifyStatusPresentation,
  type InvoiceAllocationSnapshotItem,
  type InvoiceComponentOptions,
  type InvoiceRecordView,
  type InvoiceUploadParseResult,
  toCents,
} from './model';
import InvoiceSplitEditor from './SplitEditor';

type WalletScopeTab = 'MINE' | 'SHARED' | 'POOL';

interface WalletPageResponse {
  content: InvoiceRecordView[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

interface InvoicePickerModalProps {
  open: boolean;
  config: InvoiceComponentOptions;
  existingAllocations?: readonly InvoiceAllocationSnapshotItem[];
  initialInvoice?: InvoiceRecordView | null;
  onClose: () => void;
  onConfirm: (
    invoice: InvoiceRecordView,
    items: InvoiceAllocationSnapshotItem[],
    options?: {keepOpen?: boolean},
  ) => void;
}

/**
 * Paginated, available-only invoice picker modal with direct upload and split configurator.
 */
export default function InvoicePickerModal({
  open,
  config,
  existingAllocations = [],
  initialInvoice = null,
  onClose,
  onConfirm,
}: InvoicePickerModalProps) {
  const {t} = useI18n();
  const {message} = App.useApp();
  const {token} = theme.useToken();
  const pageSelected = usePageSelected();

  const [activeTab, setActiveTab] = useState<WalletScopeTab>('MINE');
  const [keyword, setKeyword] = useState('');
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(DEFAULT_TABLE_PAGE_SIZE);
  const [reloadTick, setReloadTick] = useState(0);
  const [totalElements, setTotalElements] = useState(0);

  const [loadingList, setLoadingList] = useState(false);
  const [walletRows, setWalletRows] = useState<InvoiceRecordView[]>([]);
  const [serviceUnavailable, setServiceUnavailable] = useState<string | null>(null);

  const [uploading, setUploading] = useState(false);
  const [duplicateNotice, setDuplicateNotice] = useState<string | null>(null);
  const [selectedInvoice, setSelectedInvoice] = useState<InvoiceRecordView | null>(null);
  const [previewTarget, setPreviewTarget] = useState<{invoiceId: string; title: string} | null>(null);
  const uploadAbortRef = useRef<AbortController | null>(null);

  const attachedInvoiceIds = new Set(existingAllocations.map((item) => item.invoiceId));

  usePageRetention(!open && !uploading, open || uploading);

  useEffect(() => {
    if (!open) {
      uploadAbortRef.current?.abort();
      uploadAbortRef.current = null;
      setSelectedInvoice(null);
      setDuplicateNotice(null);
      setPreviewTarget(null);
    } else if (initialInvoice) {
      setSelectedInvoice(initialInvoice);
    }
  }, [open, initialInvoice]);

  useEffect(() => {
    return () => {
      uploadAbortRef.current?.abort();
      uploadAbortRef.current = null;
    };
  }, []);

  const loadWallet = useCallback(
    async (scope: WalletScopeTab, search: string, pageIndex: number, pageSize: number, signal?: AbortSignal) => {
      setLoadingList(true);
      setServiceUnavailable(null);
      try {
        const res = await get<WalletPageResponse>(
          '/common/invoice/wallet',
          {
            scope,
            keyword: search.trim() || undefined,
            availableOnly: true,
            page: pageIndex,
            size: pageSize,
          },
          {signal, notifyOnError: false},
        );
        if (signal?.aborted) return;
        setWalletRows(res?.content ?? []);
        setTotalElements(res?.totalElements ?? 0);
      } catch (cause) {
        if (signal?.aborted) return;
        if (isHttpError(cause) && (cause.status === 403 || cause.status === 404 || cause.status === 503)) {
          setServiceUnavailable(
            t(
              'invoice.widget.pluginUnavailable',
              '发票管理插件未在当前工作区启用或当前账号暂无票夹权限，历史单据快照不受影响。',
            ),
          );
        } else {
          setServiceUnavailable(
            resolveApiErrorMessage(cause, t('invoice.widget.loadWalletFailed', '加载可用发票失败')),
          );
        }
        setWalletRows([]);
        setTotalElements(0);
      } finally {
        if (!signal?.aborted) setLoadingList(false);
      }
    },
    [t],
  );

  useEffect(() => {
    if (!open || !pageSelected) return;
    const controller = new AbortController();
    void loadWallet(activeTab, keyword, page, size, controller.signal);
    return () => controller.abort();
  }, [open, pageSelected, activeTab, keyword, page, size, reloadTick, loadWallet]);

  const handleDirectUpload = async (file: File) => {
    uploadAbortRef.current?.abort();
    const controller = new AbortController();
    uploadAbortRef.current = controller;
    setUploading(true);
    setDuplicateNotice(null);
    try {
      const formData = new FormData();
      formData.append('file', file);
      const res = await request<InvoiceUploadParseResult>('/common/invoice/wallet/upload?autoVerify=true', {
        method: 'POST',
        body: formData,
        signal: controller.signal,
        notifyOnError: false,
      });
      if (controller.signal.aborted) return false;
      if (res.duplicateReusable && res.existingInvoice) {
        setDuplicateNotice(
          t('invoice.widget.duplicateReusable', '检测到该发票已在您的票夹中，剩余可用 {amount}，已为您定位！', {
            amount: formatInvoiceMoney(res.existingAvailableGross ?? res.existingInvoice.availableGross),
          }),
        );
        setSelectedInvoice(res.existingInvoice);
        setPage(0);
        setReloadTick((n) => n + 1);
      } else if (res.savedInvoices.length > 0) {
        message.success(
          t('invoice.widget.uploadSuccess', '已解析并存入 {count} 张发票，请确认报销金额', {
            count: res.savedInvoices.length,
          }),
        );
        setSelectedInvoice(res.savedInvoices[0]);
        setPage(0);
        setReloadTick((n) => n + 1);
      } else {
        message.warning(
          res.warnings[0] || t('invoice.widget.parseIncomplete', '未能完整识别票面，请前往【我的票夹】手工补录后选用'),
        );
      }
    } catch (cause) {
      if (!controller.signal.aborted) {
        message.error(resolveApiErrorMessage(cause, t('invoice.widget.uploadFailed', '发票上传解析失败')));
      }
    } finally {
      if (uploadAbortRef.current === controller) {
        uploadAbortRef.current = null;
      }
      if (!controller.signal.aborted) setUploading(false);
    }
    return false;
  };

  return (
    <Modal
      open={open && pageSelected}
      width={940}
      title={t('invoice.widget.pickerTitle', '选择并关联发票')}
      footer={null}
      mask={{closable: false}}
      closable={!uploading}
      keyboard={!uploading}
      onCancel={() => {
        if (!uploading) onClose();
      }}
      destroyOnHidden
    >
      <Space orientation="vertical" size={12} style={{width: '100%'}}>
        <Upload.Dragger
          accept=".xml,.ofd,.pdf,.png,.jpg,.jpeg,.webp"
          multiple={false}
          showUploadList={false}
          disabled={uploading || Boolean(serviceUnavailable)}
          beforeUpload={(file) => {
            void handleDirectUpload(file);
            return false;
          }}
          style={{padding: '8px 12px'}}
        >
          <Space size={10} align="center">
            <InboxOutlined style={{fontSize: 22, color: token.colorPrimary}} />
            <div style={{textAlign: 'left'}}>
              <Typography.Text strong>
                {uploading
                  ? t('invoice.widget.uploading', '正在解析发票并自动查重验真…')
                  : t('invoice.widget.draggerTitle', '直接拖入或点击上传发票原件（XML / OFD / PDF / 图片）')}
              </Typography.Text>
              <div>
                <Typography.Text type="secondary" style={{fontSize: 12}}>
                  {t(
                    'invoice.widget.draggerHint',
                    '数电票 XML / OFD / PDF 零成本毫秒解析，重复上传自动定位已有剩余额度',
                  )}
                </Typography.Text>
              </div>
            </div>
          </Space>
        </Upload.Dragger>

        {duplicateNotice ? <Alert type="info" showIcon title={duplicateNotice} /> : null}
        {serviceUnavailable ? <Alert type="warning" showIcon title={serviceUnavailable} /> : null}

        {!serviceUnavailable ? (
          <>
            <div
              style={{
                display: 'flex',
                justifyContent: 'space-between',
                alignItems: 'center',
                gap: 12,
                flexWrap: 'wrap',
              }}
            >
              <Tabs
                size="small"
                activeKey={activeTab}
                onChange={(key) => {
                  setActiveTab(key as WalletScopeTab);
                  setPage(0);
                  setSelectedInvoice(null);
                }}
                style={{marginBottom: 0}}
                items={[
                  {key: 'MINE', label: t('invoice.scope.mine', '我的票夹')},
                  ...(config.allowCrossUserShared
                    ? [
                        {key: 'SHARED', label: t('invoice.scope.shared', '同事共享给我')},
                        {key: 'POOL', label: t('invoice.scope.pool', '企业收票池')},
                      ]
                    : []),
                ]}
              />
              <Input.Search
                allowClear
                size="small"
                style={{width: 240}}
                placeholder={t('invoice.widget.searchPlaceholder', '搜索销方、品名或票号')}
                value={keyword}
                onChange={(e) => {
                  setKeyword(e.target.value);
                  setPage(0);
                }}
              />
            </div>

            <div
              style={{
                display: 'grid',
                gridTemplateColumns: selectedInvoice ? 'minmax(280px, 1fr) minmax(360px, 1.25fr)' : '1fr',
                gap: 12,
                alignItems: 'start',
              }}
            >
              <div style={{display: 'flex', flexDirection: 'column', gap: 10}}>
                <div style={{maxHeight: 400, overflowY: 'auto', paddingRight: 4}}>
                  <Spin spinning={loadingList}>
                    {walletRows.length === 0 && !loadingList ? (
                      <Empty
                        image={Empty.PRESENTED_IMAGE_SIMPLE}
                        description={t('invoice.widget.noAvailable', '当前分页暂无可用余额发票，可直接拖入上传')}
                      />
                    ) : (
                      <Space orientation="vertical" size={8} style={{width: '100%'}}>
                        {walletRows.map((inv) => {
                          const isSelected = selectedInvoice?.id === inv.id;
                          const verifyStatus = getVerifyStatusPresentation(inv.verifyStatus);
                          const buyerLamp = getBuyerLampFromReport(inv.complianceReport);
                          const totalCents = Math.max(1, toCents(inv.totalAmount));
                          const availCents = toCents(inv.availableGross);
                          const usedPct = Math.round(((totalCents - availCents) / totalCents) * 100);
                          return (
                            <Card
                              key={inv.id}
                              size="small"
                              hoverable
                              onClick={() => setSelectedInvoice(inv)}
                              style={{
                                borderColor: isSelected ? token.colorPrimary : undefined,
                                background: isSelected ? token.colorPrimaryBg : undefined,
                              }}
                              styles={{body: {padding: '10px 12px'}}}
                            >
                              <Space orientation="vertical" size={4} style={{width: '100%'}}>
                                <div style={{display: 'flex', justifyContent: 'space-between', gap: 8}}>
                                  <Typography.Text strong ellipsis style={{maxWidth: 260}}>
                                    {inv.sellerName || inv.invoiceNo}
                                  </Typography.Text>
                                  <Typography.Text strong style={{color: token.colorPrimary}}>
                                    {t('invoice.widget.availableShort', '可用 {amount}', {
                                      amount: formatInvoiceMoney(inv.availableGross),
                                    })}
                                  </Typography.Text>
                                </div>
                                <Space wrap size={4}>
                                  <Tag>{formatInvoiceCategoryLabel(inv.invoiceCategory)}</Tag>
                                  <StatusTag label={verifyStatus.label} tone={verifyStatus.tone} />
                                  <Tag color={buyerLamp.color}>{buyerLamp.label}</Tag>
                                  {attachedInvoiceIds.has(inv.id) ? (
                                    <Tag color="blue">{t('invoice.widget.alreadyAttached', '已选用')}</Tag>
                                  ) : null}
                                  {(inv.lines?.length ?? 0) >= 2 ? (
                                    <Tag color="purple">
                                      {t('invoice.widget.splittableLines', '{count} 条明细可拆报', {
                                        count: inv.lines.length,
                                      })}
                                    </Tag>
                                  ) : null}
                                </Space>
                                <Typography.Text type="secondary" style={{fontSize: 12}}>
                                  {inv.invoiceNo} · {inv.issueDate || '—'} · {formatInvoiceMoney(inv.totalAmount)}
                                </Typography.Text>
                                {usedPct > 0 ? <Progress percent={usedPct} size="small" showInfo={false} /> : null}
                              </Space>
                            </Card>
                          );
                        })}
                      </Space>
                    )}
                  </Spin>
                </div>

                {totalElements > 0 ? (
                  <div style={{display: 'flex', justifyContent: 'flex-end'}}>
                    <Pagination
                      size="small"
                      current={page + 1}
                      pageSize={size}
                      total={totalElements}
                      pageSizeOptions={TABLE_PAGE_SIZES.map(String)}
                      showSizeChanger
                      showTotal={(total) => t('table.total', '共 {total} 条', {total})}
                      onChange={(nextPage, nextSize) => {
                        setPage(nextSize !== size ? 0 : nextPage - 1);
                        setSize(nextSize);
                      }}
                    />
                  </div>
                ) : null}
              </div>

              {selectedInvoice ? (
                <InvoiceSplitEditor
                  invoice={selectedInvoice}
                  config={config}
                  initialAllocations={existingAllocations}
                  onPreviewFile={(inv) => setPreviewTarget({invoiceId: inv.id, title: inv.sellerName || inv.invoiceNo})}
                  onCancel={() => setSelectedInvoice(null)}
                  onConfirm={(items, opts) => {
                    onConfirm(selectedInvoice, items, opts);
                    setSelectedInvoice(null);
                  }}
                />
              ) : null}
            </div>
          </>
        ) : null}
      </Space>

      <InvoiceFilePreviewDrawer
        open={Boolean(previewTarget)}
        invoiceId={previewTarget?.invoiceId}
        title={previewTarget?.title}
        onClose={() => setPreviewTarget(null)}
      />
    </Modal>
  );
}
