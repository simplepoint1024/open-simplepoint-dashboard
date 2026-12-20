import type {RJSFSchema} from '@rjsf/utils';
import type {FormComponentDefinition, FormDetailDefinition} from '../../FormRuntime/contracts.ts';
import {fieldNullability} from '../../FormRuntime/fieldNullability.ts';
import {fieldSchema} from '../../FormRuntime/fieldSchema.ts';
import type {RecordState} from '../../FormRuntime/recordTableModel.ts';
import {fieldWriteAllowed} from '../../FormRuntime/writePolicy.ts';

function collectComponentsByField(components?: FormComponentDefinition[]): Map<string, FormComponentDefinition> {
  const map = new Map<string, FormComponentDefinition>();
  const walk = (nodes?: FormComponentDefinition[]) => {
    for (const node of nodes ?? []) {
      if (node.fieldId && !map.has(node.fieldId)) map.set(node.fieldId, node);
      if (node.children?.length) walk(node.children);
    }
  };
  walk(components);
  return map;
}

export function detailRowSchema(
  detail: FormDetailDefinition,
  state?: RecordState,
  enforceRequired = true,
  detailComponents?: FormComponentDefinition[],
): RJSFSchema {
  const componentByField = collectComponentsByField(detailComponents);
  const required = detail.fields
    .filter(
      (field) =>
        fieldWriteAllowed(field, state) &&
        ((field.submitRequired && enforceRequired) ||
          (!fieldWriteAllowed(field, 'DRAFT') && field.submitRequired && state === undefined)),
    )
    .map((field) => field.fieldId);
  const properties = Object.fromEntries(
    detail.fields.map((field) => {
      const comp = componentByField.get(field.fieldId) ?? ({} as FormComponentDefinition);
      const schema = fieldNullability(fieldSchema(field, comp), !required.includes(field.fieldId));
      if (detail.readOnlyFieldIds?.includes(field.fieldId) || !fieldWriteAllowed(field, state))
        Object.assign(schema, {readOnly: true, 'x-display-only': true});
      return [field.fieldId, schema];
    }),
  );
  return {type: 'object', additionalProperties: false, properties, required};
}

export function detailSchema(
  detail: FormDetailDefinition,
  state?: RecordState,
  enforceRequired = true,
  detailComponents?: FormComponentDefinition[],
): RJSFSchema {
  return {
    type: 'array',
    title: detail.label,
    maxItems: 40,
    default: [],
    items: {
      type: 'object',
      additionalProperties: false,
      required: ['values'],
      properties: {
        id: {type: 'string'},
        version: {type: 'integer', minimum: 0},
        clientId: {type: 'string', pattern: '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'},
        values: detailRowSchema(detail, state, enforceRequired, detailComponents),
      },
    },
  };
}
