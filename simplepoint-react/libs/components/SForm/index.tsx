import {localizeSchemaTitles} from '@simplepoint/shared/i18n/localizedSchema';
import {validateBusinessPatterns} from '../../shared/validation/businessPattern';
import {Form, Templates} from '@rjsf/antd';
import {FormProps} from '@rjsf/core';
import type RjsfForm from '@rjsf/core';
import {Button, Spin} from 'antd';
import './index.css';
import validator from '@rjsf/validator-ajv8';
import {RJSFValidationError, SubmitButtonProps} from '@rjsf/utils';
import {
  forwardRef,
  lazy,
  memo,
  Suspense,
  useCallback,
  useEffect,
  useImperativeHandle,
  useMemo,
  useRef,
  useState,
  type ComponentType,
} from 'react';
import type {FieldProps, WidgetProps} from '@rjsf/utils';
import type {
  BaseInputTemplateProps,
  FieldTemplateProps,
  FormValidation,
  RegistryWidgetsType,
  UiSchema,
} from '@rjsf/utils';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {RegionalDateWidget, RegionalDateTimeWidget} from './widgets/RegionalTemporalWidgets';
import {isNumericSchema, numericInputSchema, numericFormValue} from './numericValue';
import {guardFormSubmit} from './submitCapture';
import {validateDecimalFields} from './decimalValue';
import {jsonFieldIssue} from './jsonValue';
import {beginPreparation} from './preparation';
import {flushSync} from 'react-dom';
import {commitFormInput} from './inputCommit';
import {submitButtonState} from './submitButton';
import {localizeValidationErrors} from '../../shared/validation/messages';
import {displayOnlyProjection} from './displayOnly';
import DisplayValue from './fields/DisplayValue';
import SelectWidget from './widgets/SelectWidget';
const LazyLocalizedTextField = lazy(() => import('./fields/LocalizedTextField'));
const LocalizedTextField = (props: FieldProps) => (
  <Suspense fallback={<Spin size="small" />}>
    <LazyLocalizedTextField {...props} />
  </Suspense>
);
import {schemaUi, mergeUiSchema} from './schemaUi';

// Keep optional widget dependencies out of forms which do not use them.
const lazyWidget = (load: () => Promise<{default: ComponentType<WidgetProps>}>) => {
  const Widget = lazy(load);
  return (props: WidgetProps) => (
    <Suspense fallback={<Spin size="small" />}>
      <Widget {...props} />
    </Suspense>
  );
};

const IconPicker = lazyWidget(() => import('./widgets/IconPicker'));
const OrgTreeMultiSelect = lazyWidget(() => import('./widgets/OrgTreeMultiSelect'));
const OrganizationSelect = lazyWidget(() => import('./widgets/OrganizationSelectWidget'));
const RemoteSelect = lazyWidget(() => import('./widgets/RemoteSelect'));
const EntitySelectWidget = lazyWidget(() => import('./widgets/EntitySelectWidget'));
const FormAttachmentsWidget = lazyWidget(() => import('./widgets/FormAttachmentsWidget'));
const FormReferenceWidget = lazyWidget(() => import('./widgets/FormReferenceWidget'));
const OssFileWidget = lazyWidget(() => import('./widgets/OssFileWidget'));
const OssImageWidget = lazyWidget(() => import('./widgets/OssImageWidget'));
const PermissionExpression = lazyWidget(() => import('./widgets/PermissionExpression'));
const UserPicker = lazyWidget(() => import('./widgets/UserPicker'));
const TenantDirectory = lazyWidget(() => import('./widgets/TenantDirectoryWidget'));
const UserSelect = lazyWidget(() =>
  import('./widgets/DomainSelectWidget').then((module) => ({default: module.UserSelectWidget})),
);
const RoleSelect = lazyWidget(() =>
  import('./widgets/DomainSelectWidget').then((module) => ({default: module.RoleSelectWidget})),
);
const TenantSelect = lazyWidget(() =>
  import('./widgets/DomainSelectWidget').then((module) => ({default: module.TenantSelectWidget})),
);
const Switch = lazyWidget(() => import('./widgets/StandardInputs').then((module) => ({default: module.SwitchInput})));
const Rating = lazyWidget(() => import('./widgets/StandardInputs').then((module) => ({default: module.RatingInput})));
const Time = lazyWidget(() => import('./widgets/StandardInputs').then((module) => ({default: module.TimeInput})));
const Cascader = lazyWidget(() =>
  import('./widgets/StandardInputs').then((module) => ({default: module.CascaderInput})),
);
const Transfer = lazyWidget(() =>
  import('./widgets/StandardInputs').then((module) => ({default: module.TransferInput})),
);
const Decimal = lazyWidget(() => import('./widgets/DecimalWidget'));
const ScheduleRule = lazyWidget(() => import('../FormComponents/ScheduleRule/Widget'));
const Location = lazyWidget(() => import('../FormComponents/Location/Widget'));
const Phone = lazyWidget(() => import('./widgets/PhoneInputWidget'));
const Invoice = lazyWidget(() => import('../FormComponents/Invoice/Widget'));
const RemotePlugin = lazyWidget(() => import('../FormComponents/RemotePlugin/Widget'));

