import {localizedTextSchema, localizedDraft, changedLocalizedDraft} from '@simplepoint/shared/i18n/localizedSchema';
import type {LocalizedText} from '@simplepoint/shared/i18n/localizedText';
import type {RJSFSchema} from '@rjsf/utils';
import {normalizedValidation, textField, validationProperties} from './fieldValidation';
import {Alert, App, Badge, Collapse, InputNumber, Segmented, Switch, Tabs, Tag, Typography} from 'antd';
import {
  calculationPropertyTab,
  dependencyPropertyTab,
  designerPropertyEditors,
  type DesignerPropertyRegistry,
} from './extensions';
import {useState} from 'react';
import {calculableField} from './fieldCapabilities';
import {FieldCalculationDialog} from './FieldCalculationProperties';
import SForm from '../SForm/Lazy';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {createIcon} from '@simplepoint/shared/types/icon';
import {componentIcon, designerFormContext} from './presentation';
import {componentLabels} from './labels';
import type {ComponentDescriptor, DesignDocument} from './contracts.ts';
import type {FormDynamicDefault, FormFieldWritePolicy} from '../FormRuntime/contracts.ts';
import {changeNode, locate} from './model.ts';
import {applyFieldEdit, DataEditError, dynamicDefaultsForType, fieldEdit, persistentField} from './dataModel.ts';
import {businessReferenceField} from './relations/model';
import {InlineRelationProvider} from './relations/InlineRelationContext';
import type {SelectedDetailField} from './DetailCanvasContext';
import DetailFieldInspector from './DetailFieldInspector';
import FieldRulesCard from './FieldRulesCard';
import {
  applyFieldAccessMode,
  availableFieldAccessModes,
  hasActiveAdvancedSettings,
  hasSceneLabelOverride,
  isWidthPreset,
  resolveFieldAccessMode,
  type FieldAccessMode,
} from './propertyInspectorModel';

type Props = {
  document: DesignDocument;
  componentId: string;
  components: readonly ComponentDescriptor[];
  disabled: boolean;
  onChange: (document: DesignDocument) => void;
  writePolicies: readonly FormFieldWritePolicy[];
  propertyRegistry?: DesignerPropertyRegistry;
  selectedDetailField?: SelectedDetailField;
  onClearDetailField?: () => void;
  onAddRuleForControl?: (componentId: string) => void;
  onInspectRulesForControl?: (componentId: string) => void;
};

