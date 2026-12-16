const getListUi = (property: unknown): Record<string, unknown> | undefined => {
  if (!property || typeof property !== 'object' || Array.isArray(property)) return undefined;
  const xui = (property as Record<string, unknown>)['x-ui'];
  return xui && typeof xui === 'object' && !Array.isArray(xui) ? (xui as Record<string, unknown>) : undefined;
};

/** Only the visible field identifiers define column-preference initialization, not translated labels. */
export function visibleKeySignature(properties: Record<string, unknown>): string {
  const keys = Object.keys(properties), visible: string[] = [];
  let declared = false;
  for (const key of keys) {
    const raw = getListUi(properties[key])?.['x-list-visible'];
    const flag = raw === true || raw === 1 || raw === 'true' || raw === '1' ? true
      : raw === false || raw === 0 || raw === 'false' || raw === '0' ? false : undefined;
    if (flag !== undefined) {declared = true; if (flag) visible.push(key);}
  }
  return JSON.stringify(declared ? visible : keys);
}

/** A saved preference can choose an available column, never revive a server-excluded one. */
export function isListColumnVisible(available: boolean, property: unknown, saved?: boolean): boolean {
  return available && (saved ?? (getListUi(property)?.['x-list-default-visible'] !== false));
}
