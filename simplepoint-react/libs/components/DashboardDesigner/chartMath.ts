import {formatMetricNumber, type BreakdownBucket} from './types.ts';

export interface TreemapInputItem {
  bucket: BreakdownBucket;
  val: number;
  color: string;
}

export interface TreemapRect {
  bucket: BreakdownBucket;
  x: number;
  y: number;
  w: number;
  h: number;
  color: string;
}

export function bucketValue(bucket: BreakdownBucket): number {
  const n = Number(bucket.value ?? bucket.count ?? 0);
  return Number.isFinite(n) ? n : 0;
}

export function truncateLabel(label: string, maxLen = 8): string {
  return label.length > maxLen ? `${label.slice(0, maxLen - 1)}…` : label;
}

export function formatWithUnit(value: number | string | null | undefined, unit?: string | null): string {
  return `${formatMetricNumber(value)}${unit ? ` ${unit}` : ''}`;
}

export function layoutTreemap(
  items: TreemapInputItem[],
  x: number,
  y: number,
  w: number,
  h: number,
): TreemapRect[] {
  if (!items.length || w <= 0 || h <= 0) return [];
  if (items.length === 1) {
    return [{bucket: items[0].bucket, x, y, w, h, color: items[0].color}];
  }
  const total = items.reduce((s, item) => s + item.val, 0);
  if (total <= 0) return [];
  let running = 0;
  let split = 1;
  for (let i = 0; i < items.length - 1; i++) {
    running += items[i].val;
    split = i + 1;
    if (running >= total / 2) break;
  }
  const leftItems = items.slice(0, split);
  const rightItems = items.slice(split);
  const leftRatio = leftItems.reduce((s, i) => s + i.val, 0) / total;
  if (w >= h) {
    const leftW = w * leftRatio;
    return [
      ...layoutTreemap(leftItems, x, y, leftW, h),
      ...layoutTreemap(rightItems, x + leftW, y, w - leftW, h),
    ];
  }
  const topH = h * leftRatio;
  return [
    ...layoutTreemap(leftItems, x, y, w, topH),
    ...layoutTreemap(rightItems, x, y + topH, w, h - topH),
  ];
}
