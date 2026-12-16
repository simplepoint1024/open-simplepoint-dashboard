import type {RJSFSchema, UiSchema} from '@rjsf/utils';

export interface ScopeSchemaOption {
  const: string;
  title: string;
}

export interface ScopeSchemaProperty {
  title?: string;
  description?: string;
  type?: string | string[];
  readOnly?: boolean;
  enum?: string[];
  oneOf?: ScopeSchemaOption[];
  const?: string;
  uniqueItems?: boolean;
  minItems?: number;
  maxItems?: number;
  minLength?: number;
  maxLength?: number;
  'x-field-access'?: string;
  'x-ui'?: Record<string, unknown>;
  [key: string]: unknown;
}

export interface ScopeSchemaDependencyBranch {
  properties: Record<string, ScopeSchemaProperty>;
  required: string[];
}

export interface ScopeSchema {
  properties?: Record<string, ScopeSchemaProperty>;
  required?: string[];
  dependencies?: Record<string, {oneOf?: ScopeSchemaDependencyBranch[]; [key: string]: unknown}>;
  [key: string]: unknown;
}

export interface ScopeDraftRecord {
  type?: string;
  name?: string;
  customDeptIds?: string[];
  resourceCode?: string | null;
  expression?: string | null;
  description?: string | null;
  [key: string]: unknown;
}

const kinds = ['ALL', 'SELF', 'DEPT', 'DEPT_AND_BELOW', 'CUSTOM', 'EXPRESSION'];
const dependents = ['customDeptIds', 'resourceCode', 'expression'] as const;

export const policyEditable = (property?: ScopeSchemaProperty): boolean => !!property && property.readOnly !== true
  && (property['x-field-access'] == null || property['x-field-access'] === 'EDITABLE');

export function scopeTableSchema(schema: RJSFSchema | ScopeSchema, label: (value: string) => string): RJSFSchema {
  const next = structuredClone(schema) as ScopeSchema;
  for (const [name, property] of Object.entries(next.properties ?? {})) {
    property['x-ui'] = {
      ...property['x-ui'],
      'x-list-visible': ['customDeptIds', 'resourceCode'].includes(name) ? false : property['x-ui']?.['x-list-visible'] ?? true,
    };
  }
  if (next.properties?.type && next.properties.type['x-field-access'] !== 'MASKED') {
    const values = next.properties.type.enum ?? next.properties.type.oneOf?.map(item => item.const) ?? kinds;
    delete next.properties.type.enum;
    next.properties.type.oneOf = values.filter(value => kinds.includes(value)).map(value => ({const: value, title: label(value)}));
  }
  return next as RJSFSchema;
}

/** Extend the actual engine schema, never reconstitute omitted ACL fields or invent a discriminator. */
export function scopeFormSchema(
  schema: RJSFSchema | ScopeSchema,
  editing: ScopeDraftRecord | null | undefined,
  pages: ScopeSchemaOption[],
): RJSFSchema {
  const next = structuredClone(schema) as ScopeSchema;
  const props = next.properties ?? {};
  for (const [name, property] of Object.entries(props)) {
    if (property['x-field-access'] === 'MASKED') {
      props[name] = {
        title: property.title,
        description: property.description,
        type: 'string',
        readOnly: true,
        'x-field-access': 'MASKED',
        const: String(editing?.[name] ?? '***'),
      };
    }
  }
  const known = typeof editing?.type === 'string' && kinds.includes(editing.type);
  if (known && props.type && dependents.some(name => props[name] && !policyEditable(props[name]))) props.type.readOnly = true;
  const mutableType = policyEditable(props.type);
  next.required = [...new Set([...(next.required ?? []), 'name', 'type'])].filter(name => policyEditable(props[name]));
  if (!props.type || (!mutableType && !known)) {
    // With an unreadable discriminator, preserve readable existing dependencies but do not edit/clear them.
    for (const name of dependents) if (props[name]) props[name].readOnly = true;
    return next as RJSFSchema;
  }
  const organization = props.customDeptIds && {
    ...props.customDeptIds,
    ...(policyEditable(props.customDeptIds) ? {uniqueItems: true, minItems: 1, maxItems: 2000} : {}),
  };
  const resource = props.resourceCode && {
    ...props.resourceCode,
    ...(policyEditable(props.resourceCode) && pages.length ? {oneOf: pages} : {readOnly: true}),
  };
  if (resource && props.expression && !policyEditable(props.expression)) resource.readOnly = true;
  // Keep an existing literal target when its catalog is no longer readable/eligible. Do not select a substitute.
  if (resource?.oneOf && editing?.resourceCode && !pages.some(page => page.const === editing.resourceCode)) {
    delete resource.oneOf;
    resource.readOnly = true;
  }
  const expression = props.expression && {
    ...props.expression,
    ...(policyEditable(props.expression) ? {minLength: 1, maxLength: 8192} : {}),
  };
  dependents.forEach(name => delete props[name]);
  const branch = (type: string[], properties: Record<string, ScopeSchemaProperty>): ScopeSchemaDependencyBranch => ({
    properties: {type: {enum: type}, ...properties},
    required: Object.keys(properties).filter(name => policyEditable(properties[name])),
  });
  next.dependencies = {
    ...next.dependencies,
    type: {
      oneOf: [
        branch(['CUSTOM'], organization ? {customDeptIds: organization} : {}),
        branch(['EXPRESSION'], {...(resource ? {resourceCode: resource} : {}), ...(expression ? {expression} : {})}),
        branch(kinds.filter(value => !['CUSTOM', 'EXPRESSION'].includes(value)), {}),
      ],
    },
  };
  return next as RJSFSchema;
}

export function prepareScopeData<T extends ScopeDraftRecord | null | undefined>(data: T): T {
  if (!data || typeof data.type !== 'string' || !kinds.includes(data.type)) return data;
  return {
    ...data,
    customDeptIds: data.type === 'CUSTOM' ? data.customDeptIds : [],
    ...(data.type === 'EXPRESSION' ? {} : {resourceCode: null, expression: null}),
  };
}

export function scopeFormUiSchema(
  draft: ScopeDraftRecord | null | undefined,
  schema: RJSFSchema | ScopeSchema | null | undefined,
): UiSchema {
  const scopeSchema = schema as ScopeSchema | null | undefined;
  const properties: Record<string, ScopeSchemaProperty> = {...scopeSchema?.properties};
  const branch = scopeSchema?.dependencies?.type?.oneOf?.find(
    item => typeof draft?.type === 'string' && item.properties?.type?.enum?.includes(draft.type),
  );
  Object.assign(properties, branch?.properties);
  return {
    'ui:order': ['name', 'type', ...(draft?.type === 'CUSTOM' ? ['customDeptIds'] : draft?.type === 'EXPRESSION' ? ['resourceCode', 'expression'] : []), '*'],
    ...(properties.customDeptIds ? {customDeptIds: {'ui:widget': properties.customDeptIds.type === 'array' ? 'OrgTreeMultiSelect' : 'text'}} : {}),
    ...(properties.expression ? {expression: {'ui:widget': draft?.type === 'EXPRESSION' && policyEditable(properties.expression) ? 'PermissionExpression' : 'textarea'}} : {}),
    description: {'ui:widget': 'textarea'},
  };
}
