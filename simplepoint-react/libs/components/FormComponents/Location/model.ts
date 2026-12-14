export const LOCATION_COMPONENT = 'field.location';

export type LocationCoordinateSystem = 'GCJ02' | 'WGS84';
export type LocationSource = 'GPS' | 'NETWORK' | 'FUSED' | 'MANUAL';

export type LocationFieldValue = {
  latitude: number;
  longitude: number;
  accuracyMeters: number;
  coordinateSystem: LocationCoordinateSystem;
  address?: string | null;
  poiName?: string | null;
  source?: LocationSource;
  isMockDetected?: boolean;
};

export function initializeLocationComponent<T extends {properties: Record<string, {kind: string; value?: string | null}>}>(node: T): T {
  return {
    ...node,
    properties: {
      ...node.properties,
      allowManualAdjust: node.properties.allowManualAdjust ?? {kind: 'BOOLEAN', value: 'false'},
      maxAdjustRadiusMeters: node.properties.maxAdjustRadiusMeters ?? {kind: 'INTEGER', value: '0'},
      requireAccuracyMeters: node.properties.requireAccuracyMeters ?? {kind: 'INTEGER', value: '100'},
      rejectMockLocation: node.properties.rejectMockLocation ?? {kind: 'BOOLEAN', value: 'true'},
    },
  };
}

export function parseLocationValue(raw: unknown): LocationFieldValue | null {
  let obj: Record<string, unknown> | null = null;
  if (raw && typeof raw === 'object' && !Array.isArray(raw)) {
    obj = raw as Record<string, unknown>;
  } else if (typeof raw === 'string' && raw.trim()) {
    try {
      const parsed = JSON.parse(raw);
      if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
        obj = parsed as Record<string, unknown>;
      }
    } catch {
      obj = null;
    }
  }
  if (!obj) return null;
  const lat = Number(obj.latitude);
  const lng = Number(obj.longitude);
  const acc = Number(obj.accuracyMeters);
  if (!Number.isFinite(lat) || !Number.isFinite(lng) || !Number.isFinite(acc)) return null;
  const crs: LocationCoordinateSystem = obj.coordinateSystem === 'WGS84' ? 'WGS84' : 'GCJ02';
  const source: LocationSource = obj.source === 'GPS' || obj.source === 'NETWORK' || obj.source === 'MANUAL'
    ? obj.source
    : 'FUSED';
  return {
    latitude: lat,
    longitude: lng,
    accuracyMeters: acc,
    coordinateSystem: crs,
    address: typeof obj.address === 'string' ? obj.address : null,
    poiName: typeof obj.poiName === 'string' ? obj.poiName : null,
    source,
    isMockDetected: obj.isMockDetected === true,
  };
}

export function formatLocationSummary(raw: unknown): string {
  const loc = parseLocationValue(raw);
  if (!loc) return '—';
  const label = loc.poiName || loc.address;
  const coords = `${loc.latitude.toFixed(6)}, ${loc.longitude.toFixed(6)} (${loc.coordinateSystem})`;
  return label ? `${label} · ${coords}` : coords;
}
