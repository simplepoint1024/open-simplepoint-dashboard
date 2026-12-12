import assert from 'node:assert/strict';
import test from 'node:test';
import {optimizedImageUrl} from './imageUrl.ts';

test('optimizedImageUrl appends bounded width only to object-storage image paths', () => {
  assert.equal(optimizedImageUrl(undefined), undefined);
  assert.equal(optimizedImageUrl('   '), undefined);
  assert.equal(
    optimizedImageUrl('/common/object-storage/images/abc-123', 128),
    '/common/object-storage/images/abc-123?w=128',
  );
  assert.equal(
    optimizedImageUrl('/common/object-storage/images/abc-123?w=64', 128),
    '/common/object-storage/images/abc-123?w=64',
  );
  assert.equal(
    optimizedImageUrl('/common/object-storage/images/abc-123', 10),
    '/common/object-storage/images/abc-123?w=32',
  );
  assert.equal(
    optimizedImageUrl('/common/object-storage/images/abc-123', 2000),
    '/common/object-storage/images/abc-123?w=512',
  );
  assert.equal(optimizedImageUrl('/svg.svg', 128), '/svg.svg');
  assert.equal(optimizedImageUrl('https://cdn.example/avatar.png', 128), 'https://cdn.example/avatar.png');
});
