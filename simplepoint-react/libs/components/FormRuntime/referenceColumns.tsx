import type {ApplicationFormDocument, FormComponentDefinition} from './contracts';
import type {RecordRow} from './recordTableModel';
import type {SimpleTableColumnOverride} from '../SimpleTable/types';
import FormReferenceValue from '../FormComponents/Reference/Value';
import {ReferenceActionsScope} from '../FormComponents/Reference/NavigationContext';
import {formatInvoiceFieldSummary, INVOICE_COMPONENT} from '../FormComponents/Invoice/model';

const ATTACHMENT_COMPONENT = 'field.attachment';

export function collectFormSpecialFieldIds(document?: ApplicationFormDocument | null): {
  invoiceIds: Set<string>;
  attachmentIds: Set<string>;
} {
  const invoiceIds = new Set<string>();
  const attachmentIds = new Set<string>();
  if (!document?.scenes) return {invoiceIds, attachmentIds};
  const visit = (node: FormComponentDefinition) => {
    if (node.fieldId) {
      if (node.componentType === INVOICE_COMPONENT) invoiceIds.add(node.fieldId);
      if (node.componentType === ATTACHMENT_COMPONENT) attachmentIds.add(node.fieldId);
    }
    node.children.forEach(visit);
  };
  document.scenes.forEach((scene) => visit(scene.root));
  return {invoiceIds, attachmentIds};
}

/** Renders attachment JSON arrays (`[{id, name, size}]`) as human-readable filenames instead of raw JSON. */
export function formatAttachmentSummary(value: unknown): string {
  if (value == null || value === '') return '—';
  let parsed: unknown = value;
  if (typeof value === 'string') {
    const trimmed = value.trim();
    if (!trimmed) return '—';
    if (!trimmed.startsWith('[') && !trimmed.startsWith('{')) return trimmed;
    try {
      parsed = JSON.parse(trimmed);
    } catch {
      return trimmed;
    }
  }
  const items = Array.isArray(parsed) ? parsed : typeof parsed === 'object' && parsed !== null ? [parsed] : [];
  if (items.length === 0) return '—';
  const names = items
    .map((item) => {
      if (typeof item === 'string') return item.trim();
      if (typeof item === 'object' && item !== null) {
        const obj = item as Record<string, unknown>;
        return String(obj.name ?? obj.originalFileName ?? obj.fileName ?? obj.title ?? obj.id ?? '').trim();
      }
      return '';
    })
    .filter(Boolean);
  if (names.length === 0) return '—';
  return names.length === 1 ? names[0] : `${names[0]} 等 ${names.length} 个附件`;
}

/** Presentation only: the authorized server schema still owns visibility, query fields and paging. */
export function referenceColumns(
  document: ApplicationFormDocument,
  actionsDisabled = false,
): Record<string, SimpleTableColumnOverride<RecordRow>> {
  const overrides: Record<string, SimpleTableColumnOverride<RecordRow>> = Object.fromEntries(
    document.fields
      .filter((field) => field.reference)
      .map((field) => [
        field.fieldId,
        {
          render: (value: unknown) => (
            <ReferenceActionsScope disabled={actionsDisabled}>
              <FormReferenceValue value={value} relationId={field.reference!.relationId} />
            </ReferenceActionsScope>
          ),
        },
      ]),
  );
  const {invoiceIds, attachmentIds} = collectFormSpecialFieldIds(document);
  for (const fieldId of invoiceIds) {
    if (!overrides[fieldId]) {
      overrides[fieldId] = {
        render: (value: unknown) => formatInvoiceFieldSummary(value),
      };
    }
  }
  for (const fieldId of attachmentIds) {
    if (!overrides[fieldId]) {
      overrides[fieldId] = {
        render: (value: unknown) => formatAttachmentSummary(value),
      };
    }
  }
  return overrides;
}
