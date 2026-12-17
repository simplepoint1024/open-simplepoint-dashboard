import {createContext} from 'react';

export type InvoiceSiblingUpdater = {
  /** Updates sibling numeric/amount fields in the same form record or detail row. */
  updateSiblingFields?: (patch: Record<string, unknown>) => void;
};

export const InvoiceSiblingUpdateContext = createContext<InvoiceSiblingUpdater>({});
