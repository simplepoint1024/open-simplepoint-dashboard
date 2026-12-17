import type {QuerySchema} from '@simplepoint/components/DataTable';

export type EnumOption = {
  const: string;
  title: string;
};

/**
 * Enriches server-provided QuerySchema enum properties with localized `oneOf` labels
 * so DataTable column header filter dropdowns display human-readable labels while
 * transmitting exact server enum values.
 */
export function enrichQuerySchemaEnums(
  schema: QuerySchema | undefined,
  optionMap: Record<string, readonly EnumOption[]>,
): QuerySchema | undefined {
  if (!schema) return undefined;
  const nextProperties: QuerySchema['properties'] = {...schema.properties};
  let changed = false;
  for (const [field, options] of Object.entries(optionMap)) {
    const prop = nextProperties[field];
    if (!prop || !options.length) continue;
    nextProperties[field] = {
      ...prop,
      oneOf: options.map((opt) => ({const: opt.const, title: opt.title})),
    };
    changed = true;
  }
  return changed ? {...schema, properties: nextProperties} : schema;
}
