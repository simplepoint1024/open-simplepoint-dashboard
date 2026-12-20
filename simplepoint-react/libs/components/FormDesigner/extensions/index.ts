import {standardComponentTypes} from '../../FormComponents/Standard/model';
import StandardProperties from '../../FormComponents/Standard/Properties';
import StandardPreview from '../../FormComponents/Standard/Preview';
import DetailPreview from '../../FormComponents/Detail/Preview';
import type {ComponentType} from 'react';
import type {FormComponentDefinition, FormFieldWritePolicy} from '../../FormRuntime/contracts';
import type {ComponentDescriptor, DesignDocument} from '../contracts';
import MatrixProperties from '../../FormComponents/Matrix/Properties';
import {
  DetailDisplayProperties,
  DetailFieldsProperties,
  DetailIndexesProperties,
} from '../../FormComponents/Detail/Properties';
import FieldCalculationProperties from '../FieldCalculationProperties';
import FieldDependencyProperties from '../FieldDependencyProperties';
import {
  ReferenceAutofillProperties,
  ReferenceDataSourceProperties,
  ReferenceFiltersProperties,
} from '../../FormComponents/Reference/Properties';
import SerialNumberProperties from '../../FormComponents/SerialNumber/Properties';
import SerialNumberPreview from '../../FormComponents/SerialNumber/Preview';
import {SERIAL_NUMBER} from '../../FormComponents/SerialNumber/model';
import IdentityProperties from '../../FormComponents/Identity/Properties';
import {ROLE_COMPONENT, USER_COMPONENT} from '../../FormComponents/Identity/model';
import ScheduleRuleProperties from '../../FormComponents/ScheduleRule/Properties';
import ScheduleRulePreview from '../../FormComponents/ScheduleRule/Preview';
import {SCHEDULE_RULE_COMPONENT} from '../../FormComponents/ScheduleRule/model';
import LocationProperties from '../../FormComponents/Location/Properties';
import LocationPreview from '../../FormComponents/Location/Preview';
import {LOCATION_COMPONENT} from '../../FormComponents/Location/model';
import PhoneProperties from '../../FormComponents/Phone/Properties';
import PhonePreview from '../../FormComponents/Phone/Preview';
import {PHONE_COMPONENT} from '../../FormComponents/Phone/model';
import InvoiceProperties from '../../FormComponents/Invoice/Properties';
import InvoicePreview from '../../FormComponents/Invoice/Preview';
import {INVOICE_COMPONENT} from '../../FormComponents/Invoice/model';

