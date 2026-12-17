import type {ColumnsType} from '@simplepoint/components/DataTable';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {FileTextOutlined, TeamOutlined} from '@simplepoint/shared/types/icon';
import {Progress, Space, Tag, Typography} from 'antd';
import {
  formatInvoiceCategoryLabel,
  formatInvoiceMoney,
  getBuyerLampFromReport,
  getReuseLamp,
  getUsageStatusPresentation,
  getVerifyStatusPresentation,
  INVOICE_CATEGORY_OPTIONS,
  type InvoiceRecordView,
  OWNERSHIP_SCOPE_LABELS,
  toCents,
} from '@/api/invoice';
import type {EnumOption} from './invoiceSchema';

export function buildInvoiceRecordEnumOptions(): Record<string, readonly EnumOption[]> {
  return {
    invoiceCategory: INVOICE_CATEGORY_OPTIONS,
    usageStatus: [
      {const: 'UNUSED', title: getUsageStatusPresentation('UNUSED').label},
      {const: 'PARTIALLY_USED', title: getUsageStatusPresentation('PARTIALLY_USED').label},
      {const: 'FULLY_USED', title: getUsageStatusPresentation('FULLY_USED').label},
    ],
    verifyStatus: [
      {const: 'UNVERIFIED', title: getVerifyStatusPresentation('UNVERIFIED').label},
      {const: 'VERIFIED', title: getVerifyStatusPresentation('VERIFIED').label},
      {const: 'SANDBOX_VERIFIED', title: getVerifyStatusPresentation('SANDBOX_VERIFIED').label},
      {const: 'FAILED', title: getVerifyStatusPresentation('FAILED').label},
      {const: 'VOIDED', title: getVerifyStatusPresentation('VOIDED').label},
      {const: 'RED_FLUSHED', title: getVerifyStatusPresentation('RED_FLUSHED').label},
      {
        const: 'PARTIAL_RED_FLUSHED',
        title: getVerifyStatusPresentation('PARTIAL_RED_FLUSHED').label,
      },
      {const: 'ABNORMAL', title: getVerifyStatusPresentation('ABNORMAL').label},
    ],
    ownershipScope: [
      {const: 'PRIVATE', title: OWNERSHIP_SCOPE_LABELS.PRIVATE},
      {const: 'SHARED', title: OWNERSHIP_SCOPE_LABELS.SHARED},
      {const: 'ENTERPRISE_POOL', title: OWNERSHIP_SCOPE_LABELS.ENTERPRISE_POOL},
    ],
  };
}

interface BuildWalletColumnsArgs {
  t: (key: string, fallback?: string) => string;
  locale: string;
  colorPrimary: string;
  colorTextTertiary: string;
  busy: boolean;
  hasActiveOverlay: boolean;
  canVerifyRow: boolean;
  canShareWallet: boolean;
  canEditWallet: boolean;
  onTrace: (row: InvoiceRecordView) => void;
  onVerify: (row: InvoiceRecordView) => void;
  onShare: (row: InvoiceRecordView) => void;
  onEdit: (row: InvoiceRecordView) => void;
  onDelete: (row: InvoiceRecordView) => void;
}

