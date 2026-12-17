import type {RJSFSchema} from '@rjsf/utils';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import TableActions from '@simplepoint/components/Table/Actions';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import dayjs from 'dayjs';
import {useMemo, useRef} from 'react';
import {INVOICE_CATEGORY_OPTIONS, type InvoiceCategory, type InvoiceRecordView, toMoneyString} from '@/api/invoice';

export interface ManualInvoiceFormValues {
  invoiceCategory: InvoiceCategory;
  invoiceNo: string;
  invoiceCode?: string;
  issueDate?: string;
  buyerName?: string;
  buyerTaxNo?: string;
  sellerName?: string;
  sellerTaxNo?: string;
  totalAmount: number;
  amountExclTax?: number;
  taxAmount?: number;
  goodsName?: string;
  remark?: string;
  autoVerify: boolean;
}

export function defaultManualInvoiceForm(): ManualInvoiceFormValues {
  return {
    invoiceCategory: 'DIGITAL_VAT_SPECIAL',
    invoiceNo: '',
    invoiceCode: '',
    issueDate: dayjs().format('YYYY-MM-DD'),
    buyerName: '',
    buyerTaxNo: '',
    sellerName: '',
    sellerTaxNo: '',
    totalAmount: 0,
    goodsName: '',
    remark: '',
    autoVerify: true,
  };
}

export function toManualInvoiceFormValues(row: InvoiceRecordView): ManualInvoiceFormValues {
  return {
    invoiceCategory: row.invoiceCategory,
    invoiceNo: row.invoiceNo,
    invoiceCode: row.invoiceCode ?? '',
    issueDate: row.issueDate ?? undefined,
    buyerName: row.buyerName ?? '',
    buyerTaxNo: row.buyerTaxNo ?? '',
    sellerName: row.sellerName ?? '',
    sellerTaxNo: row.sellerTaxNo ?? '',
    totalAmount: Number(toMoneyString(row.totalAmount)),
    amountExclTax: Number(toMoneyString(row.amountExclTax)),
    taxAmount: Number(toMoneyString(row.taxAmount)),
    goodsName: row.lines?.[0]?.goodsName ?? '',
    remark: row.remark ?? '',
    autoVerify: false,
  };
}

const MANUAL_UI_SCHEMA = {
  autoVerify: {'ui:widget': 'Switch'},
  remark: {'ui:widget': 'textarea'},
};

interface WalletEditorDrawerProps {
  open: boolean;
  editing: InvoiceRecordView | null;
  formData: ManualInvoiceFormValues;
  saving: boolean;
  onChange: (next: ManualInvoiceFormValues) => void;
  onSubmit: (values: ManualInvoiceFormValues) => void;
  onClose: () => void;
}

export default function WalletEditorDrawer({
  open,
  editing,
  formData,
  saving,
  onChange,
  onSubmit,
  onClose,
}: WalletEditorDrawerProps) {
  const {t} = useI18n();
  const formRef = useRef<SFormHandle>(null);

  const schema = useMemo<RJSFSchema>(
    () => ({
      type: 'object',
      required: ['invoiceCategory', 'invoiceNo', 'totalAmount'],
      properties: {
        invoiceCategory: {
          type: 'string',
          title: t('invoice.field.invoiceCategory', '发票种类'),
          oneOf: INVOICE_CATEGORY_OPTIONS,
        },
        invoiceNo: {
          type: 'string',
          title: t('invoice.field.invoiceNo', '发票号码'),
          maxLength: 64,
        },
        invoiceCode: {
          type: 'string',
          title: t('invoice.manual.invoiceCode', '发票代码（传统票选填）'),
          maxLength: 32,
        },
        issueDate: {
          type: 'string',
          format: 'date',
          title: t('invoice.field.issueDate', '开票日期'),
        },
        sellerName: {
          type: 'string',
          title: t('invoice.field.sellerName', '销方名称'),
          maxLength: 200,
        },
        sellerTaxNo: {
          type: 'string',
          title: t('invoice.manual.sellerTaxNo', '销方税号'),
          maxLength: 32,
        },
        buyerName: {
          type: 'string',
          title: t('invoice.manual.buyerName', '购方抬头名称'),
          maxLength: 200,
        },
        buyerTaxNo: {
          type: 'string',
          title: t('invoice.manual.buyerTaxNo', '购方税号'),
          maxLength: 32,
        },
        totalAmount: {
          type: 'number',
          title: t('invoice.manual.totalAmount', '价税合计（含税金额，元）'),
          minimum: 0.01,
        },
        amountExclTax: {
          type: 'number',
          title: t('invoice.manual.amountExclTax', '不含税金额（选填，留空自动推算）'),
          minimum: 0,
        },
        taxAmount: {
          type: 'number',
          title: t('invoice.manual.taxAmount', '税额（选填，留空自动推算）'),
          minimum: 0,
        },
        goodsName: {
          type: 'string',
          title: t('invoice.manual.goodsName', '主要商品/服务品名（选填）'),
          maxLength: 200,
        },
        remark: {
          type: 'string',
          title: t('invoice.manual.remark', '备注说明'),
          maxLength: 500,
        },
        autoVerify: {
          type: 'boolean',
          title: t('invoice.manual.autoVerify', '保存后立即自动验真'),
        },
      },
    }),
    [t],
  );

  return (
    <ResourceDrawer
      open={open}
      placement="right"
      defaultWidth={600}
      locked={saving}
      title={
        editing ? t('invoice.wallet.editTitle', '编辑未使用发票') : t('invoice.wallet.createTitle', '手工补录发票')
      }
      onClose={onClose}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'cancel',
              sort: 0,
              text: t('cancel', '取消'),
              disabled: saving,
              onClick: onClose,
            },
            {
              key: 'save',
              sort: 1,
              type: 'primary',
              icon: 'SaveOutlined',
              text: t('invoice.action.save', '保存'),
              loading: saving,
              onClick: () => formRef.current?.submit(),
            },
          ]}
        />
      }
    >
      {open ? (
        <SForm
          key={editing?.id ?? 'new-manual-invoice'}
          ref={formRef}
          hideSubmit
          i18nNamespaces={['invoice', 'common']}
          disabled={saving}
          schema={schema}
          uiSchema={MANUAL_UI_SCHEMA}
          formData={formData}
          onChange={(event) => onChange((event.formData ?? formData) as ManualInvoiceFormValues)}
          onSubmit={(event) => onSubmit(event.formData as ManualInvoiceFormValues)}
        />
      ) : null}
    </ResourceDrawer>
  );
}
