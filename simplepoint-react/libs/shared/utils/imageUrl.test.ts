import {describe, expect, it} from 'vitest';
import {optimizedImageUrl} from './imageUrl.ts';

describe('optimizedImageUrl', () => {
  it('returns undefined for null, undefined, empty, whitespace, or non-string inputs', () => {
    expect(optimizedImageUrl(undefined)).toBeUndefined();
    expect(optimizedImageUrl(null)).toBeUndefined();
    expect(optimizedImageUrl('')).toBeUndefined();
    expect(optimizedImageUrl('   \t\n  ')).toBeUndefined();
    expect(optimizedImageUrl(123 as unknown as string)).toBeUndefined();
  });

  it('appends a clamped width hint only to platform object-storage image paths', () => {
    expect(optimizedImageUrl('/common/object-storage/images/abc-123')).toBe(
      '/common/object-storage/images/abc-123?w=128',
    );
    expect(optimizedImageUrl('  /common/object-storage/images/abc-123  ', 256)).toBe(
      '/common/object-storage/images/abc-123?w=256',
    );
    expect(optimizedImageUrl('/common/object-storage/images/abc-123', 64.6)).toBe(
      '/common/object-storage/images/abc-123?w=65',
    );
    // Clamps below minimum 32 and above maximum 512
    expect(optimizedImageUrl('/common/object-storage/images/abc-123', 10)).toBe(
      '/common/object-storage/images/abc-123?w=32',
    );
    expect(optimizedImageUrl('/common/object-storage/images/abc-123', 2000)).toBe(
      '/common/object-storage/images/abc-123?w=512',
    );

    // Uses '&' when existing query params are present without 'w'
    expect(optimizedImageUrl('/common/object-storage/images/abc-123?v=2', 96)).toBe(
      '/common/object-storage/images/abc-123?v=2&w=96',
    );

    // Preserves existing 'w' query param untouched
    expect(optimizedImageUrl('/common/object-storage/images/abc-123?w=64', 128)).toBe(
      '/common/object-storage/images/abc-123?w=64',
    );
    expect(optimizedImageUrl('/common/object-storage/images/abc-123?v=2&w=64', 128)).toBe(
      '/common/object-storage/images/abc-123?v=2&w=64',
    );
  });

  it('returns non-object-storage URLs trimmed without appending width parameters', () => {
    expect(optimizedImageUrl(' /svg.svg ', 128)).toBe('/svg.svg');
    expect(optimizedImageUrl('https://cdn.example/avatar.png', 128)).toBe('https://cdn.example/avatar.png');
    expect(optimizedImageUrl('data:image/png;base64,AAAA', 128)).toBe('data:image/png;base64,AAAA');
  });
});
