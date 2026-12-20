import {createContext} from 'react';

export type InvoiceSiblingUpdater = {
  /** Updates sibling numeric/amount fields in the same form record or detail row. */
  updateSiblingFields?: (patch: Record<string, unknown>) => void;
  /**
   * Atomically updates both the owning invoice field and its auto-filled sibling fields
   * in a single state commit so RJSF's async onChange cannot overwrite the sibling patch.
   */
  updateFieldAndSiblings?: (fieldId: string, fieldValue: unknown, siblingPatch: Record<string, unknown>) => void;
  /** Appends generated detail rows into a target owned detail table and recalculates parent totals. */
  appendDetailRows?: (detailId: string, rows: Array<Record<string, unknown>>) => number;
};

export const InvoiceSiblingUpdateContext = createContext<InvoiceSiblingUpdater>({});
