import DataSchemaEditor from '../../FormDesigner/DataSchemaEditor';
import SForm from '../../SForm/Lazy';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import type {DesignerPropertyEditorProps} from '../../FormDesigner/extensions';
import {detailIdentity} from './model';
import {detailDesignDocument} from '../../FormDesigner/relations/model';

/** Detail schema tabs reuse the same field/index commands as the main model editor. */
function DetailProperties({node, document, components, writePolicies, disabled, onDocumentChange, section}:
  DesignerPropertyEditorProps & {section: 'fields' | 'indexes'}) {
  const detail = document.details?.find(item => item.detailId === detailIdentity(node));
  if (!detail) return null;
  return <DataSchemaEditor calculationScope={detail.detailId} modelScope="detail" section={section} compact
    relationOwner={{document, detailId: detail.detailId, onChange: onDocumentChange}}
    document={detailDesignDocument(document, detail)}
    components={components} writePolicies={writePolicies} disabled={disabled} maxFields={48} maxIndexes={8}
    onChange={next => onDocumentChange({...document, details: document.details?.map(item => item.detailId === detail.detailId
      ? {...item, fields: next.fields, indexes: next.indexes} : item)})}/>;
}
export function DetailFieldsProperties(props: DesignerPropertyEditorProps) {return <DetailProperties {...props} section="fields"/>;}
export function DetailIndexesProperties(props: DesignerPropertyEditorProps) {return <DetailProperties {...props} section="indexes"/>;}

export function DetailDisplayProperties({node, onChange, disabled}: DesignerPropertyEditorProps) {
  const {t} = useI18n();
  const showRowIdentifier = node.properties.showRowIdentifier?.value === 'true';
  return <SForm hideSubmit disabled={disabled} schema={{type: 'object', properties: {
    showRowIdentifier: {type: 'boolean', title: t('app.designer.detailIdentifier', '显示明细行编号')},
  }}} formData={{showRowIdentifier}} onChange={({formData}, changed) => {
    if (!changed || disabled || !!formData?.showRowIdentifier === showRowIdentifier) return;
    const properties = {...node.properties};
    if (formData?.showRowIdentifier) properties.showRowIdentifier = {kind: 'BOOLEAN', value: 'true'};
    else delete properties.showRowIdentifier;
    onChange({...node, properties});
  }}/>;
}
