import type {RJSFSchema} from '@rjsf/utils';
import SForm from '../../SForm/Lazy';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import type {DesignerPropertyEditorProps} from '../../FormDesigner/extensions';
import {designerFormContext} from '../../FormDesigner/presentation';
import type {FormValue} from '../../FormRuntime/contracts';
import {ROLE_COMPONENT, USER_COMPONENT} from './model';

/** Declarative property editor for field.user and field.role, syncing field storage type cleanly. */
export default function IdentityProperties({node, document, disabled, onChange, onDocumentChange}: DesignerPropertyEditorProps) {
  const {t} = useI18n();
  if (node.componentType === USER_COMPONENT) {
    const directory = node.properties.directory?.value === 'accounts' ? 'accounts' : 'tenant';
    const schema: RJSFSchema = {
      type: 'object',
      properties: {
        directory: {
          type: 'string',
          title: t('app.designer.identity.userDirectory', '选人范围'),
          oneOf: [
            {const: 'tenant', title: t('app.designer.identity.userTenant', '当前租户成员')},
            {const: 'accounts', title: t('app.designer.identity.userAccounts', '平台已注册账号（用于入职选人）')},
          ],
        },
      },
    };
    return <SForm idPrefix="identity_user_property" hideSubmit formContext={designerFormContext} disabled={disabled}
      formData={{directory}} schema={schema}
      onChange={({formData}, changed) => {
        if (disabled || !changed || !formData) return;
        const nextProps: Record<string, FormValue> = {
          ...node.properties,
          directory: {kind: 'STRING', value: formData.directory === 'accounts' ? 'accounts' : 'tenant'},
        };
        applyAcrossScenes(node, document, nextProps, undefined, onChange, onDocumentChange);
      }}/>;
  }

  if (node.componentType !== ROLE_COMPONENT) return null;
  const multiple = node.properties.multiple?.value === 'true';
  const directory = node.properties.directory?.value === 'tenant-ids' ? 'tenant-ids' : 'tenant-authorities';
  const excludeAdminRoles = node.properties.excludeAdminRoles?.value !== 'false';
  const maxCount = Number(node.properties.maxCount?.value ?? 20) || 20;

  const schema: RJSFSchema = {
    type: 'object',
    properties: {
      multiple: {
        type: 'boolean',
        title: t('app.designer.identity.roleMultiple', '允许多选角色'),
      },
      directory: {
        type: 'string',
        title: t('app.designer.identity.roleDirectory', '角色标识模式'),
        oneOf: [
          {const: 'tenant-ids', title: t('app.designer.identity.roleTenantIds', '租户角色 ID（推荐，用于岗位与自动授权）')},
          {const: 'tenant-authorities', title: t('app.designer.identity.roleAuthorities', '角色权限标识（流程候选兼容模式）')},
        ],
      },
      excludeAdminRoles: {
        type: 'boolean',
        title: t('app.designer.identity.excludeAdminRoles', '排除管理员等受保护角色'),
      },
      ...(multiple ? {
        maxCount: {
          type: 'integer',
          title: t('app.designer.identity.roleMaxCount', '最多可选角色数'),
          minimum: 1,
          maximum: 50,
        },
      } : {}),
    },
  };

  return <SForm idPrefix="identity_role_property" hideSubmit formContext={designerFormContext} disabled={disabled}
    formData={{multiple, directory, excludeAdminRoles, ...(multiple ? {maxCount} : {})}} schema={schema}
    uiSchema={{multiple: {'ui:widget': 'Switch'}, excludeAdminRoles: {'ui:widget': 'Switch'}}}
    onChange={({formData}, changed) => {
      if (disabled || !changed || !formData) return;
      const nextMultiple = Boolean(formData.multiple);
      const nextMaxCount = Math.min(50, Math.max(1, Number(formData.maxCount ?? maxCount) || 20));
      const nextProps: Record<string, FormValue> = {
        ...node.properties,
        multiple: {kind: 'BOOLEAN', value: String(nextMultiple)},
        directory: {kind: 'STRING', value: formData.directory === 'tenant-ids' ? 'tenant-ids' : 'tenant-authorities'},
        excludeAdminRoles: {kind: 'BOOLEAN', value: String(formData.excludeAdminRoles !== false)},
        maxCount: {kind: 'INTEGER', value: String(nextMaxCount)},
      };
      applyAcrossScenes(node, document, nextProps, nextMultiple ? 'JSON' : 'STRING', onChange, onDocumentChange);
    }}/>;
}

function applyAcrossScenes(
  node: DesignerPropertyEditorProps['node'],
  document: DesignerPropertyEditorProps['document'],
  nextProps: Record<string, FormValue>,
  requiredFieldType: 'STRING' | 'JSON' | undefined,
  onChange: DesignerPropertyEditorProps['onChange'],
  onDocumentChange: DesignerPropertyEditorProps['onDocumentChange'],
) {
  if (!node.fieldId) {
    onChange({...node, properties: nextProps});
    return;
  }
  const documentCopy = structuredClone(document);
  if (requiredFieldType) {
    const field = documentCopy.fields.find(item => item.fieldId === node.fieldId);
    if (field && field.type !== requiredFieldType) {
      field.type = requiredFieldType;
      field.defaultValue = undefined;
      if (requiredFieldType === 'JSON') {
        field.length = undefined;
        field.validation = undefined;
      } else {
        field.length = field.length ?? 128;
      }
    }
  }
  const visit = (item: typeof node) => {
    if (item.fieldId === node.fieldId && item.componentType === node.componentType) {
      item.properties = structuredClone(nextProps);
    }
    item.children.forEach(visit);
  };
  documentCopy.scenes.forEach(scene => visit(scene.root));
  onDocumentChange(documentCopy);
}
