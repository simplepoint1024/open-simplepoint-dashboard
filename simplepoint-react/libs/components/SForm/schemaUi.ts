import {hasOwn} from '@simplepoint/shared/utils/hasOwn.ts';

export type UiSchemaRecord = Record<string, unknown>;
const isObject = (value: unknown): value is UiSchemaRecord => !!value && typeof value === 'object' && !Array.isArray(value);

/** Applies platform widgets at every object/array level, including nested workflow inputs. */
export function schemaUi(schema: unknown): UiSchemaRecord {
  if (!isObject(schema)) return {};
  const result: UiSchemaRecord = {};
  const xui = isObject(schema['x-ui']) ? schema['x-ui'] : {};
  const localized = isObject(schema['x-localized']) ? schema['x-localized'] : undefined;
  if (localized?.version === 1) result['ui:field'] = 'LocalizedText';
  else if (typeof xui['ui:field'] === 'string') result['ui:field'] = xui['ui:field'];
  const widget = xui['ui:widget'] ?? xui.widget, options = xui['ui:options'] ?? xui.options;
  if (typeof widget === 'string') {
    result['ui:widget'] = widget;
    if (widget === 'textarea') result['ui:options'] = {autoSize: {minRows: 4, maxRows: 16}, ...(isObject(options) ? options : {})};
    else if (options) result['ui:options'] = options;
  }
  if (isObject(schema.properties)) for (const [name, field] of Object.entries(schema.properties)) {
    const child = schemaUi(field);
    if (Object.keys(child).length) Object.defineProperty(result, name, {value: child, enumerable: true, configurable: true, writable: true});
  }
  if (isObject(schema.items)) {
    const items = schemaUi(schema.items);
    if (Object.keys(items).length) result.items = items;
  }
  return result;
}

/** Explicit presentation overrides only the supplied keys; siblings retain their platform widgets. */
export function mergeUiSchema(base: UiSchemaRecord, overrides: UiSchemaRecord = {}): UiSchemaRecord {
  return Object.fromEntries(Object.entries({...base, ...overrides}).map(([key, value]) => [key,
    hasOwn(base, key) && hasOwn(overrides, key) && isObject(base[key]) && isObject(overrides[key])
      ? mergeUiSchema(base[key], overrides[key]) : value]));
}
