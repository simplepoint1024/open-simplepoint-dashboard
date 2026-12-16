/** Keep SQL NULL distinct from an absent property, so editing never reapplies a default. */
export function fieldNullability(schema: Record<string, unknown>, nullable: boolean): Record<string, unknown> {
  const rawType = schema.type;
  const types = (Array.isArray(rawType) ? rawType : [rawType])
    .filter((type): type is string => typeof type === 'string' && type !== 'null');
  if (nullable) types.push('null');
  const result: Record<string, unknown> = {...schema, type: types.length === 1 ? types[0] : types};
  if (Array.isArray(schema.oneOf)) {
    const filtered = schema.oneOf.filter(
      (option): option is Record<string, unknown> =>
        Boolean(option) && typeof option === 'object' && (option as {const?: unknown}).const !== null,
    );
    if (nullable) filtered.push({const: null, title: ''});
    result.oneOf = filtered;
  }
  return result;
}
