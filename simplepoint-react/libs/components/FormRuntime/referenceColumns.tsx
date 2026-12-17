import type {ApplicationFormDocument, FormComponentDefinition} from './contracts';
import type {RecordRow} from './recordTableModel';
import type {SimpleTableColumnOverride} from '../SimpleTable/types';
import FormReferenceValue from '../FormComponents/Reference/Value';
import {ReferenceActionsScope} from '../FormComponents/Reference/NavigationContext';
import {formatInvoiceFieldSummary, INVOICE_COMPONENT} from '../FormComponents/Invoice/model';

function collectInvoiceFieldIds(document: ApplicationFormDocument): Set<string> {
  const ids = new Set<string>();
  const visit = (node: FormComponentDefinition) => {
    if (node.componentType === INVOICE_COMPONENT && node.fieldId) ids.add(node.fieldId);
    node.children.forEach(visit);
  };
  document.scenes.forEach((scene) => visit(scene.root));
  return ids;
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
  for (const fieldId of collectInvoiceFieldIds(document)) {
    if (!overrides[fieldId]) {
      overrides[fieldId] = {
        render: (value: unknown) => formatInvoiceFieldSummary(value),
      };
    }
  }
  return overrides;
}