export default function Properties({
  document,
  componentId,
  components,
  disabled,
  onChange,
  writePolicies,
  propertyRegistry = designerPropertyEditors,
  selectedDetailField,
  onClearDetailField,
  onAddRuleForControl,
  onInspectRulesForControl,
}: Props) {
  const {t, locale} = useI18n();
  const {message} = App.useApp();
  const [editing, setEditing] = useState<{componentId: string; mode: 'stored' | 'calculated'}>();
  const [defaultDraft, setDefaultDraft] = useState<string>();
  const [defaultError, setDefaultError] = useState('');
  const [customSpanMode, setCustomSpanMode] = useState(false);
  const [overrideExpanded, setOverrideExpanded] = useState(false);

  if (selectedDetailField) {
    return (
      <DetailFieldInspector
        document={document}
        detailId={selectedDetailField.detailId}
        fieldId={selectedDetailField.fieldId}
        components={components}
        writePolicies={writePolicies}
        disabled={disabled}
        onChange={onChange}
        onBackToDetail={() => onClearDetailField?.()}
      />
    );
  }

  const selected = locate(document, componentId);
  if (!selected) return null;
  const {node, scene, parent} = selected;
  const field = document.fields.find((item) => item.fieldId === node.fieldId);
  const descriptor = components.find(
    (item) => item.type === node.componentType && item.version === node.componentVersion,
  );
  const extensionTabs = propertyRegistry.get(`${node.componentType}@${node.componentVersion}`);
  const tabs = [
    ...(field?.calculation ? [calculationPropertyTab] : []),
    ...extensionTabs,
    ...(field ? [dependencyPropertyTab] : []),
  ];
  const editField = (mode: 'stored' | 'calculated') => {
    if (!disabled) setEditing({componentId, mode});
  };
  const typeLabel = componentLabels(t)[node.componentType] ?? node.componentType;
  const isReference = Boolean(field && businessReferenceField(document, field));
  const sceneOverrideActive = overrideExpanded || hasSceneLabelOverride(node, field);

  const dynamicOptions =
    field &&
    !field.serialNumber &&
    !field.calculation &&
    !isReference &&
    !field.choices.length &&
    field.storageMode === 'STORED'
      ? dynamicDefaultsForType(field.type)
      : [];
  const showInlineDefault = Boolean(
    field && !field.serialNumber && !field.calculation && !isReference && field.storageMode === 'STORED',
  );
  const dynamicLabels: Record<string, string> = {
    CURRENT_USER: t('app.designer.dynamicCurrentUser', '当前登录用户'),
    CURRENT_DEPT: t('app.designer.dynamicCurrentDept', '当前所属部门'),
    TODAY: t('app.designer.dynamicToday', '当前日期'),
    NOW: t('app.designer.dynamicNow', '当前日期时间'),
  };

  // --- Section 1: Basic frequently used settings ---
  const basicProperties: Record<string, RJSFSchema> = {};
  const basicData: Record<string, unknown> = {};
  const basicRequired: string[] = [];

  if (!parent) {
    basicProperties.sceneName = {
      type: 'string',
      title: t('app.designer.sceneName', '场景名称'),
      minLength: 1,
      maxLength: 120,
    };
    basicData.sceneName = scene.name;
    basicRequired.push('sceneName');
    if (scene.type !== 'MAIN') {
      basicProperties.width = {
        type: 'integer',
        title: t('app.designer.overlayWidth', '弹窗/抽屉宽度（px）'),
        minimum: 320,
        maximum: 1600,
      };
      basicData.width = scene.width;
      basicRequired.push('width');
    }
  }

  if (field) {
    basicProperties.fieldLabelLocalization = localizedTextSchema(t('app.designer.fieldLabel', '字段名称'));
    basicData.fieldLabelLocalization = localizedDraft(field.label, field.labelLocalization, locale);
    basicRequired.push('fieldLabelLocalization');
    if (!field.serialNumber) {
      basicProperties.placeholder = {type: 'string', title: t('app.designer.placeholder', '输入提示'), maxLength: 240};
      basicProperties.submitRequired = {type: 'boolean', title: t('app.designer.required', '提交时必填')};
      basicData.placeholder = node.placeholder ?? undefined;
      basicData.submitRequired = field.submitRequired;
    }
    if (showInlineDefault) {
      const currentDefaultKind = field.dynamicDefault
        ? 'DYNAMIC'
        : field.defaultValue && field.defaultValue.kind !== 'NULL'
          ? 'VALUE'
          : 'NONE';
      basicProperties.defaultKind = {
        type: 'string',
        title: t('app.designer.defaultMode', '默认值'),
        oneOf: [
          {const: 'NONE', title: t('app.designer.defaultNone', '不设置')},
          {const: 'VALUE', title: t('app.designer.defaultValue', '指定固定值')},
          ...(dynamicOptions.length
            ? [{const: 'DYNAMIC', title: t('app.designer.defaultDynamic', '动态自动填充')}]
            : []),
        ],
      };
      basicData.defaultKind = defaultDraft !== undefined ? 'VALUE' : currentDefaultKind;
      if (basicData.defaultKind === 'VALUE') {
        basicProperties.defaultText = {
          type: 'string',
          maxLength: 16384,
          title: t('app.designer.defaultText', '默认内容'),
        };
        basicData.defaultText = defaultDraft ?? field.defaultValue?.value ?? '';
      }
      if (basicData.defaultKind === 'DYNAMIC' && dynamicOptions.length) {
        basicProperties.dynamicDefault = {
          type: 'string',
          title: t('app.designer.dynamicDefault', '动态来源'),
          oneOf: dynamicOptions.map((item) => ({const: item, title: dynamicLabels[item] ?? item})),
        };
        basicData.dynamicDefault = field.dynamicDefault ?? dynamicOptions[0];
      }
    }
    if (!isReference && (node.componentType === 'field.select' || field.choices.length)) {
      basicProperties.choices = {
        type: 'array',
        title: t('app.designer.choices', '选项列表'),
        maxItems: 200,
        items: {
          type: 'object',
          required: ['value', 'labelLocalization'],
          properties: {
            value: {type: 'string', title: t('app.designer.choiceValue', '选项值'), minLength: 1, maxLength: 256},
            labelLocalization: localizedTextSchema(t('app.designer.choiceLabel', '显示名称')),
          },
        },
      };
      basicData.choices = field.choices.map((choice) => ({
        ...choice,
        labelLocalization: localizedDraft(choice.label, choice.labelLocalization, locale),
      }));
    }
  } else {
    basicProperties.labelLocalization = {
      ...localizedTextSchema(t('app.designer.label', '显示标题')),
      type: ['object', 'null'],
      default: null,
    };
    basicData.labelLocalization =
      node.label || node.labelLocalization
        ? localizedDraft(node.label ?? '', node.labelLocalization, locale)
        : undefined;
  }

  if (node.componentType.startsWith('action.open-')) {
    const type = node.componentType === 'action.open-dialog' ? 'DIALOG' : 'DRAWER';
    basicProperties.targetSceneId = {
      type: 'string',
      title: t('app.designer.targetScene', '打开场景'),
      oneOf: document.scenes
        .filter((target) => target.type === type && target.sceneId !== scene.sceneId)
        .map((target) => ({const: target.sceneId, title: target.name})),
    };
    basicData.targetSceneId = node.targetSceneId;
    basicRequired.push('targetSceneId');
  }

  // --- Section 2: Unified Access / Lock Mode ---
  const accessMode = resolveFieldAccessMode(node, field);
  const accessModes = availableFieldAccessModes(true, field, writePolicies);
  const accessLabels: Record<FieldAccessMode, string> = {
    EDITABLE: t('app.designer.writeEditable', '始终可编辑'),
    CREATE_ONLY: t('app.designer.writeCreateOnly', '仅新建时填写'),
    UNTIL_SUBMITTED: t('app.designer.writeUntilSubmitted', '提交审批后锁定'),
    SYSTEM_LOCKED: t('app.designer.accessModeSystemLocked', '系统自动填充（禁止手工修改）'),
    UI_READ_ONLY: t('app.designer.readOnly', '仅界面只读'),
  };
  const accessHints: Record<FieldAccessMode, string> = {
    EDITABLE: t('app.designer.accessHintEditable', '用户在新建和编辑记录时均可正常修改该字段。'),
    CREATE_ONLY: t('app.designer.accessHintCreateOnly', '仅首次填写时可编辑，保存后服务端自动锁定不可改。'),
    UNTIL_SUBMITTED: t('app.designer.accessHintUntilSubmitted', '草稿阶段可改，提交审批后自动锁定防篡改。'),
    SYSTEM_LOCKED: t(
      'app.designer.accessHintSystemLocked',
      '禁止用户手工修改且服务端防伪造；可配合动态默认值或关联自动带出使用。',
    ),
    UI_READ_ONLY: t('app.designer.accessHintUiReadOnly', '界面展示为只读态，但仍可由规则或脚本赋值。'),
  };

  // --- Section 3: Advanced & Storage (collapsed by default) ---
  const advancedProperties: Record<string, RJSFSchema> = {};
  const advancedData: Record<string, unknown> = {};
  const advancedRequired: string[] = [];

  if (field) {
    if (calculableField(field)) {
      advancedProperties.calculationMode = {
        type: 'string',
        title: t('app.calculation.mode', '字段来源'),
        oneOf: [
          {const: 'stored', title: t('app.calculation.stored', '用户填写')},
          {const: 'calculated', title: t('app.calculation.calculated', '公式计算')},
        ],
      };
      advancedData.calculationMode = field.calculation ? 'calculated' : 'stored';
    }
    if (!field.serialNumber && field.type === 'STRING') {
      advancedProperties.length = {
        type: 'integer',
        title: t('app.designer.maxLengthLabel', '最大字数'),
        minimum: 1,
        maximum: 65535,
      };
      advancedData.length = field.length;
      advancedRequired.push('length');
    }
    if (field.type === 'DECIMAL') {
      advancedProperties.precision = {
        type: 'integer',
        title: t('app.designer.precision', '总位数'),
        minimum: 1,
        maximum: 38,
      };
      advancedProperties.scale = {
        type: 'integer',
        title: t('app.designer.scale', '保留小数位'),
        minimum: 0,
        maximum: field.precision ?? 38,
      };
      advancedData.precision = field.precision;
      advancedData.scale = field.scale;
      advancedRequired.push('precision', 'scale');
    }
    if (persistentField(field) && !field.serialNumber) {
      advancedProperties.storageRequired = {
        type: 'boolean',
        title: t('app.designer.storageRequiredFriendly', '草稿也必须非空'),
        description: t(
          'app.designer.storageRequiredHint',
          '开启后保存草稿时也不可为空，普通字段需同时设置固定默认值。',
        ),
      };
      advancedData.storageRequired = field.storageRequired;
    }
    if (!field.serialNumber && textField(field.type)) {
      advancedProperties.validation = validationProperties(t, field.length ?? undefined);
      advancedData.validation = field.validation ?? {};
    }
  }
  advancedProperties.description = {
    type: 'string',
    title: t('app.designer.description', '填写说明（悬停问号提示）'),
    maxLength: 500,
  };
  advancedData.description = node.description ?? undefined;

  if (!extensionTabs.length && descriptor && Object.keys(descriptor.propertySchema).length) {
    advancedProperties.properties = {
      type: 'object',
      title: t('app.designer.extensionProperties', '组件属性'),
      required: Object.values(descriptor.propertySchema)
        .filter((property) => property.required)
        .map((property) => property.name),
      properties: Object.fromEntries(
        Object.entries(descriptor.propertySchema).map(([key, property]): [string, RJSFSchema] => [
          key,
          {
            type: 'object',
            title: key,
            required: ['kind'],
            properties: {kind: {type: 'string', enum: property.acceptedKinds}, value: {type: ['string', 'null']}},
          },
        ]),
      ),
    };
    advancedData.properties = node.properties;
  }

  const applyFieldDefault = (kind: string, rawText: string, dynamic?: FormDynamicDefault) => {
    if (!field) return;
    try {
      const nextEdit =
        kind === 'NONE'
          ? {...fieldEdit(field), defaultMode: 'NONE' as const, defaultText: '', dynamicDefault: undefined}
          : kind === 'DYNAMIC'
            ? {
                ...fieldEdit(field),
                defaultMode: 'DYNAMIC' as const,
                defaultText: '',
                dynamicDefault: dynamic ?? dynamicOptions[0],
              }
            : {...fieldEdit(field), defaultMode: 'VALUE' as const, defaultText: rawText, dynamicDefault: undefined};
      const updated = applyFieldEdit(document, field, nextEdit, components, writePolicies, false, 'form');
      setDefaultError('');
      setDefaultDraft(undefined);
      onChange(updated);
    } catch (error) {
      setDefaultError(
        error instanceof DataEditError && error.code === 'defaultValue'
          ? t('app.designer.dataDefaultError', '默认值须符合字段类型、长度、精度和选项；存储非空字段须有非空默认值。')
          : t('app.designer.invalid', '无法应用此修改，请检查表单配置。'),
      );
    }
  };

  const currentSpan = Math.max(1, Math.min(24, node.columnSpan || 24));
  const showCustomSpan = customSpanMode || !isWidthPreset(currentSpan);
  const hasAdvanced = hasActiveAdvancedSettings(node, field);

  const renderTabs = () => (
    <Tabs
      key={componentId}
      className="sp-form-property-tabs"
      defaultActiveKey="general"
      items={[
        {
          key: 'general',
          icon: createIcon(componentIcon(node.componentType)),
          label: t('app.designer.properties', '属性'),
          children: (
            <div className="sp-form-inspector-body">
              {defaultError ? <Alert type="error" showIcon title={defaultError} style={{marginBottom: 10}} /> : null}

              <div className="sp-form-inspector-section">
                <div className="sp-form-inspector-section-title">{t('app.designer.sectionBasic', '常用设置')}</div>
                <SForm
                  formContext={designerFormContext}
                  key={`basic:${componentId}:${Boolean(editing)}`}
                  idPrefix="design_property"
                  hideSubmit
                  disabled={disabled}
                  liveValidate="onChange"
                  schema={{type: 'object', properties: basicProperties, required: basicRequired}}
                  formData={basicData}
                  onChange={({formData}, changedField) => {
                    if (disabled || !formData || !changedField) return;
                    const values = formData as Record<string, unknown>;
                    if (
                      showInlineDefault &&
                      (changedField.includes('defaultKind') ||
                        changedField.includes('defaultText') ||
                        changedField.includes('dynamicDefault'))
                    ) {
                      const kind = String(values.defaultKind ?? 'NONE');
                      if (kind === 'NONE') {
                        setDefaultDraft(undefined);
                        applyFieldDefault('NONE', '');
                      } else if (kind === 'DYNAMIC') {
                        setDefaultDraft(undefined);
                        applyFieldDefault('DYNAMIC', '', values.dynamicDefault as FormDynamicDefault | undefined);
                      } else {
                        const rawText = String(values.defaultText ?? '');
                        setDefaultDraft(rawText);
                        if (rawText.trim()) applyFieldDefault('VALUE', rawText);
                      }
                      return;
                    }
                    onChange(
                      changeNode(document, componentId, (next, nextField, nextScene) => {
                        if (nextField) {
                          const fieldLocalization = changedLocalizedDraft(
                            nextField.label,
                            nextField.labelLocalization,
                            values.fieldLabelLocalization as LocalizedText | undefined,
                            locale,
                          );
                          if (fieldLocalization) {
                            nextField.labelLocalization = fieldLocalization;
                            nextField.label = fieldLocalization.defaultValue;
                            if (!sceneOverrideActive) {
                              delete next.labelLocalization;
                              next.label = null;
                            }
                          }
                          if (basicProperties.placeholder) {
                            next.placeholder = values.placeholder ? String(values.placeholder) : null;
                          }
                          if (basicProperties.submitRequired) {
                            nextField.submitRequired = Boolean(values.submitRequired);
                          }
                          if (basicProperties.choices) {
                            nextField.choices = Array.isArray(values.choices)
                              ? values.choices.map(
                                  (choice: {value: string; labelLocalization?: LocalizedText}, index: number) => {
                                    const previous = nextField.choices[index];
                                    const localization = changedLocalizedDraft(
                                      previous?.label ?? '',
                                      previous?.labelLocalization,
                                      choice.labelLocalization,
                                      locale,
                                    );
                                    return {
                                      value: choice.value,
                                      label: localization?.defaultValue ?? previous?.label ?? '',
                                      ...(localization ? {labelLocalization: localization} : {}),
                                    };
                                  },
                                )
                              : [];
                          }
                        } else {
                          const localization = changedLocalizedDraft(
                            node.label ?? '',
                            node.labelLocalization,
                            (values.labelLocalization as LocalizedText | null | undefined) ?? undefined,
                            locale,
                          );
                          if (
                            localization &&
                            !localization.defaultValue.trim() &&
                            Object.values(localization.translations).every((value) => !value.trim())
                          ) {
                            delete next.labelLocalization;
                            next.label = null;
                          } else if (localization) {
                            next.labelLocalization = localization;
                            next.label = localization.defaultValue;
                          }
                        }
                        if (nextScene) {
                          nextScene.name = String(values.sceneName ?? '');
                          if (nextScene.type !== 'MAIN') nextScene.width = Number(values.width ?? 640);
                        }
                        if (basicProperties.targetSceneId) {
                          next.targetSceneId = typeof values.targetSceneId === 'string' ? values.targetSceneId : null;
                        }
                      }),
                    );
                  }}
                />

                {parent ? (
                  <div className="sp-form-width-control">
                    <div className="sp-form-width-header">
                      <span className="sp-form-width-label">{t('app.designer.widthPreset', '字段宽度')}</span>
                      <span className="sp-form-width-value">{currentSpan}/24</span>
                    </div>
                    <Segmented
                      block
                      size="small"
                      disabled={disabled}
                      value={showCustomSpan ? 'custom' : currentSpan}
                      onChange={(value) => {
                        if (value === 'custom') {
                          setCustomSpanMode(true);
                          return;
                        }
                        setCustomSpanMode(false);
                        onChange(
                          changeNode(document, componentId, (next) => {
                            next.columnSpan = Number(value);
                          }),
                        );
                      }}
                      options={[
                        {value: 24, label: t('app.designer.spanFull', '整行')},
                        {value: 12, label: '1/2'},
                        {value: 8, label: '1/3'},
                        {value: 6, label: '1/4'},
                        {value: 'custom', label: t('app.designer.spanCustom', '自定义')},
                      ]}
                    />
                    {showCustomSpan ? (
                      <div className="sp-form-width-custom">
                        <Typography.Text type="secondary">
                          {t('app.designer.columnSpan', '栅格格数（1-24）')}
                        </Typography.Text>
                        <InputNumber
                          size="small"
                          min={1}
                          max={24}
                          disabled={disabled}
                          value={currentSpan}
                          onChange={(value) => {
                            if (typeof value === 'number' && Number.isInteger(value)) {
                              onChange(
                                changeNode(document, componentId, (next) => {
                                  next.columnSpan = value;
                                }),
                              );
                            }
                          }}
                        />
                      </div>
                    ) : null}
                  </div>
                ) : null}
              </div>

              {parent && (!field || (!field.serialNumber && !field.calculation)) ? (
                <div className="sp-form-inspector-section">
                  <div className="sp-form-inspector-section-title">
                    {t('app.designer.sectionAccess', '填写与锁定规则')}
                  </div>
                  <SForm
                    formContext={designerFormContext}
                    key={`access:${componentId}`}
                    idPrefix="design_access"
                    hideSubmit
                    disabled={disabled}
                    schema={{
                      type: 'object',
                      properties: {
                        accessMode: {
                          type: 'string',
                          title: t('app.designer.accessModeLabel', '可编辑时机'),
                          oneOf: accessModes.map((mode) => ({const: mode, title: accessLabels[mode]})),
                        },
                      },
                    }}
                    formData={{accessMode}}
                    onChange={({formData}, changedField) => {
                      if (disabled || !formData || !changedField) return;
                      onChange(
                        changeNode(document, componentId, (next, nextField) => {
                          applyFieldAccessMode(next, nextField, formData.accessMode as FieldAccessMode, writePolicies);
                        }),
                      );
                    }}
                  />
                  <Typography.Text type="secondary" className="sp-form-inspector-muted">
                    {accessHints[accessMode]}
                  </Typography.Text>
                </div>
              ) : null}

              {parent ? (
                <FieldRulesCard
                  document={document}
                  componentId={componentId}
                  fieldId={node.fieldId}
                  disabled={disabled}
                  onAddRule={onAddRuleForControl}
                  onInspectRules={onInspectRulesForControl}
                />
              ) : null}

              <Collapse
                ghost
                className="sp-form-inspector-advanced"
                items={[
                  {
                    key: 'advanced',
                    label: (
                      <span className="sp-form-inspector-advanced-label">
                        {createIcon('SlidersOutlined')}
                        <span>{t('app.designer.sectionAdvanced', '高级与存储')}</span>
                        {hasAdvanced ? <Badge status="processing" /> : null}
                      </span>
                    ),
                    children: (
                      <div className="sp-form-inspector-advanced-body">
                        {field ? (
                          <div className="sp-form-scene-override-row">
                            <span className="sp-form-scene-override-label">
                              {t('app.designer.sceneLabelOverride', '仅在本场景使用独立显示标题')}
                            </span>
                            <Switch
                              size="small"
                              disabled={disabled}
                              checked={sceneOverrideActive}
                              onChange={(checked) => {
                                setOverrideExpanded(checked);
                                onChange(
                                  changeNode(document, componentId, (next) => {
                                    if (checked) {
                                      next.label = field.label;
                                    } else {
                                      next.label = null;
                                      delete next.labelLocalization;
                                    }
                                  }),
                                );
                              }}
                            />
                          </div>
                        ) : null}
                        {field && sceneOverrideActive ? (
                          <SForm
                            formContext={designerFormContext}
                            key={`scene-label:${componentId}`}
                            idPrefix="design_scene_label"
                            hideSubmit
                            disabled={disabled}
                            schema={{
                              type: 'object',
                              properties: {
                                labelLocalization: {
                                  ...localizedTextSchema(t('app.designer.sceneDisplayLabel', '本场景显示标题')),
                                  type: ['object', 'null'],
                                  default: null,
                                },
                              },
                            }}
                            formData={{
                              labelLocalization: localizedDraft(
                                node.label ?? field.label,
                                node.labelLocalization,
                                locale,
                              ),
                            }}
                            onChange={({formData}, changedField) => {
                              if (disabled || !formData || !changedField) return;
                              onChange(
                                changeNode(document, componentId, (next) => {
                                  const loc = changedLocalizedDraft(
                                    node.label ?? '',
                                    node.labelLocalization,
                                    (formData.labelLocalization as LocalizedText | null | undefined) ?? undefined,
                                    locale,
                                  );
                                  if (loc) {
                                    next.labelLocalization = loc;
                                    next.label = loc.defaultValue;
                                  }
                                }),
                              );
                            }}
                          />
                        ) : null}
                        <SForm
                          formContext={designerFormContext}
                          key={`advanced:${componentId}:${Boolean(editing)}`}
                          idPrefix="design_advanced"
                          hideSubmit
                          disabled={disabled}
                          liveValidate="onChange"
                          schema={{type: 'object', properties: advancedProperties, required: advancedRequired}}
                          formData={advancedData}
                          onChange={({formData}, changedField) => {
                            if (disabled || !formData || !changedField) return;
                            const values = formData as Record<string, unknown>;
                            if (
                              advancedProperties.calculationMode &&
                              values.calculationMode !== advancedData.calculationMode
                            ) {
                              editField(values.calculationMode === 'calculated' ? 'calculated' : 'stored');
                              return;
                            }
                            onChange(
                              changeNode(document, componentId, (next, nextField) => {
                                next.description = values.description ? String(values.description) : null;
                                if (nextField) {
                                  if (advancedProperties.length) nextField.length = Number(values.length ?? 255);
                                  if (nextField.type === 'DECIMAL') {
                                    nextField.precision = Number(values.precision ?? 18);
                                    nextField.scale = Number(values.scale ?? 0);
                                  }
                                  if (advancedProperties.storageRequired) {
                                    nextField.storageRequired = Boolean(values.storageRequired);
                                  }
                                  if (textField(nextField.type)) {
                                    const validation = normalizedValidation(
                                      values.validation as typeof nextField.validation,
                                    );
                                    if (validation) nextField.validation = validation;
                                    else delete nextField.validation;
                                  }
                                }
                                if (advancedProperties.properties) {
                                  next.properties = (values.properties ?? {}) as typeof next.properties;
                                }
                              }),
                            );
                          }}
                        />
                        {field?.storageCode ? (
                          <div className="sp-form-storage-code-row">
                            <Typography.Text type="secondary">
                              {t('app.designer.storageCode', '字段编码')}
                            </Typography.Text>
                            <Typography.Text
                              code
                              copyable={{
                                onCopy: () => {
                                  void message.success(t('app.designer.copied', '已复制字段编码'));
                                },
                              }}
                            >
                              {field.storageCode}
                            </Typography.Text>
                          </div>
                        ) : null}
                      </div>
                    ),
                  },
                ]}
              />
            </div>
          ),
        },
        ...tabs.map((tab) => {
          const Content = tab.component;
          return {
            key: tab.key,
            icon: createIcon(tab.icon),
            label: t(tab.labelKey, tab.label),
            children: (
              <Content
                node={node}
                disabled={disabled}
                document={document}
                components={components}
                writePolicies={writePolicies}
                onEditField={editField}
                onDocumentChange={onChange}
                onChange={(updated) =>
                  onChange(changeNode(document, componentId, (target) => Object.assign(target, updated)))
                }
              />
            ),
          };
        }),
      ]}
    />
  );

  return (
    <div className="sp-form-designer-properties" data-component-id={componentId}>
      <div className="sp-form-inspector-header">
        <div className="sp-form-inspector-type">
          {createIcon(componentIcon(node.componentType))}
          <span className="sp-form-inspector-title-text">{typeLabel}</span>
        </div>
        <div className="sp-form-inspector-tags">
          {field?.calculation ? <Tag color="purple">{t('app.calculation.calculated', '公式计算')}</Tag> : null}
          {field?.serialNumber ? <Tag color="blue">{t('numbering.label', '流水号')}</Tag> : null}
          {isReference ? <Tag color="cyan">{t('app.relation.field', '关联记录')}</Tag> : null}
        </div>
      </div>

      {node.componentType === 'field.reference' && node.fieldId ? (
        <InlineRelationProvider
          key={`${componentId}:${node.fieldId}`}
          document={document}
          source={{fieldId: node.fieldId}}
          disabled={disabled}
          onDocumentChange={onChange}
        >
          {renderTabs()}
        </InlineRelationProvider>
      ) : (
        renderTabs()
      )}

      {field && editing?.componentId === componentId ? (
        <FieldCalculationDialog
          key={componentId}
          node={node}
          field={field}
          mode={editing.mode}
          document={document}
          components={components}
          writePolicies={writePolicies}
          disabled={disabled}
          onDocumentChange={onChange}
          onClose={() => setEditing(undefined)}
        />
      ) : null}
    </div>
  );
}
