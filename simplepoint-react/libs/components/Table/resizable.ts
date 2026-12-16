import {
  MAX_TABLE_COLUMN_WIDTH,
  MIN_TABLE_COLUMN_WIDTH,
  type ColumnSetting,
} from './settings.ts';

export const clampColumnWidth = (
  width: number,
  min = MIN_TABLE_COLUMN_WIDTH,
  max = MAX_TABLE_COLUMN_WIDTH,
): number => {
  if (!Number.isFinite(width)) return min;
  return Math.max(min, Math.min(max, Math.round(width)));
};

export const computeResizedWidth = (
  startWidth: number,
  deltaX: number,
  min = MIN_TABLE_COLUMN_WIDTH,
  max = MAX_TABLE_COLUMN_WIDTH,
): number => clampColumnWidth(startWidth + deltaX, min, max);

export const parseColumnPixelWidth = (width: unknown): number | undefined => {
  if (typeof width === 'number' && Number.isFinite(width) && width > 0) {
    return width;
  }
  if (typeof width !== 'string') return undefined;
  const matched = width.trim().match(/^(\d+(?:\.\d+)?)px$/);
  if (!matched) return undefined;
  const parsed = Number(matched[1]);
  return Number.isFinite(parsed) && parsed > 0 ? parsed : undefined;
};

export const estimateTableScrollX = (
  columns: ReadonlyArray<{width?: number | string}>,
  fallbackColumnWidth = 150,
  extraWidth = 48,
): number => {
  const total = columns.reduce(
    (sum, column) => sum + (parseColumnPixelWidth(column.width) ?? fallbackColumnWidth),
    extraWidth,
  );
  return Math.max(240, Math.round(total));
};

export const applyColumnWidth = (
  settings: ReadonlyArray<ColumnSetting>,
  key: string,
  width: number,
): ColumnSetting[] => {
  const clamped = clampColumnWidth(width);
  return settings.map((item) => (
    item.key === key ? {...item, width: clamped} : item
  ));
};
