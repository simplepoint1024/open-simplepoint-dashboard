import type {RJSFSchema} from '@rjsf/utils';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import TableActions from '@simplepoint/components/Table/Actions';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useMemo, useRef} from 'react';
import type {BudgetBasis, InvoiceEntityView, TaxpayerType} from '@/api/invoice';

export interface EntityFormValues {
  entityName: string;
  taxNo: string;
  taxpayerType: TaxpayerType;
  defaultBudgetBasis: BudgetBasis;
  defaultEntity: boolean;
  enabled: boolean;
}

export function defaultEntityFormValues(makeDefault: boolean): EntityFormValues {
  return {
    entityName: '',
    taxNo: '',
    taxpayerType: 'GENERAL',
    defaultBudgetBasis: 'EXCL_DEDUCTIBLE_TAX',
    defaultEntity: makeDefault,
    enabled: true,
  };
}

export function toEntityFormValues(row: InvoiceEntityView): EntityFormValues {
  return {
    entityName: row.entityName,
    taxNo: row.taxNo,
    taxpayerType: row.taxpayerType,
    defaultBudgetBasis: row.defaultBudgetBasis,
    defaultEntity: row.defaultEntity,
    enabled: row.enabled,
  };
}

const ENTITY_UI_SCHEMA = {
  defaultEntity: {'ui:widget': 'Switch'},
  enabled: {'ui:widget': 'Switch'},
};

interface EntityDrawerProps {
  open: boolean;
  editing: InvoiceEntityView | null;
  formData: EntityFormValues;
  saving: boolean;
  onChange: (next: EntityFormValues) => void;
  onSubmit: (values: EntityFormValues) => void;
  onClose: () => void;
}

export default function EntityDrawer({
  open,
  editing,
  formData,
  saving,
  onChange,
  onSubmit,
  onClose,
}: EntityDrawerProps) {
  const {t} = useI18n();
  const formRef = useRef<SFormHandle>(null);

  const schema = useMemo<RJSFSchema>(
    () => ({
      type: 'object',
      required: ['entityName', 'taxNo', 'taxpayerType', 'defaultBudgetBasis'],
      properties: {
        entityName: {
          type: 'string',
          title: t('invoice.entities.form.entityName', '企业核算主体抬头名称'),
          maxLength: 200,
        },
        taxNo: {
          type: 'string',
          title: t('invoice.entities.form.taxNo', '纳税人识别号（税号）'),
          maxLength: 32,
        },
        taxpayerType: {
          type: 'string',
          title: t('invoice.entities.form.taxpayerType', '纳税人资格类型'),
          oneOf: [
            {
              const: 'GENERAL',
              title: t('invoice.entities.taxpayer.generalOption', '一般纳税人（可抵扣进项专票）'),
            },
            {
              const: 'SMALL_SCALE',
              title: t('invoice.entities.taxpayer.smallScaleOption', '小规模纳税人（含税全额入账）'),
            },
          ],
        },
        defaultBudgetBasis: {
          type: 'string',
          title: t('invoice.entities.defaultBudgetBasis', '默认预算扣减口径'),
          oneOf: [
            {
              const: 'GROSS',
              title: t('invoice.budgetBasis.grossOption', '按价税合计（含税金额）扣减费用与预算'),
            },
            {
              const: 'EXCL_DEDUCTIBLE_TAX',
              title: t('invoice.budgetBasis.exclTaxOption', '可抵扣专票按不含税金额扣减费用与预算（进项税单列）'),
            },
          ],
        },
        defaultEntity: {
          type: 'boolean',
          title: t('invoice.entities.form.defaultEntity', '设为租户默认抬头'),
        },
        enabled: {
          type: 'boolean',
          title: t('invoice.entities.enabled', '启用状态'),
        },
      },
    }),
    [t],
  );

  return (
    <ResourceDrawer
      open={open}
      placement="right"
      defaultWidth={520}
      locked={saving}
      title={
        editing
          ? t('invoice.entities.editTitle', '编辑核算主体抬头')
          : t('invoice.entities.createTitle', '新增核算主体抬头')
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
          key={editing?.id ?? 'new-invoice-entity'}
          ref={formRef}
          hideSubmit
          i18nNamespaces={['invoice', 'common']}
          disabled={saving}
          schema={schema}
          uiSchema={ENTITY_UI_SCHEMA}
          formData={formData}
          onChange={(event) => onChange((event.formData ?? formData) as EntityFormValues)}
          onSubmit={(event) => onSubmit(event.formData as EntityFormValues)}
        />
      ) : null}
    </ResourceDrawer>
  );
}
