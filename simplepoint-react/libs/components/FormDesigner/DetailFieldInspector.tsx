import {useContext, useState} from 'react';
import {Alert, App, Badge, Collapse, Tag, Typography} from 'antd';
import type {RJSFSchema} from '@rjsf/utils';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {createIcon} from '@simplepoint/shared/types/icon';
import {changedLocalizedDraft, localizedDraft, localizedTextSchema} from '@simplepoint/shared/i18n/localizedSchema';
import type {LocalizedText} from '@simplepoint/shared/i18n/localizedText';
import SForm from '../SForm/Lazy';
import TableActions from '../Table/Actions';
import type {ComponentDescriptor, DesignDocument, DesignField} from './contracts';
import type {FormDynamicDefault, FormFieldType, FormFieldWritePolicy} from '../FormRuntime/contracts';
import {designerFormContext} from './presentation';
import {
  allowedFieldTypes,
  applyFieldEdit,
  changeFieldType,
  DataEditError,
  dynamicDefaultsForType,
  fieldEdit,
  persistentField,
  calculableField,
} from './dataModel';
import {normalizedValidation, textField, validationProperties} from './fieldValidation';
import {businessReferenceField, detailDesignDocument, fieldRelation} from './relations/model';
import {DesignerRelationContext} from './relations/Context';
import RelationEditor from './relations/Editor';
import FieldDefinitionDialog from './FieldDefinitionDialog';
import {
  applyFieldAccessMode,
  availableFieldAccessModes,
  hasActiveAdvancedSettings,
  resolveFieldAccessMode,
  type FieldAccessMode,
} from './propertyInspectorModel';

type Props = {
  document: DesignDocument;
  detailId: string;
  fieldId: string;
  components: readonly ComponentDescriptor[];
  writePolicies: readonly FormFieldWritePolicy[];
  disabled: boolean;
  onChange: (document: DesignDocument) => void;
  onBackToDetail: () => void;
};