type SFormProps = Omit<FormProps, 'validator'> & {
  i18nNamespaces?: string[];
  hideSubmit?: boolean;
  submitLoading?: boolean;
  submitDisabled?: boolean;
  /** Legacy alias for customValidate supported for backward compatibility. */
  validate?: FormProps['customValidate'];
  /** Synchronous intent guard before engine validation; return false to refuse this attempt. */
  onBeforeSubmit?: () => boolean | void;
};

const isRecord = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

/** Dispatches platform validation; false means the form is not ready, not a validation failure. */
export type SFormHandle = {submit: () => boolean};

// 自定义提交按钮
const CustomSubmitButton = (props: SubmitButtonProps) => {
  const {t} = useI18n();
  const state = submitButtonState(props.uiSchema, props.registry.formContext, t('form.submit', '提交'));
  if (state.hidden) return null;
  return (
    <Button type="primary" htmlType="submit" loading={state.loading} disabled={state.disabled}>
      {state.text}
    </Button>
  );
};

const AntdBaseInput = Templates.BaseInputTemplate!;
const ValidatedBaseInput = (props: BaseInputTemplateProps) => (
  <AntdBaseInput
    {...props}
    schema={numericInputSchema(props.schema)}
    onChange={
      isNumericSchema(props.schema)
        ? (value: unknown) => props.onChange(numericFormValue(props.schema, value))
        : props.onChange
    }
  />
);
const DefaultFieldTemplate = Templates.FieldTemplate!;
const formTemplates = {
  BaseInputTemplate: ValidatedBaseInput,
  // RJSF assumes custom fields own their labels. DisplayValue uses the platform field layout.
  FieldTemplate: (props: FieldTemplateProps) => (
    <DefaultFieldTemplate
      {...props}
      displayLabel={
        props.uiSchema?.['ui:label'] === false
          ? false
          : props.schema['x-display-only'] === true || props.schema['x-localized']
            ? true
            : props.displayLabel
      }
    />
  ),
  ButtonTemplates: {
    SubmitButton: CustomSubmitButton,
  },
};
// Expected input validation is rendered inline; do not log submitted user data as console warnings.
const defaultValidationError = (_errors: RJSFValidationError[]) => {};

const defaultWidgets = {
  Switch,
  Rating,
  Time,
  Cascader,
  Transfer,
  SelectWidget,
  DateWidget: RegionalDateWidget,
  DateTimeWidget: RegionalDateTimeWidget,
  Phone,
  IconPicker,
  PermissionExpression,
  OrgTreeMultiSelect,
  OrganizationSelect,
  RemoteSelect,
  EntitySelect: EntitySelectWidget,
  FormReference: FormReferenceWidget,
  UserPicker,
  TenantDirectory,
  UserSelect,
  RoleSelect,
  TenantSelect,
  Decimal,
  ScheduleRule,
  Location,
  Invoice,
  RemotePlugin,
  OssFile: OssFileWidget,
  FormAttachments: FormAttachmentsWidget,
  OssImage: OssImageWidget,
} as const;

// 抽离 textarea 的 autosize 常量，避免重复创建对象

