import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {previewSerialNumber} from '@simplepoint/shared/numbering/serialNumber';
import type {DesignerPropertyEditorProps} from '../../FormDesigner/extensions';
import {fieldUsages} from '../../FormDesigner/fieldAnalysis';
import {insertComponent} from '../../FormDesigner/model';
import SerialRuleControl from '../../SerialNumberDesigner/RuleControl';
import TableActions from '../../Table/Actions';

export default function SerialNumberProperties({node, document, components, disabled, onDocumentChange}: DesignerPropertyEditorProps) {
  const {t} = useI18n(), selected = usePageSelected();
  const field = document.fields.find(field => field.fieldId === node.fieldId);
  if (!field?.serialNumber) return null;
  const usages = fieldUsages(document, {scope: 'parent', fieldId: field.fieldId});
  const targets = document.scenes.filter(scene => !usages.some(usage => usage.sceneId === scene.sceneId));
  const descriptor = components.find(item => item.type === node.componentType && item.version === node.componentVersion);
  const sample = previewSerialNumber(field.serialNumber)?.samples[0];
  return <>
    <SerialRuleControl fieldId={field.fieldId} value={field.serialNumber} maxLength={field.length ?? undefined}
      disabled={disabled} onChange={rule => onDocumentChange({...document,
        fields: document.fields.map(item => item.fieldId === field.fieldId ? {...item, serialNumber: rule} : item)})}/>
    {sample && <p style={{overflowWrap: 'anywhere'}}><code>{sample}</code></p>}
    <p>{t('numbering.usedIn', '使用同一单号的场景：{scenes}', {scenes: usages.map(usage => usage.sceneName).join('、')})}</p>
    {descriptor && targets.length > 0 && <TableActions selectedKeys={[]} selectedRows={[]}
      menu={{trigger: 'click', showLabel: true, label: t('numbering.reuseIn', '在其他场景显示同一单号'), disabled: disabled || !selected}}
      buttons={targets.map((scene, sort) => ({key: scene.sceneId, icon: 'PlusOutlined', sort, text: scene.name, disabled: disabled || !selected}))}
      onButtonEvents={Object.fromEntries(targets.map(scene => [scene.sceneId, () => {
        if (!disabled && selected) onDocumentChange(insertComponent(document, scene.root.componentId, scene.root.children.length,
          descriptor, field.label, components, field.fieldId).document);
      }]))}/>}
  </>;
}
