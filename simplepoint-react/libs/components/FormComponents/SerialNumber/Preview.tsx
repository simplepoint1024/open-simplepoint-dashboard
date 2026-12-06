import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {previewSerialNumber} from '@simplepoint/shared/numbering/serialNumber';
import type {DesignerPropertyEditorProps} from '../../FormDesigner/extensions';

export default function SerialNumberPreview({node, document}: Pick<DesignerPropertyEditorProps, 'node' | 'document'>) {
  const {t} = useI18n();
  const field = document.fields.find(item => item.fieldId === node.fieldId);
  const sample = field?.serialNumber && previewSerialNumber(field.serialNumber)?.samples[0];
  return <code style={{overflowWrap: 'anywhere'}}>{sample ?? t('numbering.generatedOnSave', '首次保存时生成')}</code>;
}
