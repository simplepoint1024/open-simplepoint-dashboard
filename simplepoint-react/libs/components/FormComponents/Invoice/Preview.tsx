import {Space, Tag, theme, Typography} from 'antd';
import {FileTextOutlined} from '@simplepoint/shared/types/icon';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import type {DesignerPropertyEditorProps} from '../../FormDesigner/extensions';
import {readInvoiceComponentOptions} from './model';

/** Designer canvas preview for field.invoice@1. */
export default function InvoicePreview({node}: Pick<DesignerPropertyEditorProps, 'node' | 'document'>) {
  const {t} = useI18n();
  const {token} = theme.useToken();
  const opts = readInvoiceComponentOptions(node.properties);
  const boundCount = [opts.grossAmountFieldId, opts.expenseBookAmountFieldId, opts.deductibleTaxFieldId].filter(
    Boolean,
  ).length;

  return (
    <div
      style={{
        padding: '8px 12px',
        borderRadius: token.borderRadius,
        border: `1px dashed ${token.colorPrimaryBorder}`,
        background: token.colorPrimaryBg,
      }}
    >
      <Space wrap size={6}>
        <FileTextOutlined style={{color: token.colorPrimary}} />
        <Typography.Text type="secondary">
          {t('app.designer.component.invoice', '发票凭证（票夹选票 / 上传解析 / 拆票复用）')}
        </Typography.Text>
        <Tag color={opts.allowPartialSplit ? 'purple' : 'blue'}>
          {opts.allowPartialSplit
            ? t('app.designer.invoice.allowSplitTag', '允许一票拆报/复用')
            : t('app.designer.invoice.fullOnlyTag', '整票独享')}
        </Tag>
        <Tag color={opts.allowMultiple ? 'cyan' : 'default'}>
          {opts.allowMultiple
            ? t('app.designer.invoice.multiTag', '允许多张发票')
            : t('app.designer.invoice.singleTag', '单张发票')}
        </Tag>
        {boundCount > 0 && (
          <Tag color="green">
            {t('app.designer.invoice.autoFillCount', '已绑定 {count} 个自动回填字段', {count: boundCount})}
          </Tag>
        )}
      </Space>
    </div>
  );
}
