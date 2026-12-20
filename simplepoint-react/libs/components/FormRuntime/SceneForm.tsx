import {ReferenceMappingContext} from './referenceMapping/Context';
import {useMappingEditor} from './referenceMapping/useMappingEditor';
import {
  mappingDisplay,
  mappingIntent,
  mappingValueLabels,
  reconcileMappings,
  type MappingDraft,
} from './referenceMapping/model';
import {requiredValueIssues} from './requiredValues';
import {useCalculationPreview} from './useCalculationPreview';
import {useLiveReferenceValues} from './useLiveReferenceValues';
import {useAutoSelectReferences} from './useAutoSelectReferences';
import {calculationInputs, type CalculationPreviewLoader} from './calculationPreview';
import {formRuntimeFields, formRuntimeWidgets} from '../FormComponents/runtimeFields';
import {detailFormValues} from '../FormComponents/Detail/payload';
import {Alert} from 'antd';
import {useCallback, useEffect, useMemo, useRef, useState, type MutableRefObject, type Ref} from 'react';
import {flushSync} from 'react-dom';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import SForm from '../SForm/Lazy';
import type {SFormHandle} from '../SForm';
import TableActions from '../Table/Actions';
import type {ApplicationFormDocument} from './contracts.ts';
import type {RecordState} from './recordTableModel.ts';
import type {FormComponentRegistry} from './componentRegistry.ts';
import {runtimeFormModel, type RuntimeFormAction} from './model.ts';
import {mergeSceneValues, sceneValues, type FormValues} from './sceneState.ts';
import SceneLayout from './SceneLayout';
import {aggregateIssues, deriveFormTotals} from './aggregateValidation.ts';
import {ReferenceInputContext} from '../FormComponents/Reference/inputs';
import {referenceIdentity} from '../FormComponents/Reference/display';
import {InvoiceSiblingUpdateContext} from '../FormComponents/Invoice/siblingContext';

export type SceneFormProps = {
  mappingDraft?: MappingDraft;
  fixedReferenceField?: string;
  onMappingChange?: (values: FormValues, draft: MappingDraft) => void;
  calculationPreview?: CalculationPreviewLoader;
  document: ApplicationFormDocument;
  sceneId: string;
  value: FormValues;
  valueLabels?: Record<string, unknown>;
  disabled?: boolean;
  readOnly?: boolean;
  externalSubmit?: boolean;
  recordState?: RecordState;
  submitting?: boolean;
  formRef?: Ref<SFormHandle>;
  registry?: FormComponentRegistry;
  onChange?: (value: FormValues, options?: {dirty?: boolean}) => void;
  onSubmit?: (value: FormValues) => void;
  onAction?: (action: 'SAVE_DRAFT' | 'SUBMIT', value: FormValues) => void;
  onOpen?: (action: RuntimeFormAction) => void;
  canOpen?: (action: RuntimeFormAction) => boolean;
  onApply?: (value: FormValues) => void;
  onClose?: () => void;
};

const emptyMappings: MappingDraft = [];
const templates = {ObjectFieldTemplate: SceneLayout};