const SForm = forwardRef<SFormHandle, SFormProps>(function SForm(props, ref) {
  const formRef = useRef<RjsfForm>(null);
  const {t, locale, ensure} = useI18n();
  const lastFailures = useRef<RJSFValidationError[]>([]);
  const lastTranslator = useRef(t);
  const {
    schema: sourceSchema,
    uiSchema: sourceUiSchema,
    validate,
    customValidate,
    transformErrors: customTransformErrors,
    hideSubmit,
    submitLoading,
    submitDisabled,
    onBeforeSubmit,
    i18nNamespaces,
    ...rest
  } = props;
  const {schema, uiSchema} = useMemo(
    () => displayOnlyProjection(localizeSchemaTitles(sourceSchema, locale), sourceUiSchema),
    [sourceSchema, sourceUiSchema, locale],
  );
  useEffect(() => {
    void ensure(['common', ...(i18nNamespaces ?? [])]);
  }, [ensure, locale, i18nNamespaces]);
  useEffect(() => {
    const changed = lastTranslator.current !== t;
    lastTranslator.current = t;
    // Revalidate only previously diagnosed input, without submitting or resetting a draft.
    if (changed && lastFailures.current.length && !submitLoading && !rest.disabled) formRef.current?.validateForm();
  }, [t, submitLoading, rest.disabled]);
  const preparations = useRef(new Set<symbol>()),
    mounted = useRef(true);
  const [preparing, setPreparing] = useState(false);
  const available = useRef(false);
  available.current = !submitLoading && !submitDisabled && !rest.disabled;
  useImperativeHandle(
    ref,
    () => ({
      submit: () => {
        if (!formRef.current || !mounted.current || !available.current || preparations.current.size) return false;
        formRef.current.submit();
        return true;
      },
    }),
    [],
  );
  const inputWritable = useRef(false);
  inputWritable.current = !rest.disabled && !rest.readonly;
  // Opt-in for CodeMirror-like native callbacks; ordinary React widgets keep
  // their normal batching. A clean form's disabled save button must not block edits.
  const commitInput = useCallback(
    (update: () => void) => commitFormInput(update, mounted.current && inputWritable.current, flushSync),
    [],
  );
  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
      preparations.current.clear();
    };
  }, []);
  const prepare = useCallback(
    () =>
      beginPreparation(preparations.current, mounted.current && available.current, (busy) => {
        if (mounted.current) setPreparing(busy);
      }),
    [],
  );

  const autoUiSchema = useMemo(() => schemaUi(schema), [schema]);

  // 若未显式设置 icon 的 widget，则默认启用 IconPicker
  const withIconPicker = useMemo<UiSchema>(() => {
    const result: UiSchema = {...autoUiSchema};
    const schemaProperties = isRecord(schema.properties) ? schema.properties : undefined;
    const iconExists = !!(schemaProperties?.icon || (schema as Record<string, unknown>).icon);
    if (iconExists) {
      if (!uiSchema?.icon && !result.icon) {
        result.icon = {'ui:widget': 'IconPicker'};
      }
    }
    return result;
  }, [schema, autoUiSchema, uiSchema]);

  const mergedUiSchema = useMemo<UiSchema>(() => mergeUiSchema(withIconPicker, uiSchema), [withIconPicker, uiSchema]);

  // 需要进行 JSON 校验的字段集合（通过 x-ui.format === 'json' 标记）
  const jsonKeys = useMemo(() => {
    const keys: string[] = [];
    if (isRecord(schema.properties)) {
      for (const [k, prop] of Object.entries(schema.properties)) {
        if (!isRecord(prop)) continue;
        const xui = isRecord(prop['x-ui']) ? prop['x-ui'] : undefined;
        const fmt = xui?.format;
        const access = prop['x-field-access'];
        if (fmt === 'json' && !prop.readOnly && (!access || access === 'EDITABLE')) keys.push(k);
      }
    }
    return keys;
  }, [schema]);

  const mergedValidate = (formData: unknown, errors: FormValidation<unknown>, validationUiSchema?: UiSchema) => {
    validateBusinessPatterns(schema, formData, errors, t('form.validation.pattern', '填写内容不符合格式要求'));
    validateDecimalFields(schema, formData, errors, (issue, rule) =>
      issue === 'scale'
        ? t('form.decimal.scale', '最多支持 {scale} 位小数', {scale: rule.scale})
        : issue === 'minimum'
          ? t('form.decimal.minimum', '数值必须{comparison} {minimum}', {
              comparison: rule.exclusiveMinimum
                ? t('form.decimal.greater', '大于')
                : t('form.decimal.atLeast', '大于等于'),
              minimum: rule.minimum,
            })
          : issue === 'maximum'
            ? t('form.decimal.maximum', '数值必须{comparison} {maximum}', {
                comparison: rule.exclusiveMaximum
                  ? t('form.decimal.less', '小于')
                  : t('form.decimal.atMost', '小于等于'),
                maximum: rule.maximum,
              })
            : t('form.decimal.invalid', '请填写有效的十进制数值'),
    );
    // 内部 JSON 字段校验
    const formRecord = isRecord(formData) ? formData : undefined;
    const schemaProperties = isRecord(schema.properties) ? schema.properties : undefined;
    const errorRecord = errors as unknown as Record<string, {addError?: (message: string) => void} | undefined>;
    jsonKeys.forEach((k) => {
      const v = formRecord?.[k];
      const fieldSchema = schemaProperties?.[k];
      const isJsonValue = isRecord(fieldSchema) && Boolean(fieldSchema['x-json-value']);
      const issue = jsonFieldIssue(v, isJsonValue, Array.isArray(schema.required) && schema.required.includes(k));
      if (issue)
        errorRecord[k]?.addError?.(
          issue === 'required' ? t('form.required', '这是必填项') : t('form.jsonInvalid', 'JSON格式不正确'),
        );
    });
    // 外部自定义校验
    const validated =
      typeof validate === 'function' ? (validate(formData, errors, validationUiSchema) ?? errors) : errors;
    return typeof customValidate === 'function'
      ? (customValidate(formData, validated, validationUiSchema) ?? validated)
      : validated;
  };

  const transformErrors = (errors: RJSFValidationError[], errorUiSchema?: UiSchema) => {
    const localized = localizeValidationErrors(errors, t, schema);
    return typeof customTransformErrors === 'function' ? customTransformErrors(localized, errorUiSchema) : localized;
  };
  const resolvedTemplates = useMemo(
    () => (hideSubmit ? {...formTemplates, ButtonTemplates: {SubmitButton: () => null}} : formTemplates),
    [hideSubmit],
  );
  const resolvedWidgets = useMemo<RegistryWidgetsType>(() => ({...defaultWidgets, ...props.widgets}), [props.widgets]);
  const mergedTemplates = useMemo(
    () => ({
      ...resolvedTemplates,
      ...props.templates,
      ButtonTemplates: {...props.templates?.ButtonTemplates, ...resolvedTemplates.ButtonTemplates},
    }),
    [props.templates, resolvedTemplates],
  );
  const form = (
    <Form
      {...rest}
      className={['rjsf', rest.className].filter(Boolean).join(' ')}
      ref={formRef}
      schema={schema}
      uiSchema={mergedUiSchema}
      formContext={{
        ...(rest.formContext || {}),
        formData: rest.formData,
        submitLoading,
        submitDisabled: submitDisabled || preparing,
        beginPreparation: prepare,
        commitInput,
      }}
      validator={validator}
      // Dialog submission and non-native widgets must use the same schema/custom validation.
      noHtml5Validate={rest.noHtml5Validate ?? true}
      onError={(errors) => {
        lastFailures.current = errors;
        (rest.onError ?? defaultValidationError)(errors);
      }}
      onSubmit={(event, nativeEvent) => {
        lastFailures.current = [];
        rest.onSubmit?.(event, nativeEvent);
      }}
      customValidate={mergedValidate}
      showErrorList={false}
      transformErrors={transformErrors}
      templates={mergedTemplates}
      fields={{...rest.fields, DisplayValue, LocalizedText: LocalizedTextField}}
      widgets={resolvedWidgets}
    />
  );
  // RJSF does not forward DOM capture handlers. This transparent event boundary
  // leaves the actual engine/form/widgets intact and does not introduce a provider.
  return (
    <div
      style={{display: 'contents'}}
      onSubmitCapture={(event) => {
        guardFormSubmit(
          event,
          formRef.current?.formElement.current,
          available.current && preparations.current.size === 0,
          onBeforeSubmit ?? (() => true),
        );
      }}
    >
      {form}
    </div>
  );
});

export default memo(SForm);
