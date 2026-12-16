import {hasOwn} from '@simplepoint/shared/utils/hasOwn.ts';

type SchemaObject = Record<string, unknown>;

const isRecord = (value: unknown): value is SchemaObject =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

/** Check declarations at this object level, including conditional schemas; never inspect child objects. */
function declaresProperty(root: unknown, field: string): boolean {
  const seen = new Set<object>();
  const visit = (schema: unknown): boolean => {
    if (!isRecord(schema) || seen.has(schema)) return false;
    seen.add(schema);
    if (isRecord(schema.properties) && hasOwn(schema.properties, field)) return true;
    if (typeof schema.$ref === 'string' && schema.$ref.startsWith('#/')) {
      const target = schema.$ref.slice(2).split('/').reduce<unknown>(
        (node, part) => (isRecord(node) ? node[part.replace(/~1/g, '/').replace(/~0/g, '~')] : undefined),
        root,
      );
      if (visit(target)) return true;
    }
    return ['allOf', 'anyOf', 'oneOf'].some(key => Array.isArray(schema[key]) && (schema[key] as unknown[]).some(visit))
      || ['then', 'else'].some(key => visit(schema[key]))
      || ['dependencies', 'dependentSchemas'].some(key => isRecord(schema[key]) && Object.values(schema[key]).some(visit));
  };
  return visit(root);
}

/** A contextual form may remove fields supplied by beforeSubmit; do not leave invisible required inputs. */
export function projectedFormSchema<T>(original: unknown, transformed: T): T {
  if (!isRecord(original) || !isRecord(original.properties)
    || !isRecord(transformed) || !isRecord(transformed.properties)
    || !Array.isArray(transformed.required)) {
    return transformed;
  }
  const originalProperties = original.properties;
  const required = transformed.required.filter((field): field is string =>
    typeof field === 'string'
    && (!hasOwn(originalProperties, field) || declaresProperty(transformed, field)));
  return required.length === transformed.required.length ? transformed : ({...transformed, required} as T);
}

/** Remove only fields explicitly omitted by a contextual schema; keep unknown fields for validation. */
export function projectedFormData<T>(original: unknown, transformed: unknown, data: T): T {
  if (!isRecord(original) || !isRecord(original.properties)
    || !isRecord(transformed) || !isRecord(transformed.properties)
    || !isRecord(data)) {
    return data;
  }
  const omitted = Object.keys(original.properties).filter(key => !declaresProperty(transformed, key));
  if (!omitted.some(key => hasOwn(data, key))) return data;
  return Object.fromEntries(Object.entries(data).filter(([key]) => !omitted.includes(key))) as T;
}
