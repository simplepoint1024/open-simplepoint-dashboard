import type {RJSFSchema} from '@rjsf/utils';
import SForm from '../../SForm/Lazy';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {REGIONAL_PROFILES} from '@simplepoint/shared/format/regional';
import type {DesignerPropertyEditorProps} from '../../FormDesigner/extensions';
import {designerFormContext} from '../../FormDesigner/presentation';
import type {FormValue} from '../../FormRuntime/contracts';
import {PHONE_COMPONENT} from './model';

/** Declarative designer property editor for field.phone@1. */
export default function PhoneProperties({node, document, disabled, onChange, onDocumentChange}: DesignerPropertyEditorProps) {
  const {t, locale} = useI18n();
  if (node.componentType !== PHONE_COMPONENT) return null;

  const isZh = locale.toLowerCase().startsWith('zh');
  const defaultRegion = node.properties.defaultRegion?.value || 'AUTO';
  const allowedRegions = node.properties.allowedRegions?.value || '';
  const allowInternational = node.properties.allowInternational?.value !== 'false';
  const requireMobile = node.properties.requireMobile?.value === 'true';

  const regionChoices = [
    {const: 'AUTO', title: t('app.designer.phone.autoRegionOption', '自动跟随当前地区/语言 (AUTO)')},
    ...REGIONAL_PROFILES.map(item => ({
      const: item.region,
      title: `${isZh ? item.labelZh : item.labelEn} (${item.region} ${item.dialCode})`,
    })),
  ];

  const schema: RJSFSchema = {
    type: 'object',
    properties: {
      defaultRegion: {
        type: 'string',
        title: t('app.designer.phone.defaultRegion', '默认国家/地区'),
        oneOf: regionChoices,
      },
      allowInternational: {
        type: 'boolean',
        title: t('app.designer.phone.allowInternational', '允许切换国际区号'),
      },
      requireMobile: {
        type: 'boolean',
        title: t('app.designer.phone.requireMobile', '仅允许手机号码格式'),
      },
      allowedRegions: {
        type: 'string',
        title: t('app.designer.phone.allowedRegions', '限制允许地区代码（可选，逗号分隔如 CN,HK,US）'),
      },
    },
  };

  return (
    <SForm
      idPrefix="phone_property"
      hideSubmit
      formContext={designerFormContext}
      disabled={disabled}
      formData={{defaultRegion, allowInternational, requireMobile, allowedRegions}}
      schema={schema}
      uiSchema={{
        allowInternational: {'ui:widget': 'Switch'},
        requireMobile: {'ui:widget': 'Switch'},
      }}
      onChange={({formData}, changed) => {
        if (disabled || !changed || !formData) return;
        const nextAllowed = String(formData.allowedRegions ?? '')
          .split(',')
          .map(s => s.trim().toUpperCase())
          .filter(Boolean)
          .join(',');
        const nextProps: Record<string, FormValue> = {
          ...node.properties,
          defaultRegion: {kind: 'STRING', value: String(formData.defaultRegion || 'AUTO').toUpperCase()},
          allowInternational: {kind: 'BOOLEAN', value: String(formData.allowInternational !== false)},
          requireMobile: {kind: 'BOOLEAN', value: String(formData.requireMobile === true)},
          ...(nextAllowed ? {allowedRegions: {kind: 'STRING', value: nextAllowed}} : {}),
        };
        if (!nextAllowed) {
          delete nextProps.allowedRegions;
        }
        if (!node.fieldId) {
          onChange({...node, properties: nextProps});
          return;
        }
        const copy = structuredClone(document);
        const visit = (item: typeof node) => {
          if (item.fieldId === node.fieldId && item.componentType === PHONE_COMPONENT) {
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
