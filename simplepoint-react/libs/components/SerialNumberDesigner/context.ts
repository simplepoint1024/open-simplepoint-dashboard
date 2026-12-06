import {createContext, useContext} from 'react';
import type {SerialNumberRule} from '../../shared/numbering/serialNumber';

export type PublishedSerialRule = {detailId: string | null; fieldId: string; rule: SerialNumberRule};
export type NumberingSettings = {
  timeZones: readonly string[];
  businessZone: string;
  published: readonly PublishedSerialRule[];
  publicationUnknown?: boolean;
};
export const NumberingContext = createContext<NumberingSettings>({timeZones: ['UTC'], businessZone: 'UTC', published: []});

export function useNumberingField(fieldId: string, detailId?: string) {
  const {published, publicationUnknown} = useContext(NumberingContext);
  const installed = published.find(item => item.fieldId === fieldId && (item.detailId ?? null) === (detailId ?? null));
  return {installed: installed?.rule, unknown: !!publicationUnknown};
}
