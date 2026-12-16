const isRecord = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

/** Respect explicit field ACLs without discarding trusted contextual values injected by beforeSubmit. */
export function defaultCrudData(
  schema: unknown,
  values: Record<string, unknown>,
  captured?: Record<string, unknown> | null,
): Record<string, unknown> {
  const properties = isRecord(schema) && isRecord(schema.properties) ? schema.properties : undefined;
  const data = Object.fromEntries(Object.entries(values).filter(([field]) => {
    const property = properties?.[field];
    const access = isRecord(property) ? property['x-field-access'] : undefined;
    return access == null || access === 'EDITABLE';
  }));
  if (captured) data.id = captured.id;
  return data;
}
