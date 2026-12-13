import type {RJSFSchema} from '@rjsf/utils';
import type {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {resolveLocalizedText} from '@simplepoint/shared/i18n/localizedText';
import type {ApplicationPage} from '../model';
import {
  choice,
  mappingSchema,
  receiptIdentityTarget,
  type CrossAppTargetOption,
  type RuleField,
  type RuleInputs,
  type RulePage,
} from './executionRuleModel';

type Translation = Pick<ReturnType<typeof useI18n>, 't' | 'locale'>;

/** Describes SForm fields for the selected action and published form context. */
export function executionRuleSchema({
  source, inputs, targets, target, t, locale, step = false, currentAppId, crossAppTargets,
}: Translation & {
  source: RulePage;
  inputs: RuleInputs;
  targets: ApplicationPage[];
  target?: RulePage;
  step?: boolean;
  currentAppId?: string;
  crossAppTargets?: CrossAppTargetOption[];
}): RJSFSchema {
  const label = (field: RuleField) => resolveLocalizedText(field.labelLocalization, locale, undefined, 'TENANT', field.label).text;
  const fieldChoices = (fields: RuleField[]) => fields.map(field => ({value: field.id, label: label(field)}));
  const actionLabels = {NONE: t('app.execution.none', '停用规则'), CREATE_RECEIPT: t('app.execution.createDownstreamDraft', '生成下游单据草稿'),
    REQUEST_EXTERNAL_RESULT: t('app.execution.external', '请求外部服务并等待结果')};
  const actionOptions = source.actions.filter(action => !step || action !== 'NONE').map(value => ({value, label: actionLabels[value]}));
  const properties: Record<string, RJSFSchema> = {action: choice(t('app.execution.action', '审批通过后执行'), actionOptions)};
  const required = ['action'];
  if (inputs.action !== 'NONE') {
    properties.conditional = {type: 'boolean', title: t('app.execution.conditional', '仅在满足以下条件时执行')};
  }
  if (inputs.action === 'REQUEST_EXTERNAL_RESULT') {
    properties.clientId = choice(t('app.integration.client', '外部服务'),
      (source.externalClients ?? []).map(client => ({value: client, label: client})));
    required.push('clientId');
  }
  if (inputs.action === 'CREATE_RECEIPT') {
    const appEntries = new Map<string, string>();
    if (currentAppId) {
      appEntries.set(currentAppId, t('app.execution.currentApplication', '当前应用'));
    }
    for (const option of crossAppTargets ?? []) {
      const appLabel = resolveLocalizedText(
        option.applicationNameLocalization, locale, undefined, 'TENANT', option.applicationName,
      ).text;
      if (option.applicationId === currentAppId) {
        appEntries.set(option.applicationId, `${appLabel} (${t('app.execution.currentAppTag', '本应用')})`);
      } else if (!appEntries.has(option.applicationId)) {
        appEntries.set(option.applicationId, appLabel);
      }
    }
    if (appEntries.size > 1 || (inputs.targetApplicationId && inputs.targetApplicationId !== currentAppId)) {
      properties.targetApplicationId = choice(
        t('app.execution.targetApplication', '目标应用'),
        Array.from(appEntries.entries()).map(([value, appLabel]) => ({value, label: appLabel})),
      );
    }
    const effectiveAppId = inputs.targetApplicationId || currentAppId;
    const pageOptions = effectiveAppId && currentAppId && effectiveAppId !== currentAppId
      ? (crossAppTargets ?? [])
        .filter(item => item.applicationId === effectiveAppId)
        .map(item => ({
          value: item.pageId,
          label: resolveLocalizedText(item.pageNameLocalization, locale, undefined, 'TENANT', item.pageName).text,
        }))
      : targets.map(page => ({
        value: page.id,
        label: resolveLocalizedText(page.nameLocalization, locale, undefined, 'TENANT', page.name).text,
      }));
    properties.targetPageId = choice(t('app.execution.targetPage', '目标表单页面'), pageOptions);
    required.push('targetPageId');
    if (target) {
      const unmapped = t('app.execution.unmapped', '不映射');
      const left = source.details.find(detail => detail.id === inputs.sourceDetailId);
      const right = target.details.find(detail => detail.id === inputs.targetDetailId);
      const details = (page: RulePage) => page.details.map(detail => ({value: detail.id,
        label: resolveLocalizedText(detail.labelLocalization, locale, undefined, 'TENANT', detail.label).text}));
      const sourceFields = [...source.fields, ...(source.references ?? [])];
      const targetFields = [...target.fields, ...(target.references ?? [])];
      const sourceIdentityTargets = [
        ...target.fields.filter(receiptIdentityTarget),
        ...(target.references ?? []).filter(field => field.writable
          && field.referenceTargetFormId?.endsWith(`:${source.formId}`)),
      ];
      properties.targetState = choice(t('app.execution.targetState', '目标单据初始状态'), [
        {value: 'DRAFT', label: t('app.execution.stateDraft', '草稿（待进一步编辑提交）')},
        {value: 'SUBMITTED', label: t('app.execution.stateSubmitted', '已提交（直接生效）')},
      ]);
      properties.sourceRecordField = choice(t('app.execution.sourceRecord', '目标主表的来源记录字段（可选）'),
        [{value: '', label: unmapped}, ...fieldChoices(sourceIdentityTargets)]);
      properties.fields = mappingSchema(t('app.execution.fields', '主表字段映射'), sourceFields,
        targetFields, inputs.sourceRecordField, label, unmapped, inputs.fields);
      if (inputs.copyDetails || source.details.length && target.details.length) {
        properties.copyDetails = {type: 'boolean', title: t('app.execution.copyDetails', '复制来源明细行')};
      }
      if (inputs.copyDetails) {
        properties.sourceDetailId = choice(t('app.execution.sourceDetail', '来源明细'), details(source));
        properties.targetDetailId = choice(t('app.execution.targetDetail', '目标明细'), details(target));
        required.push('sourceDetailId', 'targetDetailId');
      }
      if (inputs.copyDetails && left && right) {
        properties.sourceRowField = choice(t('app.execution.sourceRow', '目标明细的来源行字段'),
          fieldChoices(right.fields.filter(receiptIdentityTarget)));
        properties.detailFields = mappingSchema(t('app.execution.detailFields', '明细字段映射'),
          left.fields, right.fields, inputs.sourceRowField, label, unmapped, inputs.detailFields);
        required.push('sourceRowField');
      }
    }
  }
  return {type: 'object', properties, required};
}
