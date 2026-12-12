const OBJECT_STORAGE_IMAGE_PREFIX = '/common/object-storage/images/';

/**
 * Appends a bounded thumbnail width hint for platform object-storage images so avatars and
 * compact logos never download multi-megabyte originals.
 */
export function optimizedImageUrl(url: string | null | undefined, width = 128): string | undefined {
  if (!url || typeof url !== 'string') return undefined;
  const trimmed = url.trim();
  if (!trimmed) return undefined;
  const normalizedWidth = Math.max(32, Math.min(512, Math.round(width)));
  if (trimmed.startsWith(OBJECT_STORAGE_IMAGE_PREFIX)) {
    if (/[?&]w=/.test(trimmed)) return trimmed;
    const sep = trimmed.includes('?') ? '&' : '?';
    return `${trimmed}${sep}w=${normalizedWidth}`;
  }
  return trimmed;
}
