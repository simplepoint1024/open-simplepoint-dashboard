import {defaultSerialNumber, previewSerialNumber, serialNumberLength} from '../../../shared/numbering/serialNumber.ts';
import type {DesignDocument, DesignField} from '../../FormDesigner/contracts.ts';
import type {FormComponentDefinition} from '../../FormRuntime/contracts.ts';

export const SERIAL_NUMBER = 'field.serial-number';

export function initializeSerialField(field: DesignField): DesignField {
  return {...field, serialNumber: defaultSerialNumber, length: serialNumberLength};
}

export function validateSerialComponent(node: FormComponentDefinition, document: DesignDocument) {
  const id = node.fieldId;
  const field = document.fields.find(field => field.fieldId === id);
  if (!field?.serialNumber || !previewSerialNumber(field.serialNumber, undefined, field.length ?? 0)) {
    throw new Error('The serial number component requires a valid generated field');
  }
}
