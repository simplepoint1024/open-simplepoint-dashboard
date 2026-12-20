import type {RJSFSchema} from '@rjsf/utils';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {Collapse} from 'antd';
import {useMemo} from 'react';
import type {DesignerPropertyEditorProps} from '../../FormDesigner/extensions';
import {designerFormContext} from '../../FormDesigner/presentation';
import type {FormValue} from '../../FormRuntime/contracts';
import SForm from '../../SForm/Lazy';
import {INVOICE_COMPONENT, readInvoiceComponentOptions} from './model';

const NUMERIC_TYPES = new Set(['DECIMAL', 'INT32', 'INT64']);

/**
 * Progressive-disclosure designer properties for field.invoice@1:
 * Top 3 everyday settings stay visible; advanced policy overrides live inside Collapse.
 */
export default function InvoiceProperties({
  node,
  document,
  disabled,
  onChange,
  onDocumentChange,
}: DesignerPropertyEditorProps) {
  const {t} = useI18n();
  const options = readInvoiceComponentOptions(node.properties);

  const numericFieldChoices = useMemo(() => {
    const items: Array<{const: string; title: string}> = [
      {const: '', title: t('app.designer.invoice.noAutoFill', '不自动回填')},
    ];
    for (const field of document.fields) {
      if (field.fieldId !== node.fieldId && NUMERIC_TYPES.has(field.type)) {
        items.push({const: field.fieldId, title: `${field.label} (${field.fieldId})`});
      }
    }
    for (const detail of document.details ?? []) {
      for (const field of detail.fields) {
        if (NUMERIC_TYPES.has(field.type) && !items.some((it) => it.const === field.fieldId)) {
          items.push({
            const: field.fieldId,
            title: `${detail.label} · ${field.label} (${field.fieldId})`,
          });
        }
      }
    }
    return items;
  }, [document.fields, document.details, node.fieldId, t]);

  const detailChoices = useMemo(() => {
    const items: Array<{const: string; title: string}> = [
      {const: '', title: t('app.designer.invoice.noDetailFill', '不启用一键生成明细')},
    ];
    for (const detail of document.details ?? []) {
      items.push({const: detail.detailId, title: `${detail.label} (${detail.detailId})`});
    }
    return items;
  }, [document.details, t]);

  const selectedDetailFields = useMemo(() => {
    const target = (document.details ?? []).find((d) => d.detailId === options.detailTargetId);
    const items: Array<{const: string; title: string}> = [
      {const: '', title: t('app.designer.invoice.noAutoFill', '不自动回填')},
    ];
    for (const field of target?.fields ?? []) {
      items.push({const: field.fieldId, title: `${field.label} (${field.fieldId})`});
    }
    return items;
  }, [document.details, options.detailTargetId, t]);

  if (node.componentType !== INVOICE_COMPONENT) return null;

  const commitPatch = (patch: Partial<ReturnType<typeof readInvoiceComponentOptions>>) => {
    const merged = {...options, ...patch};
    const nextProps: Record<string, FormValue> = {
      ...node.properties,
      allowPartialSplit: {kind: 'BOOLEAN', value: String(merged.allowPartialSplit)},
      allowMultiple: {kind: 'BOOLEAN', value: String(merged.allowMultiple)},
      allowCrossUserShared: {kind: 'BOOLEAN', value: String(merged.allowCrossUserShared)},
      budgetBasisOverride: {kind: 'STRING', value: merged.budgetBasisOverride},
      requireVerifiedOverride: {kind: 'STRING', value: merged.requireVerifiedOverride},
    };
    const setOptionalField = (key: string, val?: string) => {
      const cleaned = val?.trim();
      if (cleaned) {
        nextProps[key] = {kind: 'STRING', value: cleaned};
      } else {
        delete nextProps[key];
      }
    };
    setOptionalField('grossAmountFieldId', merged.grossAmountFieldId);
    setOptionalField('expenseBookAmountFieldId', merged.expenseBookAmountFieldId);
    setOptionalField('deductibleTaxFieldId', merged.deductibleTaxFieldId);
    setOptionalField('detailTargetId', merged.detailTargetId);
    setOptionalField('detailDateFieldId', merged.detailDateFieldId);
    setOptionalField('detailInvoiceNoFieldId', merged.detailInvoiceNoFieldId);
    setOptionalField('detailAmountFieldId', merged.detailAmountFieldId);
    setOptionalField('detailDescriptionFieldId', merged.detailDescriptionFieldId);

    if (!node.fieldId) {
      onChange({...node, properties: nextProps});
      return;
    }
    const copy = structuredClone(document);
    const visit = (item: typeof node) => {
      if (item.fieldId === node.fieldId && item.componentType === INVOICE_COMPONENT) {
        item.properties = structuredClone(nextProps);
      }
      item.children.forEach(visit);
    };
    copy.scenes.forEach((scene) => visit(scene.root));
    onDocumentChange(copy);
  };

  const basicSchema: RJSFSchema = {
    type: 'object',
    properties: {
      allowPartialSplit: {
        type: 'boolean',
        title: t('app.designer.invoice.allowPartialSplit', '允许一票拆报/复用'),
        description: t(
          'app.designer.invoice.allowPartialSplitHint',
          '开启后允许按明细行或部分金额拆票，剩余额度可在其他审批流程继续复用',
        ),
      },
      allowMultiple: {
        type: 'boolean',
        title: t('app.designer.invoice.allowMultiple', '允许多张发票'),
        description: t('app.designer.invoice.allowMultipleHint', '允许当前字段同时关联多张或多笔发票分摊'),
      },
      grossAmountFieldId: {
        type: 'string',
        title: t('app.designer.invoice.grossAmountFieldId', '回填含税总额字段'),
        oneOf: numericFieldChoices,
      },
      expenseBookAmountFieldId: {
        type: 'string',
        title: t('app.designer.invoice.expenseBookAmountFieldId', '回填费用/预算金额字段'),
        description: t(
          'app.designer.invoice.expenseBookAmountFieldIdHint',
          '自动按租户含税或不含税口径回填计入费用与预算的金额',
        ),
        oneOf: numericFieldChoices,
      },
      deductibleTaxFieldId: {
        type: 'string',
        title: t('app.designer.invoice.deductibleTaxFieldId', '回填可抵扣进项税字段'),
        oneOf: numericFieldChoices,
      },
    },
  };

  const detailFillSchema: RJSFSchema = {
    type: 'object',
    properties: {
      detailTargetId: {
        type: 'string',
        title: t('app.designer.invoice.detailTargetId', '目标明细表'),
        oneOf: detailChoices,
      },
      ...(options.detailTargetId
        ? {
            detailDateFieldId: {
              type: 'string',
              title: t('app.designer.invoice.detailDateFieldId', '开票日期写入列'),
              oneOf: selectedDetailFields,
            },
            detailInvoiceNoFieldId: {
              type: 'string',
              title: t('app.designer.invoice.detailInvoiceNoFieldId', '发票号码写入列'),
              oneOf: selectedDetailFields,
            },
            detailAmountFieldId: {
              type: 'string',
              title: t('app.designer.invoice.detailAmountFieldId', '含税金额写入列'),
              oneOf: selectedDetailFields,
            },
            detailDescriptionFieldId: {
              type: 'string',
              title: t('app.designer.invoice.detailDescriptionFieldId', '品名摘要写入列'),
              oneOf: selectedDetailFields,
            },
          }
        : {}),
    },
  };

  const advancedSchema: RJSFSchema = {
    type: 'object',
    properties: {
      budgetBasisOverride: {
        type: 'string',
        title: t('app.designer.invoice.budgetBasisOverride', '预算扣减口径覆写'),
        oneOf: [
          {const: 'INHERIT_TENANT', title: t('app.designer.invoice.inheritTenant', '继承租户全局设置（推荐）')},
          {const: 'GROSS', title: t('app.designer.invoice.basisGross', '按价税合计（含税金额）扣减')},
          {
            const: 'EXCL_DEDUCTIBLE_TAX',
            title: t('app.designer.invoice.basisExclTax', '可抵扣专票按不含税金额扣减（进项税单列）'),
          },
        ],
      },
      requireVerifiedOverride: {
        type: 'string',
        title: t('app.designer.invoice.requireVerifiedOverride', '验真要求覆写'),
        oneOf: [
          {const: 'INHERIT_TENANT', title: t('app.designer.invoice.inheritTenant', '继承租户全局设置（推荐）')},
          {const: 'OFF', title: t('app.designer.invoice.verifyOff', '不强制校验')},
          {const: 'WARN', title: t('app.designer.invoice.verifyWarn', '未验真仅提醒（软预警）')},
          {const: 'BLOCK', title: t('app.designer.invoice.verifyBlock', '未验真禁止提交（强拦截）')},
        ],
      },
      allowCrossUserShared: {
        type: 'boolean',
        title: t('app.designer.invoice.allowCrossUserShared', '允许选用同事共享及企业收票池'),
      },
    },
  };

  return (
    <div>
      <SForm
        idPrefix="invoice_property_basic"
        hideSubmit
        formContext={designerFormContext}
        disabled={disabled}
        formData={{
          allowPartialSplit: options.allowPartialSplit,
          allowMultiple: options.allowMultiple,
          grossAmountFieldId: options.grossAmountFieldId ?? '',
          expenseBookAmountFieldId: options.expenseBookAmountFieldId ?? '',
          deductibleTaxFieldId: options.deductibleTaxFieldId ?? '',
        }}
        schema={basicSchema}
        uiSchema={{
          allowPartialSplit: {'ui:widget': 'Switch'},
          allowMultiple: {'ui:widget': 'Switch'},
        }}
        onChange={({formData}, changed) => {
          if (disabled || !changed || !formData) return;
          commitPatch({
            allowPartialSplit: Boolean(formData.allowPartialSplit),
            allowMultiple: Boolean(formData.allowMultiple),
            grossAmountFieldId: typeof formData.grossAmountFieldId === 'string' ? formData.grossAmountFieldId : '',
            expenseBookAmountFieldId:
              typeof formData.expenseBookAmountFieldId === 'string' ? formData.expenseBookAmountFieldId : '',
            deductibleTaxFieldId:
              typeof formData.deductibleTaxFieldId === 'string' ? formData.deductibleTaxFieldId : '',
          });
        }}
      />
      <Collapse
        ghost
        size="small"
        style={{marginTop: 8}}
        items={[
          ...((document.details?.length ?? 0) > 0
            ? [
                {
                  key: 'detailFill',
                  label: t('app.designer.invoice.detailFillSettings', '明细行自动生成映射'),
                  children: (
                    <SForm
                      idPrefix="invoice_property_detail_fill"
                      hideSubmit
                      formContext={designerFormContext}
                      disabled={disabled}
                      formData={{
                        detailTargetId: options.detailTargetId ?? '',
                        detailDateFieldId: options.detailDateFieldId ?? '',
                        detailInvoiceNoFieldId: options.detailInvoiceNoFieldId ?? '',
                        detailAmountFieldId: options.detailAmountFieldId ?? '',
                        detailDescriptionFieldId: options.detailDescriptionFieldId ?? '',
                      }}
                      schema={detailFillSchema}
                      onChange={({formData}, changed) => {
                        if (disabled || !changed || !formData) return;
                        const nextTarget = typeof formData.detailTargetId === 'string' ? formData.detailTargetId : '';
                        const targetChanged = nextTarget !== (options.detailTargetId ?? '');
                        commitPatch({
                          detailTargetId: nextTarget,
                          detailDateFieldId: targetChanged
                            ? ''
                            : typeof formData.detailDateFieldId === 'string'
                              ? formData.detailDateFieldId
                              : '',
                          detailInvoiceNoFieldId: targetChanged
                            ? ''
                            : typeof formData.detailInvoiceNoFieldId === 'string'
                              ? formData.detailInvoiceNoFieldId
                              : '',
                          detailAmountFieldId: targetChanged
                            ? ''
                            : typeof formData.detailAmountFieldId === 'string'
                              ? formData.detailAmountFieldId
                              : '',
                          detailDescriptionFieldId: targetChanged
                            ? ''
                            : typeof formData.detailDescriptionFieldId === 'string'
                              ? formData.detailDescriptionFieldId
                              : '',
                        });
                      }}
                    />
                  ),
                },
              ]
            : []),
          {
            key: 'advanced',
            label: t('app.designer.invoice.advancedSettings', '高级设置'),
            children: (
              <SForm
                idPrefix="invoice_property_advanced"
                hideSubmit
                formContext={designerFormContext}
                disabled={disabled}
                formData={{
                  budgetBasisOverride: options.budgetBasisOverride,
                  requireVerifiedOverride: options.requireVerifiedOverride,
                  allowCrossUserShared: options.allowCrossUserShared,
                }}
                schema={advancedSchema}
                uiSchema={{
                  allowCrossUserShared: {'ui:widget': 'Switch'},
                }}
                onChange={({formData}, changed) => {
                  if (disabled || !changed || !formData) return;
                  commitPatch({
                    budgetBasisOverride: formData.budgetBasisOverride || 'INHERIT_TENANT',
                    requireVerifiedOverride: formData.requireVerifiedOverride || 'INHERIT_TENANT',
                    allowCrossUserShared: formData.allowCrossUserShared !== false,
                  });
                }}
              />
            ),
          },
        ]}
      />
    </div>
  );
}
