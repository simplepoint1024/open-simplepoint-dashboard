import type {RJSFSchema} from '@rjsf/utils';
import SForm from '../../SForm/Lazy';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import type {DesignerPropertyEditorProps} from '../../FormDesigner/extensions';
import {designerFormContext} from '../../FormDesigner/presentation';
import type {FormValue} from '../../FormRuntime/contracts';
import {LOCATION_COMPONENT} from './model';

/** Declarative designer property editor for field.location@1. */
export default function LocationProperties({node, document, disabled, onChange, onDocumentChange}: DesignerPropertyEditorProps) {
  const {t} = useI18n();
  if (node.componentType !== LOCATION_COMPONENT) return null;

  const allowManualAdjust = node.properties.allowManualAdjust?.value === 'true';
  const maxAdjustRadiusMeters = Number(node.properties.maxAdjustRadiusMeters?.value ?? 0) || 0;
  const requireAccuracyMeters = Number(node.properties.requireAccuracyMeters?.value ?? 100) || 100;
  const rejectMockLocation = node.properties.rejectMockLocation?.value !== 'false';

  const schema: RJSFSchema = {
    type: 'object',
    properties: {
      requireAccuracyMeters: {
        type: 'integer',
        title: t('app.designer.location.requireAccuracyMeters', '定位精度上限（米）'),
        minimum: 10,
        maximum: 500,
      },
      rejectMockLocation: {
        type: 'boolean',
        title: t('app.designer.location.rejectMockLocation', '拦截模拟定位 / 虚拟 GPS'),
      },
      allowManualAdjust: {
        type: 'boolean',
        title: t('app.designer.location.allowManualAdjust', '允许手动微调位置'),
      },
      maxAdjustRadiusMeters: {
        type: 'integer',
        title: t('app.designer.location.maxAdjustRadiusMeters', '最大微调半径（米）'),
        minimum: 0,
        maximum: 500,
      },
    },
  };

  return (
    <SForm
      idPrefix="location_property"
      hideSubmit
      formContext={designerFormContext}
      disabled={disabled}
      formData={{requireAccuracyMeters, rejectMockLocation, allowManualAdjust, maxAdjustRadiusMeters}}
      schema={schema}
      uiSchema={{
        rejectMockLocation: {'ui:widget': 'Switch'},
        allowManualAdjust: {'ui:widget': 'Switch'},
      }}
      onChange={({formData}, changed) => {
        if (disabled || !changed || !formData) return;
        const allowManual = Boolean(formData.allowManualAdjust);
        const rawRadius = Number(formData.maxAdjustRadiusMeters ?? 0);
        const boundedRadius = allowManual ? Math.max(0, Math.min(500, Math.round(rawRadius || 0))) : 0;
        const rawAccuracy = Number(formData.requireAccuracyMeters ?? 100);
        const boundedAccuracy = Math.max(10, Math.min(500, Math.round(rawAccuracy || 100)));
        const nextProps: Record<string, FormValue> = {
          ...node.properties,
          allowManualAdjust: {kind: 'BOOLEAN', value: String(allowManual)},
          maxAdjustRadiusMeters: {kind: 'INTEGER', value: String(boundedRadius)},
          requireAccuracyMeters: {kind: 'INTEGER', value: String(boundedAccuracy)},
          rejectMockLocation: {kind: 'BOOLEAN', value: String(formData.rejectMockLocation !== false)},
        };
        if (!node.fieldId) {
          onChange({...node, properties: nextProps});
          return;
        }
        const copy = structuredClone(document);
        const visit = (item: typeof node) => {
          if (item.fieldId === node.fieldId && item.componentType === LOCATION_COMPONENT) {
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