export type DesignerPropertyEditorProps = {
  node: FormComponentDefinition;
  document: DesignDocument;
  components: readonly ComponentDescriptor[];
  writePolicies: readonly FormFieldWritePolicy[];
  disabled: boolean;
  onChange: (node: FormComponentDefinition) => void;
  onDocumentChange: (document: DesignDocument) => void;
  onEditField?: (mode: 'stored' | 'calculated') => void;
};
/** Every property extension declares its own stable tab identity, icon and content. */
export type DesignerPropertyTab = {
  key: string;
  labelKey: string;
  label: string;
  icon: string;
  component: ComponentType<DesignerPropertyEditorProps>;
};
export const calculationPropertyTab: DesignerPropertyTab = {
  key: 'calculation',
  labelKey: 'app.calculation.title',
  label: '计算公式',
  icon: 'CalculatorOutlined',
  component: FieldCalculationProperties,
};
export const dependencyPropertyTab: DesignerPropertyTab = {
  key: 'dependencies',
  labelKey: 'app.calculation.dependencies',
  label: '依赖关系',
  icon: 'BranchesOutlined',
  component: FieldDependencyProperties,
};
export class DesignerPropertyRegistry {
  private readonly entries = new Map<string, readonly DesignerPropertyTab[]>();
  constructor(entries: readonly (readonly [string, readonly DesignerPropertyTab[]])[]) {
    for (const [type, tabs] of entries) {
      if (
        this.entries.has(type) ||
        tabs.some(
          (tab) =>
            !tab.key || ['general', 'calculation', 'dependencies'].includes(tab.key) || !tab.icon || !tab.labelKey,
        ) ||
        new Set(tabs.map((tab) => tab.key)).size !== tabs.length
      )
        throw new Error('Invalid designer property tabs');
      this.entries.set(type, Object.freeze(tabs.map((tab) => Object.freeze({...tab}))));
    }
  }
  get(type: string) {
    return this.entries.get(type) ?? [];
  }
}
export const designerPropertyEditors = new DesignerPropertyRegistry([
  [
    SERIAL_NUMBER + '@1',
    [
      {
        key: 'numbering',
        labelKey: 'numbering.rule',
        label: '流水号规则',
        icon: 'NumberOutlined',
        component: SerialNumberProperties,
      },
    ],
  ],
  [
    USER_COMPONENT + '@1',
    [
      {
        key: 'identity',
        labelKey: 'app.designer.identity.settings',
        label: '身份配置',
        icon: 'UserOutlined',
        component: IdentityProperties,
      },
    ],
  ],
  [
    ROLE_COMPONENT + '@1',
    [
      {
        key: 'identity',
        labelKey: 'app.designer.identity.settings',
        label: '角色配置',
        icon: 'SafetyCertificateOutlined',
        component: IdentityProperties,
      },
    ],
  ],
  [
    SCHEDULE_RULE_COMPONENT + '@1',
    [
      {
        key: 'scheduleRule',
        labelKey: 'app.designer.scheduleRule.settings',
        label: '调度规则配置',
        icon: 'ClockCircleOutlined',
        component: ScheduleRuleProperties,
      },
    ],
  ],
  [
    LOCATION_COMPONENT + '@1',
    [
      {
        key: 'location',
        labelKey: 'app.designer.location.settings',
        label: '定位规则配置',
        icon: 'AimOutlined',
        component: LocationProperties,
      },
    ],
  ],
  [
    PHONE_COMPONENT + '@1',
    [
      {
        key: 'phone',
        labelKey: 'app.designer.phone.settings',
        label: '地区手机号配置',
        icon: 'PhoneOutlined',
        component: PhoneProperties,
      },
    ],
  ],
  [
    INVOICE_COMPONENT + '@1',
    [
      {
        key: 'invoice',
        labelKey: 'app.designer.invoice.settings',
        label: '发票规则配置',
        icon: 'FileTextOutlined',
        component: InvoiceProperties,
      },
    ],
  ],
  [
    'field.reference@1',
    [
      {
        key: 'dataSource',
        labelKey: 'app.relation.tabDataSource',
        label: '数据来源',
        icon: 'DatabaseOutlined',
        component: ReferenceDataSourceProperties,
      },
      {
        key: 'filters',
        labelKey: 'app.relation.tabFiltersShort',
        label: '筛选校验',
        icon: 'FilterOutlined',
        component: ReferenceFiltersProperties,
      },
      {
        key: 'autofill',
        labelKey: 'app.relation.tabAutofill',
        label: '自动带出',
        icon: 'SwapOutlined',
        component: ReferenceAutofillProperties,
      },
    ],
  ],
  ...standardComponentTypes
    .filter((type) => type !== 'display.divider')
    .map(
      (type) =>
        [
          type + '@1',
          [
            {
              key: 'content',
              labelKey: 'app.designer.componentSettings',
              label: '组件配置',
              icon: 'SettingOutlined',
              component: StandardProperties,
            },
          ],
        ] as const,
    ),
  [
    'layout.matrix@1',
    [
      {
        key: 'layout',
        labelKey: 'app.designer.groupLayout',
        label: '布局与展示',
        icon: 'LayoutOutlined',
        component: MatrixProperties,
      },
    ],
  ],
  [
    'data.detail@1',
    [
      {
        key: 'fields',
        labelKey: 'app.designer.fields',
        label: '字段',
        icon: 'UnorderedListOutlined',
        component: DetailFieldsProperties,
      },
      {
        key: 'indexes',
        labelKey: 'app.designer.indexes',
        label: '索引',
        icon: 'DatabaseOutlined',
        component: DetailIndexesProperties,
      },
      {
        key: 'display',
        labelKey: 'app.designer.detailDisplay',
        label: '显示',
        icon: 'EyeOutlined',
        component: DetailDisplayProperties,
      },
    ],
  ],
]);

export const designerPreviews = new Map<string, ComponentType<Pick<DesignerPropertyEditorProps, 'node' | 'document'>>>([
  [SERIAL_NUMBER + '@1', SerialNumberPreview],
  [SCHEDULE_RULE_COMPONENT + '@1', ScheduleRulePreview],
  [LOCATION_COMPONENT + '@1', LocationPreview],
  [PHONE_COMPONENT + '@1', PhonePreview],
  [INVOICE_COMPONENT + '@1', InvoicePreview],
  ['data.detail@1', DetailPreview],
  ...[...standardComponentTypes, 'field.switch'].map((type) => [type + '@1', StandardPreview] as const),
]);
