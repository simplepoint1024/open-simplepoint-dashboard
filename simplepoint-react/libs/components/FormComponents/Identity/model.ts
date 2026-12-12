import type {FormComponentDefinition} from '../../FormRuntime/contracts.ts';

export const USER_COMPONENT = 'field.user';
export const ROLE_COMPONENT = 'field.role';

/** Default newly added role fields to stable tenant role IDs with admin roles excluded. */
export function initializeRoleComponent(node: FormComponentDefinition): FormComponentDefinition {
  if (Object.keys(node.properties ?? {}).length > 0) return node;
  return {
    ...node,
    properties: {
      multiple: {kind: 'BOOLEAN', value: 'false'},
      directory: {kind: 'STRING', value: 'tenant-ids'},
      excludeAdminRoles: {kind: 'BOOLEAN', value: 'true'},
      maxCount: {kind: 'INTEGER', value: '20'},
    },
  };
}
