import type {RJSFSchema} from '@rjsf/utils';
import SForm from '../../SForm/Lazy';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import type {DesignerPropertyEditorProps} from '../../FormDesigner/extensions';
import {designerFormContext} from '../../FormDesigner/presentation';
import type {FormValue} from '../../FormRuntime/contracts';
import {SCHEDULE_RULE_COMPONENT, TIME_ZONE_OPTIONS} from './model';

/** Declarative designer property editor for field.schedule-rule@1. */
export default function ScheduleRuleProperties({node, document, disabled, onChange, onDocumentChange}: DesignerPropertyEditorProps) {
  const {t} = useI18n();
  if (node.componentType !== SCHEDULE_RULE_COMPONENT) return null;

  const allowedModes = node.properties.allowedModes?.value || 'ONCE,CRON,INTERVAL';
  const defaultTimeZone = node.properties.defaultTimeZone?.value || 'Asia/Shanghai';
  const allowHolidayPolicy = node.properties.allowHolidayPolicy?.value !== 'false';

  const schema: RJSFSchema = {
    type: 'object',
    properties: {
      allowedModes: {
        type: 'string',
        title: t('app.designer.scheduleRule.allowedModes', '允许的调度模式'),
        oneOf: [
          {const: 'ONCE,CRON,INTERVAL', title: t('app.designer.scheduleRule.modesAll', '全部模式（单次 / 周期 / 固定间隔）')},
          {const: 'ONCE', title: t('app.designer.scheduleRule.modesOnce', '仅单次触发（适用于到期回收/定时提醒）')},
          {const: 'CRON,INTERVAL', title: t('app.designer.scheduleRule.modesRecurring', '仅周期重复（Cron / 固定间隔）')},
          {const: 'ONCE,CRON', title: t('app.designer.scheduleRule.modesOnceCron', '单次与周期（不含固定间隔）')},
        ],
      },
      defaultTimeZone: {
        type: 'string',
        title: t('app.designer.scheduleRule.defaultTimeZone', '默认时区'),
        oneOf: TIME_ZONE_OPTIONS.map(opt => ({const: opt.value, title: opt.label})),
      },
      allowHolidayPolicy: {
        type: 'boolean',
        title: t('app.designer.scheduleRule.allowHolidayPolicy', '允许绑定工作日历与节假日策略'),
      },
    },
  };

  return (
    <SForm
      idPrefix="schedule_rule_property"
      hideSubmit
      formContext={designerFormContext}
      disabled={disabled}
      formData={{allowedModes, defaultTimeZone, allowHolidayPolicy}}
      schema={schema}
      uiSchema={{allowHolidayPolicy: {'ui:widget': 'Switch'}}}
      onChange={({formData}, changed) => {
        if (disabled || !changed || !formData) return;
        const nextProps: Record<string, FormValue> = {
          ...node.properties,
          allowedModes: {kind: 'STRING', value: String(formData.allowedModes || 'ONCE,CRON,INTERVAL')},
          defaultTimeZone: {kind: 'STRING', value: String(formData.defaultTimeZone || 'Asia/Shanghai')},
          allowHolidayPolicy: {kind: 'BOOLEAN', value: String(formData.allowHolidayPolicy !== false)},
        };
        if (!node.fieldId) {
          onChange({...node, properties: nextProps});
          return;
        }
        const copy = structuredClone(document);
        const visit = (item: typeof node) => {
          if (item.fieldId === node.fieldId && item.componentType === SCHEDULE_RULE_COMPONENT) {
            item.properties = structuredClone(nextProps);
          }
          item.children.forEach(visit);
        };
        copy.scenes.forEach(scene => visit(scene.root));
        onDocumentChange(copy);
      }}
    />
  );
}
