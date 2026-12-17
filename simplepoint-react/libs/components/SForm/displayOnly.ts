import {hasOwn} from '@simplepoint/shared/utils/hasOwn.ts';

type SchemaObject = Record<string, unknown>;
type UiSchemaObject = Record<string, unknown>;

const isRecord = (value: unknown): value is SchemaObject =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

/** Explicit display-only values are server-owned; they are never editable input to validate. */
export function displayOnlyProjection<
  TSchema extends SchemaObject = SchemaObject,
  TUiSchema extends UiSchemaObject = UiSchemaObject,
>(source: TSchema, sourceUi: TUiSchema = {} as TUiSchema): {schema: TSchema; uiSchema: TUiSchema} {
  if (!isRecord(source)) return {schema: source, uiSchema: sourceUi};
  const safeSourceUi: UiSchemaObject = isRecord(sourceUi) ? sourceUi : {};
  if (source['x-display-only'] === true) {
    const localized = isRecord(source['x-localized']) ? source['x-localized'] : undefined;
    if (localized?.version === 1 && source['x-field-access'] !== 'MASKED')
      return {
        schema: {...source, readOnly: true} as TSchema,
        uiSchema: {...safeSourceUi, 'ui:field': 'LocalizedText', 'ui:readonly': true} as unknown as TUiSchema,
      };
    // Server-owned string widgets retain their display contract (download or pending allocation).
    // This is a trusted widget registration, not an executable renderer from form metadata.
    if (
      safeSourceUi['ui:widget'] === 'FormAttachments' ||
      safeSourceUi['ui:widget'] === 'SerialNumber' ||
      safeSourceUi['ui:widget'] === 'Invoice'
    ) {
      return {
        schema: {type: ['string', 'null'], title: source.title, readOnly: true} as unknown as TSchema,
        uiSchema: {...safeSourceUi, 'ui:readonly': true} as unknown as TUiSchema,
      };
    }
    const format = typeof source.format === 'string' ? source.format : '';
    return {
      schema: {
        type: ['string', 'number', 'boolean', 'object', 'array', 'null'],
        title: source.title,
        description: source.description,
        readOnly: true,
        'x-display-only': true,
        ...(source['x-field-access'] !== 'MASKED' && source['x-form-reference']
          ? {'x-form-reference': source['x-form-reference']}
          : {}),
        ...(source['x-field-access'] !== 'MASKED' && source['x-display-identity']
          ? {'x-display-identity': source['x-display-identity']}
          : {}),
        ...(hasOwn(source, 'x-reference-label') ? {'x-reference-label': source['x-reference-label']} : {}),
        ...(source['x-display-selection'] ? {'x-display-selection': source['x-display-selection']} : {}),
        ...(['date', 'date-time', 'time'].includes(format)
          ? {'x-display-format': format}
          : source['x-display-format'] === 'phone'
            ? {'x-display-format': 'phone'}
            : source['x-display-format'] === 'invoice'
              ? {'x-display-format': 'invoice'}
              : {}),
        'x-display-choices':
          source.oneOf ??
          (Array.isArray(source.enum)
            ? source.enum.map((value: unknown) => ({const: value, title: String(value)}))
            : undefined),
        ...(hasOwn(source, 'default') ? {default: source.default} : {}),
      } as unknown as TSchema,
      uiSchema: {...safeSourceUi, 'ui:field': 'DisplayValue', 'ui:readonly': true} as unknown as TUiSchema,
    };
  }
  const schema: SchemaObject = {...source};
  const uiSchema: UiSchemaObject = {...safeSourceUi};
  if (isRecord(source.properties)) {
    const sourceProperties = source.properties;
    schema.properties = Object.fromEntries(
      Object.entries(sourceProperties).map(([name, property]) => {
        const childUi = isRecord(safeSourceUi[name]) ? safeSourceUi[name] : {};
        const child = isRecord(property)
          ? displayOnlyProjection(property, childUi)
          : {schema: property, uiSchema: childUi};
        // An empty projection must not shadow widgets derived from the field's x-ui contract.
        if (Object.keys(child.uiSchema ?? {}).length) uiSchema[name] = child.uiSchema;
        return [name, child.schema];
      }),
    );
    if (Array.isArray(source.required))
      schema.required = source.required.filter((name): name is string => {
        if (typeof name !== 'string') return false;
        const prop = sourceProperties[name];
        return !(isRecord(prop) && prop['x-display-only'] === true);
      });
  }
  if (isRecord(source.items)) {
    const itemUi = isRecord(safeSourceUi.items) ? safeSourceUi.items : {};
    const item = displayOnlyProjection(source.items, itemUi);
    schema.items = item.schema;
    if (Object.keys(item.uiSchema ?? {}).length) uiSchema.items = item.uiSchema;
  }
  return {schema: schema as TSchema, uiSchema: uiSchema as TUiSchema};
}

export function displayValue(value: unknown, choices?: {const?: unknown; title?: string}[]): string {
  if (value == null) return '';
  const choice = choices?.find((item) => Object.is(item.const, value));
  if (choice?.title != null) return choice.title;
  return typeof value === 'object' ? JSON.stringify(value) : String(value);
}

type SelectionOption = {value: string; label: string; children?: SelectionOption[]};
/** Resolve declared option labels locally; hidden/masked values never trigger a directory request. */
export function displaySelection(
  value: unknown,
  selection?: {kind: 'path' | 'multiple'; options: SelectionOption[]},
): string | undefined {
  if (!selection || typeof value !== 'string') return undefined;
  let keys: unknown;
  try {
    keys = JSON.parse(value);
  } catch {
    return undefined;
  }
  if (!Array.isArray(keys) || keys.length > 200 || !keys.every((key) => typeof key === 'string')) return undefined;
  let options = selection.options;
  const labels = keys.map((key) => {
    const option = options.find((item) => item.value === key);
    if (selection.kind === 'path') options = option?.children ?? [];
    return option?.label ?? key;
  });
  return labels.join(selection.kind === 'path' ? ' / ' : '、');
}