/** One SForm per scene, using shared values for rules and a bounded field projection for edits. */
export default function SceneForm(props: SceneFormProps) {
  const {
    document,
    sceneId,
    value,
    valueLabels,
    disabled = false,
    readOnly = false,
    externalSubmit = false,
    submitting = false,
    registry,
    recordState,
    calculationPreview,
    mappingDraft = emptyMappings,
    onMappingChange,
    formRef,
    onChange,
    onSubmit,
    onAction,
    onApply,
    onClose,
    onOpen,
    canOpen,
  } = props;
  const {t} = useI18n();
  const selected = usePageSelected();
  const localForm = useRef<SFormHandle | null>(null),
    actionLock = useRef(false);
  const latestValueRef = useRef(value);
  latestValueRef.current = value;
  const [intent, setIntent] = useState<'save' | 'submit' | 'apply'>();
  const [validationAction, setValidationAction] = useState<'save' | 'submit' | 'apply'>('save');
  const draftValueLabels = useMemo(() => mappingValueLabels(mappingDraft, value), [mappingDraft, value]);
  const mappingLabelsForEditor = useMemo(() => {
    const merged: Record<string, unknown> = {...(valueLabels ?? {})};
    for (const entry of reconcileMappings(mappingDraft, value)) {
      if (entry.location.detailId) continue;
      for (const fieldId of Object.keys(entry.snapshots)) delete merged[fieldId];
      for (const item of entry.defaults) delete merged[item.fieldId];
    }
    return {...merged, ...draftValueLabels};
  }, [valueLabels, mappingDraft, value, draftValueLabels]);
  const mapping = useMappingEditor({
    document,
    values: value,
    draft: mappingDraft,
    state: recordState,
    valueLabels: mappingLabelsForEditor,
    disabled: readOnly || disabled || submitting || !onMappingChange,
    onChange: (values, draft) => onMappingChange?.(deriveFormTotals(document, values), draft),
  });
  useAutoSelectReferences({
    document,
    values: value,
    recordState,
    enabled: !readOnly && !disabled && !submitting,
    mapping: onMappingChange ? mapping.editor : undefined,
    onSelect: (fieldId, targetId) => {
      const next = deriveFormTotals(document, {...latestValueRef.current, [fieldId]: targetId});
      latestValueRef.current = next;
      onChange?.(next, {dirty: false});
    },
  });
  const confirmation = mappingIntent(mappingDraft, value);
  const fixedField = document.fields.find((field) => field.fieldId === props.fixedReferenceField);
  const fixedMapping = fixedField?.reference?.mappingWritable !== false && fixedField?.reference?.mappings;
  const fixedTarget = fixedField && referenceIdentity(value[fixedField.fieldId]);
  const fixedConfirmationRequired =
    !!fixedTarget &&
    !!fixedMapping &&
    fixedMapping.some((item) => item.mode === 'SERVER_SNAPSHOT') &&
    !confirmation?.confirmations.some((item) => item.relationId === fixedField.reference!.relationId && !item.detailId);
  const calculation = useCalculationPreview(
    document,
    mappingDisplay(value, mappingDraft),
    calculationPreview,
    !readOnly && !disabled && !submitting && !fixedConfirmationRequired,
    confirmation,
  );
  const live = useLiveReferenceValues(document, sceneId, calculation.values);
  const displayValues = calculationPreview ? live.values : mappingDisplay(live.values, mappingDraft);
  const mergedValueLabels = useMemo(() => {
    const merged: Record<string, unknown> = {...mappingLabelsForEditor};
    for (const field of document.fields) {
      if (field.referenceValueMode === 'LIVE') delete merged[field.fieldId];
    }
    return {...merged, ...live.valueLabels};
  }, [document.fields, mappingLabelsForEditor, live.valueLabels]);
  const [validationNotice, setValidationNotice] = useState('');
  const [validationAttempt, setValidationAttempt] = useState(0);
  const validationFeedback = useRef<HTMLDivElement>(null);
  const [errorFields, setErrorFields] = useState<readonly string[]>([]);
  useEffect(() => {
    if (selected && validationNotice) {
      validationFeedback.current?.focus({preventScroll: true});
      validationFeedback.current?.scrollIntoView({block: 'nearest'});
    }
  }, [selected, validationNotice, validationAttempt]);
  const compilation = useMemo(() => {
    try {
      return {
        model: runtimeFormModel(document, sceneId, displayValues, {
          enforceRequired: (!onAction && !onApply) || recordState === 'SUBMITTED' || validationAction === 'submit',
          registry,
          recordState,
          readOnly,
          valueLabels: mergedValueLabels,
        }),
      };
    } catch (error) {
      return {error};
    }
  }, [
    document,
    sceneId,
    displayValues,
    onAction,
    onApply,
    validationAction,
    registry,
    recordState,
    readOnly,
    mergedValueLabels,
  ]);
  const updateSiblingFields = useCallback(
    (patch: Record<string, unknown>) => {
      if (!selected || disabled || readOnly || submitting || actionLock.current) return;
      const next = deriveFormTotals(document, {...latestValueRef.current, ...patch});
      latestValueRef.current = next;
      onChange?.(next, {dirty: true});
    },
    [selected, disabled, readOnly, submitting, document, onChange],
  );
  const updateFieldAndSiblings = useCallback(
    (fieldId: string, fieldValue: unknown, siblingPatch: Record<string, unknown>) => {
      if (!selected || disabled || readOnly || submitting || actionLock.current) return;
      const next = deriveFormTotals(document, {
        ...latestValueRef.current,
        [fieldId]: fieldValue,
        ...siblingPatch,
      });
      latestValueRef.current = next;
      onChange?.(next, {dirty: true});
    },
    [selected, disabled, readOnly, submitting, document, onChange],
  );
  const appendDetailRows = useCallback(
    (detailId: string, rowsToAppend: Array<Record<string, unknown>>) => {
      if (!selected || disabled || readOnly || submitting || actionLock.current) return 0;
      const detailDef = document.details?.find((item) => item.detailId === detailId);
      if (!detailDef || rowsToAppend.length === 0) return 0;
      const existingRaw = latestValueRef.current[detailId];
      const existingRows = Array.isArray(existingRaw) ? [...existingRaw] : [];
      const remainingCapacity = Math.max(0, 40 - existingRows.length);
      if (remainingCapacity <= 0) return 0;
      const validFieldIds = new Set(detailDef.fields.map((field) => field.fieldId));
      const added = rowsToAppend.slice(0, remainingCapacity).map((rowValues) => {
        const filteredValues: Record<string, unknown> = {};
        for (const [key, val] of Object.entries(rowValues)) {
          if (validFieldIds.has(key) && val !== undefined && val !== null && val !== '') {
            filteredValues[key] = val;
          }
        }
        return {clientId: crypto.randomUUID(), values: filteredValues};
      });
      if (added.length === 0) return 0;
      const next = deriveFormTotals(document, {
        ...latestValueRef.current,
        [detailId]: [...existingRows, ...added],
      });
      latestValueRef.current = next;
      onChange?.(next, {dirty: true});
      return added.length;
    },
    [selected, disabled, readOnly, submitting, document, onChange],
  );
  const bindForm = useCallback(
    (handle: SFormHandle | null) => {
      localForm.current = handle;
      if (typeof formRef === 'function') formRef(handle);
      else if (formRef) (formRef as MutableRefObject<SFormHandle | null>).current = handle;
    },
    [formRef],
  );
  if (!compilation.model)
    return (
      <Alert
        type="error"
        showIcon
        title={t('app.runtime.unsupported', '表单包含当前版本不支持的组件，请联系设计者检查。')}
      />
    );
  const model = compilation.model;
  // A detail collection is one editable field; strip its preview-only cells before merging that field.
  const mergeInput = (next: FormValues) => mergeSceneValues(value, calculationInputs(document, next), model);
  const clearIntent = () => {
    actionLock.current = false;
    setIntent(undefined);
  };
  const ready = () => selected && !disabled && !readOnly && !submitting && !mapping.editor.busy && !actionLock.current;
  const submitAction = (action: 'save' | 'submit' | 'apply') => {
    if (!ready() || (action !== 'apply' && fixedConfirmationRequired)) return;
    if (!localForm.current) {
      setValidationAttempt((value) => value + 1);
      setValidationNotice(t('app.submission.formNotReady', '表单尚未就绪，请等待附件上传或当前操作完成后重试。'));
      return;
    }
    actionLock.current = true;
    // RJSF derives schema in componentDidUpdate; complete that commit before dispatch.
    flushSync(() => {
      setIntent(action);
      setValidationAction(action);
    });
    if (!localForm.current.submit()) {
      clearIntent();
      setValidationAttempt((value) => value + 1);
      setValidationNotice(t('app.submission.formNotReady', '表单尚未就绪，请等待附件上传或当前操作完成后重试。'));
    }
  };
  const invoke = (action: RuntimeFormAction) => {
    if (readOnly && action.key !== 'close' && !action.key.startsWith('open-')) return;
    if (
      !selected ||
      submitting ||
      actionLock.current ||
      (mapping.editor.busy && action.key !== 'close') ||
      action.hidden ||
      (action.key !== 'close' && (disabled || action.disabled))
    )
      return;
    if (action.key === 'save' || action.key === 'submit' || action.key === 'apply') submitAction(action.key);
    else if (action.key === 'reset') onChange?.(mergeInput({}));
    else if (action.key === 'close') onClose?.();
    else if (canOpen?.(action)) onOpen?.(action);
  };
  const renderActions = (actions: RuntimeFormAction[]) => (
    <TableActions
      selectedKeys={[]}
      selectedRows={[]}
      buttons={actions
        .filter(
          (action) =>
            !action.hidden &&
            (!externalSubmit || !['save', 'submit'].includes(action.key)) &&
            (!readOnly || action.key === 'close' || action.key.startsWith('open-')),
        )
        .map((action, index) => ({
          key: action.id,
          sort: index,
          icon: {
            save: 'SaveOutlined',
            submit: 'SendOutlined',
            apply: 'CheckOutlined',
            close: 'CloseOutlined',
            reset: 'ReloadOutlined',
            'open-dialog': 'ExpandOutlined',
            'open-drawer': 'LayoutOutlined',
          }[action.key],
          text: action.label ?? actionLabel(action.key, t),
          type: action.key === 'submit' || action.key === 'apply' ? ('primary' as const) : ('default' as const),
          disabled:
            !selected ||
            submitting ||
            Boolean(intent) ||
            (mapping.editor.busy && action.key !== 'close') ||
            (action.key !== 'close' && (disabled || action.disabled)) ||
            (action.key.startsWith('open-') && !canOpen?.(action)) ||
            (fixedConfirmationRequired && (action.key === 'save' || action.key === 'submit')),
          argumentMinSize: 0,
          argumentMaxSize: 0,
        }))}
      onButtonEvents={Object.fromEntries(actions.map((action) => [action.id, () => invoke(action)]))}
    />
  );
  const localAction = (key: 'save' | 'apply' | 'close'): RuntimeFormAction => ({
    id: `local-${key}`,
    key,
    hidden: false,
    disabled: false,
  });
  const footer: RuntimeFormAction[] = [];
  if (onApply && !model.actions.some((action) => action.key === 'apply')) footer.push(localAction('apply'));
  if (onClose && !model.actions.some((action) => action.key === 'close')) footer.push(localAction('close'));
  if (onAction && model.sceneType === 'MAIN' && !model.actions.length) footer.push(localAction('save'));
  return (
    <ReferenceMappingContext.Provider value={mapping.editor}>
      {mapping.notice}
      {mapping.dialog}
      {!readOnly &&
        onMappingChange &&
        fixedField &&
        fixedTarget &&
        fixedMapping &&
        fixedMapping.some((item) => item.mode !== 'LIVE') && (
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'reviewFixedReference',
                sort: 0,
                icon: 'CheckOutlined',
                text: t('app.relation.mappingConfirm', '确认关联带出值'),
                disabled: !ready(),
              },
            ]}
            onButtonEvents={{
              reviewFixedReference: () => {
                if (ready()) mapping.editor.change({fieldId: fixedField.fieldId}, fixedTarget);
              },
            }}
          />
        )}
      {validationNotice && (
        <div ref={validationFeedback} tabIndex={-1}>
          <Alert role="alert" showIcon type="error" title={validationNotice} />
        </div>
      )}
      {onAction && recordState !== 'SUBMITTED' && (
        <Alert
          type="info"
          showIcon
          title={t('app.runtime.draftValidationHint', '保存草稿允许暂缺提交必填项；提交时将校验完整数据和明细。')}
        />
      )}

      {calculation.loading && (
        <div role="status" className="sp-form-calculation-status">
          {t('app.calculation.loading', '正在计算…')}
        </div>
      )}
      {calculation.failed && (
        <Alert
          type="warning"
          showIcon
          title={t('app.calculation.previewFailed', '暂时无法计算，请检查输入或稍后重试。保存时将重新计算。')}
        />
      )}
      {live.failed && (
        <Alert
          type="warning"
          showIcon
          title={t('app.relation.liveUnavailable', '暂时无法读取关联展示值，请稍后重试。')}
        />
      )}
      {live.refreshable && (
        <TableActions
          appearance="toolbar"
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'refreshLive',
              sort: 0,
              icon: 'ReloadOutlined',
              iconOnly: true,
              type: 'text',
              text: t('app.relation.refreshLive', '刷新关联展示值'),
              disabled: live.loading || submitting || !selected,
            },
          ]}
          onButtonEvents={{refreshLive: live.refresh}}
        />
      )}
      <InvoiceSiblingUpdateContext.Provider value={{updateSiblingFields, updateFieldAndSiblings, appendDetailRows}}>
        <ReferenceInputContext.Provider value={{fields: displayValues}}>
          <SForm
            customValidate={(data, errors) => {
              if (!readOnly)
                for (const issue of requiredValueIssues(document, model.schema, data ?? {})) {
                  let target: unknown = errors;
                  for (const part of issue.path) {
                    target =
                      target && typeof target === 'object'
                        ? (target as Record<string | number, unknown>)[part]
                        : undefined;
                  }
                  const bucket =
                    target &&
                    typeof target === 'object' &&
                    'addError' in target &&
                    typeof (target as {addError?: unknown}).addError === 'function'
                      ? (target as {addError: (message: string) => void})
                      : errors;
                  bucket.addError(t('app.runtime.requiredValue', '{field}不能为空', {field: issue.label}));
                }
              if (
                !readOnly &&
                ((!onAction && !onApply) || recordState === 'SUBMITTED' || validationAction === 'submit')
              ) {
                for (const issue of aggregateIssues(document, mergeInput(data ?? {}))) {
                  (errors[issue.fieldId] ?? errors).addError(issue.message);
                }
              }
              return errors;
            }}
            fields={formRuntimeFields}
            widgets={formRuntimeWidgets}
            ref={bindForm}
            schema={model.schema}
            uiSchema={model.uiSchema}
            idPrefix={`form_${sceneId}`}
            formData={sceneValues(detailFormValues(document, displayValues), model.fieldIds)}
            disabled={disabled || readOnly || !selected || submitting || mapping.editor.busy}
            submitLoading={submitting}
            hideSubmit={externalSubmit || Boolean(onAction) || Boolean(onApply) || !onSubmit}
            templates={templates}
            formContext={{
              creating: !readOnly && recordState === undefined,
              labelCol: {flex: `${document.presentation?.labelWidth ?? 140}px`},
              wrapperCol: {flex: '1 1 0'},
              descriptionLocation: 'tooltip',
              updateSiblingFields,
              updateFieldAndSiblings,
              appendDetailRows,
              runtimeLayout: {
                layout: model.layout,
                renderAction: (action: RuntimeFormAction) => renderActions([action]),
                errorFields,
              },
            }}
            onChange={(event, id) => {
              if (selected && !disabled && !readOnly && !submitting && !actionLock.current) {
                const next = deriveFormTotals(document, mergeInput(event.formData ?? {}));
                latestValueRef.current = next;
                onChange?.(next, {dirty: id !== undefined});
              }
            }}
            onError={(errors) => {
              setValidationAttempt((value) => value + 1);
              setValidationNotice(t('app.runtime.validationFailed', '请检查标记的字段和明细，修正校验错误后重试。'));
              setErrorFields(errors.map((error) => (error.property ?? '').replace(/^\./, '').split(/[.[]/)[0]));
              clearIntent();
            }}
            onSubmit={(event) => {
              if (
                disabled ||
                readOnly ||
                submitting ||
                !selected ||
                (intent !== 'apply' && fixedConfirmationRequired)
              ) {
                clearIntent();
                return;
              }
              const data = mergeInput(event.formData ?? {});
              if (intent === 'apply') onApply?.(data);
              else if (intent && onAction) onAction(intent === 'submit' ? 'SUBMIT' : 'SAVE_DRAFT', data);
              else onSubmit?.(data);
              setValidationNotice('');
              setErrorFields([]);
              clearIntent();
            }}
          />
        </ReferenceInputContext.Provider>
      </InvoiceSiblingUpdateContext.Provider>
      {footer.length > 0 && <div className="sp-form-runtime-footer">{renderActions(footer)}</div>}
    </ReferenceMappingContext.Provider>
  );
}

function actionLabel(action: RuntimeFormAction['key'], t: ReturnType<typeof useI18n>['t']) {
  switch (action) {
    case 'submit':
      return t('app.runtime.action.submit', '提交');
    case 'reset':
      return t('app.runtime.action.reset', '重置');
    case 'open-dialog':
      return t('app.runtime.action.openDialog', '打开弹窗');
    case 'open-drawer':
      return t('app.runtime.action.openDrawer', '打开抽屉');
    case 'close':
      return t('app.runtime.action.cancel', '取消');
    case 'apply':
      return t('app.runtime.action.apply', '确认');
    default:
      return t('app.runtime.action.saveDraft', '保存草稿');
  }
}