export function buildWalletColumns({
  t,
  locale,
  colorPrimary,
  colorTextTertiary,
  busy,
  hasActiveOverlay,
  canVerifyRow,
  canShareWallet,
  canEditWallet,
  onTrace,
  onVerify,
  onShare,
  onEdit,
  onDelete,
}: BuildWalletColumnsArgs): ColumnsType<InvoiceRecordView> {
  return [
    {
      title: t('invoice.field.invoiceNo', '发票号码'),
      dataIndex: 'invoiceNo',
      key: 'invoiceNo',
      width: 195,
      render: (val: string) => (
        <Space size={6}>
          <FileTextOutlined style={{color: colorPrimary}} />
          <Typography.Text code>{val}</Typography.Text>
        </Space>
      ),
    },
    {
      title: t('invoice.field.invoiceCategory', '发票种类'),
      dataIndex: 'invoiceCategory',
      key: 'invoiceCategory',
      width: 115,
      render: (val: InvoiceRecordView['invoiceCategory']) => <Tag color="blue">{formatInvoiceCategoryLabel(val)}</Tag>,
    },
    {
      title: t('invoice.field.sellerName', '销方名称'),
      dataIndex: 'sellerName',
      key: 'sellerName',
      width: 220,
      render: (val: string | null | undefined, row) => (
        <Space orientation="vertical" size={0}>
          <Typography.Text strong ellipsis={{tooltip: val || '—'}} style={{maxWidth: 200}}>
            {val || '—'}
          </Typography.Text>
          {row.lines?.[0]?.goodsName ? (
            <Typography.Text
              type="secondary"
              ellipsis={{tooltip: row.lines[0].goodsName}}
              style={{fontSize: 11, maxWidth: 200}}
            >
              {row.lines[0].goodsName}
              {row.lines.length > 1 ? ` +${row.lines.length - 1}` : ''}
            </Typography.Text>
          ) : null}
        </Space>
      ),
    },
    {
      title: t('invoice.field.issueDate', '开票日期'),
      dataIndex: 'issueDate',
      key: 'issueDate',
      width: 115,
      render: (val: string | null | undefined) => val || '—',
    },
    {
      title: t('invoice.field.totalAmount', '价税合计'),
      dataIndex: 'totalAmount',
      key: 'totalAmount',
      align: 'right',
      width: 125,
      render: (val: number | string) => <Typography.Text strong>{formatInvoiceMoney(val)}</Typography.Text>,
    },
    {
      title: t('invoice.field.availableGross', '剩余可用额度'),
      dataIndex: 'availableGross',
      key: 'availableGross',
      width: 210,
      render: (_, row) => {
        const totalCents = Math.max(1, toCents(row.totalAmount));
        const usedCents = toCents(row.reservedGross) + toCents(row.consumedGross);
        const usedPct = Math.min(100, Math.round((usedCents / totalCents) * 100));
        const hasAvail = toCents(row.availableGross) > 0;
        return (
          <Space orientation="vertical" size={2} style={{width: '100%'}}>
            <div style={{display: 'flex', justifyContent: 'space-between', fontSize: 12}}>
              <Typography.Text strong style={{color: hasAvail ? colorPrimary : colorTextTertiary}}>
                {formatInvoiceMoney(row.availableGross)}
              </Typography.Text>
              <Typography.Text type="secondary" style={{fontSize: 11}}>
                {usedPct}%
              </Typography.Text>
            </div>
            <Progress percent={usedPct} size="small" showInfo={false} status={usedPct >= 100 ? 'success' : 'active'} />
          </Space>
        );
      },
    },
    {
      title: t('invoice.field.verifyStatus', '验真与体检'),
      dataIndex: 'verifyStatus',
      key: 'verifyStatus',
      width: 195,
      render: (_, row) => {
        const verify = getVerifyStatusPresentation(row.verifyStatus);
        const buyer = getBuyerLampFromReport(row.complianceReport);
        return (
          <Space wrap size={4}>
            <StatusTag label={verify.label} tone={verify.tone} />
            <Tag color={buyer.color}>{buyer.label}</Tag>
          </Space>
        );
      },
    },
    {
      title: t('invoice.field.usageStatus', '复用状态'),
      dataIndex: 'usageStatus',
      key: 'usageStatus',
      width: 175,
      render: (_, row) => {
        const usage = getUsageStatusPresentation(row.usageStatus);
        const reuse = getReuseLamp(row.activeAllocationCount > 1 || row.usageStatus === 'PARTIALLY_USED');
        return (
          <Space wrap size={4}>
            <StatusTag label={usage.label} tone={usage.tone} />
            {row.activeAllocationCount > 0 ? (
              <Tag color={reuse.color}>{`${reuse.label}(${row.activeAllocationCount})`}</Tag>
            ) : null}
            {row.activeShareCount > 0 ? (
              <Tag color="cyan" icon={<TeamOutlined />}>
                {row.activeShareCount}
              </Tag>
            ) : null}
          </Space>
        );
      },
    },
    {
      title: t('invoice.field.ownershipScope', '来源归属'),
      dataIndex: 'ownershipScope',
      key: 'ownershipScope',
      width: 110,
      render: (val: InvoiceRecordView['ownershipScope']) => <Tag>{OWNERSHIP_SCOPE_LABELS[val] ?? val}</Tag>,
    },
    {
      title: t('invoice.field.createdAt', '录入时间'),
      dataIndex: 'createdAt',
      key: 'createdAt',
      width: 170,
      render: (val: string | null | undefined) => (val ? formatDateTime(val, locale) : '—'),
    },
    {
      title: t('table.actions', '操作'),
      key: 'actions',
      fixed: 'right',
      width: 280,
      render: (_, row) => (
        <TableActions
          appearance="row"
          selectedKeys={[row.id]}
          selectedRows={[row]}
          buttons={[
            {
              key: 'trace',
              sort: 0,
              icon: 'BranchesOutlined',
              text: t('invoice.action.trace', '溯源'),
              disabled: hasActiveOverlay,
              onClick: () => onTrace(row),
            },
            ...(canVerifyRow
              ? [
                  {
                    key: 'verify',
                    sort: 1,
                    icon: 'SafetyCertificateOutlined',
                    text: t('invoice.action.verify', '验真'),
                    disabled: busy || hasActiveOverlay,
                    onClick: () => onVerify(row),
                  },
                ]
              : []),
            ...(canShareWallet && row.canShare
              ? [
                  {
                    key: 'share',
                    sort: 2,
                    icon: 'TeamOutlined',
                    text: t('invoice.action.share', '分享给同事'),
                    disabled: busy || hasActiveOverlay,
                    onClick: () => onShare(row),
                  },
                ]
              : []),
            ...(canEditWallet && row.canEdit && row.usageStatus === 'UNUSED'
              ? [
                  {
                    key: 'edit',
                    sort: 3,
                    icon: 'EditOutlined',
                    text: t('invoice.action.edit', '编辑'),
                    disabled: busy || hasActiveOverlay,
                    onClick: () => onEdit(row),
                  },
                  {
                    key: 'delete',
                    sort: 4,
                    danger: true,
                    icon: 'DeleteOutlined',
                    text: t('invoice.action.delete', '删除'),
                    disabled: busy || hasActiveOverlay,
                    onClick: () => onDelete(row),
                  },
                ]
              : []),
          ]}
        />
      ),
    },
  ];
}
