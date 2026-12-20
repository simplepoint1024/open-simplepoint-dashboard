import test from 'node:test';
import assert from 'node:assert/strict';
import {generateQrCode} from './qrCode.ts';

function assertFinderAt(modules, top, left) {
  for (let dy = 0; dy < 7; dy += 1) {
    for (let dx = 0; dx < 7; dx += 1) {
      const border = dx === 0 || dx === 6 || dy === 0 || dy === 6;
      const core = dx >= 2 && dx <= 4 && dy >= 2 && dy <= 4;
      assert.equal(modules[top + dy][left + dx], border || core, `finder mismatch at (${top + dy},${left + dx})`);
    }
  }
}

test('generates deterministic ISO QR code with valid finder, timing, dark module, and SVG path', () => {
  const first = generateQrCode('https://example.com/#/app/runtime/app-1/page-1?recordId=rec-123');
  const second = generateQrCode('https://example.com/#/app/runtime/app-1/page-1?recordId=rec-123');
  assert.deepEqual(first, second);
  assert.equal(first.size, 17 + 4 * first.version);
  assertFinderAt(first.modules, 0, 0);
  assertFinderAt(first.modules, 0, first.size - 7);
  assertFinderAt(first.modules, first.size - 7, 0);
  assert.equal(first.modules[first.size - 8][8], true);
  for (let i = 8; i < first.size - 8; i += 1) {
    assert.equal(first.modules[6][i], i % 2 === 0);
    assert.equal(first.modules[i][6], i % 2 === 0);
  }
  assert.ok(first.svgPath.startsWith('M0 0h7v1h-7z'));
});

test('handles short, UTF-8, and long payloads across versions 1 to 10 without throwing', () => {
  const short = generateQrCode('REC-01');
  assert.equal(short.version, 1);
  assert.equal(short.size, 21);

  const longUrl =
    'https://erp.company.example.com/#/app/runtime/11111111-2222-3333-4444-555555555555/66666666-7777-8888-9999-aaaaaaaaaaaa?recordId=bbbbbbbb-cccc-dddd-eeee-ffffffffffff';
  const medium = generateQrCode(longUrl);
  assert.ok(medium.version >= 7 && medium.version <= 10);
  assertFinderAt(medium.modules, 0, 0);
  assertFinderAt(medium.modules, 0, medium.size - 7);
  assertFinderAt(medium.modules, medium.size - 7, 0);

  const utf8 = generateQrCode('单据编号:PO-2026-0001');
  assert.ok(utf8.svgPath.length > 0);
});
