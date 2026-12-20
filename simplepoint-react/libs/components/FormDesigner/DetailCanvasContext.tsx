import {createContext} from 'react';

export type SelectedDetailField = {
  detailId: string;
  fieldId: string;
  componentId: string;
};

export type DetailCanvasController = {
  selectedDetailField?: SelectedDetailField;
  disabled: boolean;
  onSelectDetailField: (target: SelectedDetailField) => void;
  onAddDetailField: (detailId: string, componentId: string) => void;
};

/** Bridges detail table canvas preview clicks to the right-side property inspector without breaking preview signatures. */
export const DetailCanvasContext = createContext<DetailCanvasController | undefined>(undefined);