/** Direct inline inspector for a detail-table column clicked on the canvas. */
export default function DetailFieldInspector({
  document,
  detailId,
  fieldId,
  components,
  writePolicies,
  disabled,
  onChange,
  onBackToDetail,
}: Props) {
  const {t, locale} = useI18n();
  const {message} = App.useApp();
  const directory = useContext(DesignerRelationContext);
  const [formulaMode, setFormulaMode] = useState<'stored' | 'calculated'>();
  const [relationOpen, setRelationOpen] = useState(false);
  const [defaultDraft, setDefaultDraft] = useState<string>();
  const [inlineError, setInlineError] = useState('');

  const detail = document.details?.find((item) => item.detailId === detailId);
  const field = detail?.fields.find((item) => item.fieldId === fieldId);
  if (!detail || !field) return null;

  const detailDoc = detailDesignDocument(document, detail);
  const isReference = businessReferenceField(detailDoc, field);
  const relation = fieldRelation(document, {detailId, fieldId});
  const canConfigureRelation = Boolean(
    directory &&
      components.some((item) => item.type === 'field.reference' && item.version === '1') &&
      field.type === 'UUID' &&
      ['STORED', 'REFERENCE'].includes(field.storageMode) &&
      !field.choices.length &&
      (!field.defaultValue || field.defaultValue.kind === 'NULL'),
  );

  const commitDetailDoc = (nextDetailDoc: DesignDocument) => {
    onChange({
      ...document,
      details: document.details?.map((item) =>
        item.detailId === detailId ? {...item, fields: nextDetailDoc.fields, indexes: nextDetailDoc.indexes} : item,
      ),
    });
  };

  const commitFieldMutate = (mutate: (next: DesignField) => void) => {
    const cloned = structuredClone(field);
    mutate(cloned);
    setInlineError('');
    commitDetailDoc({
      ...detailDoc,
      fields: detailDoc.fields.map((item) => (item.fieldId === fieldId ? cloned : item)),
    });
  };

  const applyEditCommand = (nextEdit: ReturnType<typeof fieldEdit>) => {
    try {
      const next = applyFieldEdit(detailDoc, field, nextEdit, components, writePolicies, false, 'detail');
      setInlineError('');
      setDefaultDraft(undefined);
      commitDetailDoc(next);
    } catch (error) {
      setInlineError(
        error instanceof DataEditError && error.code === 'defaultValue'
          ? t('app.designer.dataDefaultError', '默认值须符合字段类型、长度、精度和选项；存储非空字段须有非空默认值。')
          : t('app.designer.dataConstraints', '请检查字段名称、长度、精度和写入规则。'),
      );
    }
  };

  const fieldTypeLabels: Record<FormFieldType, string> = {
    STRING: t('app.designer.type.string', '单行文本 (STRING)'),
    TEXT: t('app.designer.type.text', '长文本 (TEXT)'),
    BOOLEAN: t('app.designer.type.boolean', '是/否 (BOOLEAN)'),
    INT32: t('app.designer.type.int32', '整数 (INT32)'),
    INT64: t('app.designer.type.int64', '长整数 (INT64)'),
    DECIMAL: t('app.designer.type.decimal', '金额/小数 (DECIMAL)'),
    DATE: t('app.designer.type.date', '日期 (DATE)'),
    TIME: t('app.designer.type.time', '时间 (TIME)'),
    DATETIME: t('app.designer.type.datetime', '日期时间 (DATETIME)'),
    UUID: t('app.designer.type.uuid', '唯一标识/关联 (UUID)'),
    JSON: t('app.designer.type.json', '结构化数据 (JSON)'),
  };

  const accessMode = resolveFieldAccessMode(undefined, field);
  const accessModes = availableFieldAccessModes(false, field, writePolicies);
  const accessLabels: Record<FieldAccessMode, string> = {
    EDITABLE: t('app.designer.writeEditable', '始终可编辑'),
    CREATE_ONLY: t('app.designer.writeCreateOnly', '仅新建时填写'),
    UNTIL_SUBMITTED: t('app.designer.writeUntilSubmitted', '提交审批后锁定'),
    SYSTEM_LOCKED: t('app.designer.accessModeSystemLocked', '系统自动填充（禁止手工修改）'),
    UI_READ_ONLY: t('app.designer.readOnly', '仅界面只读'),
  };

  const dynamicOptions =
    !field.serialNumber && !field.calculation && !isReference && !field.choices.length && field.storageMode === 'STORED'
      ? dynamicDefaultsForType(field.type)
      : [];
  const defaultKind = field.dynamicDefault
    ? 'DYNAMIC'
    : field.defaultValue && field.defaultValue.kind !== 'NULL'
      ? 'VALUE'
      : 'NONE';
  const showDefaultConfig = !field.serialNumber && !field.calculation && !isReference && field.storageMode === 'STORED';
  const dynamicLabels: Record<string, string> = {
    CURRENT_USER: t('app.designer.dynamicCurrentUser', '当前登录用户'),
    CURRENT_DEPT: t('app.designer.dynamicCurrentDept', '当前所属部门'),
    TODAY: t('app.designer.dynamicToday', '当前日期'),
    NOW: t('app.designer.dynamicNow', '当前日期时间'),
  };

  const basicProperties: Record<string, RJSFSchema> = {
    labelLocalization: localizedTextSchema(t('app.designer.columnLabel', '列名称')),
    type: {
      type: 'string',
      title: t('app.designer.fieldType', '数据类型'),
      oneOf: allowedFieldTypes(detailDoc, field, components).map((item) => ({
        const: item,
        title: fieldTypeLabels[item] ?? item,
      })),
    },
  };
  if (!field.serialNumber) {
    basicProperties.submitRequired = {type: 'boolean', title: t('app.designer.required', '提交时必填')};
  }
  if (showDefaultConfig) {
    basicProperties.defaultKind = {
      type: 'string',
      title: t('app.designer.defaultMode', '默认值'),
      oneOf: [
        {const: 'NONE', title: t('app.designer.defaultNone', '不设置')},
        {const: 'VALUE', title: t('app.designer.defaultValue', '指定固定值')},
        ...(dynamicOptions.length ? [{const: 'DYNAMIC', title: t('app.designer.defaultDynamic', '动态自动填充')}] : []),
      ],
    };
    if (defaultKind === 'VALUE' || defaultDraft !== undefined) {
      basicProperties.defaultText = {
        type: 'string',
        maxLength: 16384,
        title: t('app.designer.defaultText', '默认内容'),
      };
    }
    if (defaultKind === 'DYNAMIC' && dynamicOptions.length) {
      basicProperties.dynamicDefault = {
        type: 'string',
        title: t('app.designer.dynamicDefault', '动态来源'),
        oneOf: dynamicOptions.map((item) => ({const: item, title: dynamicLabels[item] ?? item})),
      };
    }
  }
  if (!isReference && !field.serialNumber && field.type !== 'JSON') {
    basicProperties.choices = {
      type: 'array',
      title: t('app.designer.choices', '下拉选项（可选）'),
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
  }

  const advancedProperties: Record<string, RJSFSchema> = {};
  const advancedData: Record<string, unknown> = {};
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
    advancedData.length = field.length ?? 255;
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
    advancedData.precision = field.precision ?? 18;
    advancedData.scale = field.scale ?? 2;
  }
  if (persistentField(field) && !field.serialNumber) {
    advancedProperties.storageRequired = {
      type: 'boolean',
      title: t('app.designer.storageRequiredFriendly', '草稿也必须非空'),
      description: t('app.designer.storageRequiredHint', '开启后保存草稿时也不可为空，普通字段需同时设置固定默认值。'),
    };
    advancedData.storageRequired = field.storageRequired;
  }
  if (!field.serialNumber && textField(field.type)) {
    advancedProperties.validation = validationProperties(t, field.length ?? undefined);
    advancedData.validation = field.validation ?? {};
  }

  const hasAdvanced = hasActiveAdvancedSettings({label: null, description: null}, field);

  return (
    <div className="sp-form-designer-properties" data-detail-inspector={`${detailId}:${fieldId}`}>
      <div className="sp-form-inspector-header">
        <div className="sp-form-inspector-breadcrumb">
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'back',
                sort: 0,
                size: 'small',
                type: 'text',
                icon: 'ArrowLeftOutlined',
                text: detail.label,
              },
            ]}
            onButtonEvents={{back: onBackToDetail}}
          />
          <span className="sp-form-inspector-sep">/</span>
          <span className="sp-form-inspector-title-text" title={field.label}>
            {field.label}
          </span>
        </div>
        <div className="sp-form-inspector-tags">
          <Tag color="blue">{t('app.designer.detailColumnBadge', '明细列')}</Tag>
          {field.calculation ? <Tag color="purple">{t('app.calculation.calculated', '公式计算')}</Tag> : null}
          {relation?.target ? <Tag color="cyan">{t('app.relation.field', '关联记录')}</Tag> : null}
        </div>
      </div>

      {inlineError ? <Alert type="error" showIcon title={inlineError} style={{marginBottom: 12}} /> : null}

      <div className="sp-form-inspector-section">
        <div className="sp-form-inspector-section-title">{t('app.designer.sectionBasic', '常用设置')}</div>
        <SForm
          formContext={designerFormContext}
          key={`detail-basic:${detailId}:${fieldId}:${field.type}`}
          idPrefix="detail_property"
          hideSubmit
          disabled={disabled}
          schema={{type: 'object', required: ['labelLocalization', 'type'], properties: basicProperties}}
          formData={{
            labelLocalization: localizedDraft(field.label, field.labelLocalization, locale),
            type: field.type,
            submitRequired: field.submitRequired,
            defaultKind: defaultDraft !== undefined ? 'VALUE' : defaultKind,
            defaultText: defaultDraft ?? field.defaultValue?.value ?? '',
            dynamicDefault: field.dynamicDefault ?? dynamicOptions[0],
            choices: field.choices.map((choice) => ({
              ...choice,
              labelLocalization: localizedDraft(choice.label, choice.labelLocalization, locale),
            })),
          }}
          onChange={({formData}, changedField) => {
            if (disabled || !formData || !changedField) return;
            const values = formData as Record<string, unknown>;
            if (values.type && values.type !== field.type) {
              const nextEdit = changeFieldType(fieldEdit(field), values.type as FormFieldType);
              applyEditCommand(nextEdit);
              return;
            }
            if (
              changedField.includes('defaultKind') ||
              changedField.includes('defaultText') ||
              changedField.includes('dynamicDefault')
            ) {
              const kind = String(values.defaultKind ?? 'NONE');
              if (kind === 'NONE') {
                setDefaultDraft(undefined);
                applyEditCommand({
                  ...fieldEdit(field),
                  defaultMode: 'NONE',
                  defaultText: '',
                  dynamicDefault: undefined,
                });
              } else if (kind === 'DYNAMIC') {
                setDefaultDraft(undefined);
                const chosen = (values.dynamicDefault as FormDynamicDefault | undefined) ?? dynamicOptions[0];
                if (chosen) {
                  applyEditCommand({
                    ...fieldEdit(field),
                    defaultMode: 'DYNAMIC',
                    defaultText: '',
                    dynamicDefault: chosen,
                  });
                }
              } else {
                const rawText = String(values.defaultText ?? '');
                setDefaultDraft(rawText);
                if (rawText.trim()) {
                  applyEditCommand({
                    ...fieldEdit(field),
                    defaultMode: 'VALUE',
                    defaultText: rawText,
                    dynamicDefault: undefined,
                  });
                }
              }
              return;
            }
            commitFieldMutate((next) => {
              const nextLoc = changedLocalizedDraft(
                next.label,
                next.labelLocalization,
                values.labelLocalization as LocalizedText | undefined,
                locale,
              );
              if (nextLoc) {
                next.labelLocalization = nextLoc;
                next.label = nextLoc.defaultValue;
              }
              next.submitRequired = Boolean(values.submitRequired);
              if (basicProperties.choices && Array.isArray(values.choices)) {
                next.choices = values.choices.map(
                  (choice: {value: string; labelLocalization?: LocalizedText}, index: number) => {
                    const prev = next.choices[index];
                    const loc = changedLocalizedDraft(
                      prev?.label ?? '',
                      prev?.labelLocalization,
                      choice.labelLocalization,
                      locale,
                    );
                    return {
                      value: choice.value,
                      label: loc?.defaultValue ?? prev?.label ?? '',
                      ...(loc ? {labelLocalization: loc} : {}),
                    };
                  },
                );
              }
            });
          }}
        />
      </div>

      {!field.serialNumber && !field.calculation && accessModes.length > 1 ? (
        <div className="sp-form-inspector-section">
          <div className="sp-form-inspector-section-title">{t('app.designer.sectionAccess', '填写与锁定规则')}</div>
          <SForm
            formContext={designerFormContext}
            key={`detail-access:${detailId}:${fieldId}`}
            idPrefix="detail_access"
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
              commitFieldMutate((next) => {
                applyFieldAccessMode(undefined, next, formData.accessMode as FieldAccessMode, writePolicies);
              });
            }}
          />
        </div>
      ) : null}

      {field.calculation || canConfigureRelation ? (
        <div className="sp-form-inspector-card">
          <div className="sp-form-inspector-card-actions">
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                ...(field.calculation
                  ? [
                      {
                        key: 'formula',
                        sort: 0,
                        size: 'small' as const,
                        icon: 'CalculatorOutlined',
                        text: t('app.calculation.edit', '编辑计算公式'),
                        disabled,
                      },
                    ]
                  : []),
                ...(canConfigureRelation
                  ? [
                      {
                        key: 'relation',
                        sort: 1,
                        size: 'small' as const,
                        icon: 'LinkOutlined',
                        text: relation?.target
                          ? t('app.relation.editExisting', '修改关联与带出')
                          : t('app.relation.configure', '配置关联记录'),
                        disabled,
                      },
                    ]
                  : []),
              ]}
              onButtonEvents={{
                formula: () => setFormulaMode('calculated'),
                relation: () => setRelationOpen(true),
              }}
            />
          </div>
        </div>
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
                {Object.keys(advancedProperties).length > 0 ? (
                  <SForm
                    formContext={designerFormContext}
                    key={`detail-adv:${detailId}:${fieldId}:${field.type}`}
                    idPrefix="detail_advanced"
                    hideSubmit
                    disabled={disabled}
                    schema={{type: 'object', properties: advancedProperties}}
                    formData={advancedData}
                    onChange={({formData}, changedField) => {
                      if (disabled || !formData || !changedField) return;
                      const values = formData as Record<string, unknown>;
                      if (
                        advancedProperties.calculationMode &&
                        values.calculationMode !== advancedData.calculationMode
                      ) {
                        setFormulaMode(values.calculationMode === 'calculated' ? 'calculated' : 'stored');
                        return;
                      }
                      commitFieldMutate((next) => {
                        if (advancedProperties.length) next.length = Number(values.length ?? 255);
                        if (next.type === 'DECIMAL') {
                          next.precision = Number(values.precision ?? 18);
                          next.scale = Number(values.scale ?? 0);
                        }
                        if (advancedProperties.storageRequired) next.storageRequired = Boolean(values.storageRequired);
                        if (textField(next.type)) {
                          const validation = normalizedValidation(values.validation as typeof next.validation);
                          if (validation) next.validation = validation;
                          else delete next.validation;
                        }
                      });
                    }}
                  />
                ) : null}
                {field.storageCode ? (
                  <div className="sp-form-storage-code-row">
                    <Typography.Text type="secondary">{t('app.designer.storageCode', '字段编码')}</Typography.Text>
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

      {formulaMode ? (
        <FieldDefinitionDialog
          key={`${detailId}:${fieldId}:${formulaMode}`}
          field={field}
          scope={detailId}
          modelScope="detail"
          mode={formulaMode}
          document={detailDoc}
          components={components}
          writePolicies={writePolicies}
          disabled={disabled}
          onDocumentChange={commitDetailDoc}
          onClose={() => setFormulaMode(undefined)}
        />
      ) : null}

      {relationOpen && canConfigureRelation ? (
        <RelationEditor
          document={document}
          source={{detailId, fieldId}}
          disabled={disabled}
          onChange={onChange}
          onClose={() => setRelationOpen(false)}
        />
      ) : null}
    </div>
  );
}
