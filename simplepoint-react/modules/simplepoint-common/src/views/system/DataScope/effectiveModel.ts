export type EffectiveResourceDataScope = {
  type: string;
  departmentIds: string[];
  includeSelf: boolean;
  expressions: string[];
};

export type EffectiveScope = {
  roleId?: string;
  dataScopeType: string;
  deptIds: string[];
  includeSelf: boolean;
  fieldPermissions: Record<string, string>;
  resourceDataScopes: Record<string, EffectiveResourceDataScope>;
  resourceFieldPermissions: Record<string, Record<string, string>>;
};

const isRecord = (value: unknown): value is Record<string, unknown> =>
  !!value && typeof value === 'object' && !Array.isArray(value);
const isStringArray = (value: unknown): value is string[] =>
  Array.isArray(value) && value.every((item): item is string => typeof item === 'string');
const scopes = new Set(['ALL', 'SELF', 'DEPT', 'DEPT_AND_BELOW', 'CUSTOM', 'EXPRESSION', 'DENY']);
const access = new Set(['EDITABLE', 'VISIBLE', 'MASKED', 'HIDDEN']);
const isFieldAccessMap = (value: unknown): value is Record<string, string> =>
  isRecord(value) && Object.values(value).every((item): item is string => typeof item === 'string' && access.has(item));

const parseResourceScope = (rule: unknown): EffectiveResourceDataScope | undefined => {
  if (!isRecord(rule) || typeof rule.type !== 'string' || !scopes.has(rule.type) || typeof rule.includeSelf !== 'boolean') {
    return undefined;
  }
  if (rule.departmentIds != null && !isStringArray(rule.departmentIds)) return undefined;
  if (rule.expressions != null && !isStringArray(rule.expressions)) return undefined;
  return {
    type: rule.type,
    departmentIds: rule.departmentIds ?? [],
    includeSelf: rule.includeSelf,
    expressions: rule.expressions ?? [],
  };
};

/** Accept real literal booleans/registered policy names; malformed data never becomes an invented ALL/empty policy. */
export function effectiveScope(value: unknown): EffectiveScope | undefined {
  if (!isRecord(value) || typeof value.dataScopeType !== 'string' || !scopes.has(value.dataScopeType)
    || typeof value.includeSelf !== 'boolean') return;
  if (value.roleId != null && typeof value.roleId !== 'string') return;
  if (value.deptIds != null && !isStringArray(value.deptIds)) return;
  if (value.fieldPermissions != null && !isFieldAccessMap(value.fieldPermissions)) return;

  const resourceFieldPermissions: Record<string, Record<string, string>> = {};
  if (value.resourceFieldPermissions != null) {
    if (!isRecord(value.resourceFieldPermissions)) return;
    for (const [key, item] of Object.entries(value.resourceFieldPermissions)) {
      if (!isFieldAccessMap(item)) return;
      resourceFieldPermissions[key] = item;
    }
  }

  const resourceDataScopes: Record<string, EffectiveResourceDataScope> = {};
  if (value.resourceDataScopes != null) {
    if (!isRecord(value.resourceDataScopes)) return;
    for (const [key, rawRule] of Object.entries(value.resourceDataScopes)) {
      const parsed = parseResourceScope(rawRule);
      if (!parsed) return;
      resourceDataScopes[key] = parsed;
    }
  }

  return {
    roleId: value.roleId ?? undefined,
    dataScopeType: value.dataScopeType,
    deptIds: value.deptIds ?? [],
    includeSelf: value.includeSelf,
    fieldPermissions: value.fieldPermissions ?? {},
    resourceFieldPermissions,
    resourceDataScopes,
  };
}
