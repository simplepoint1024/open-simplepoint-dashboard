import assert from 'node:assert/strict';
import test from 'node:test';
import {
  BUNDLE_FORMAT_VERSION,
  buildImportCommand,
  bundleExportUrl,
  bundleFileName,
  bundleImportUrl,
  bundlePreviewUrl,
  parseBundleText,
} from './bundle.ts';

const validBundle = () => ({
  formatVersion: BUNDLE_FORMAT_VERSION,
  source: 'DRAFT',
  exportedAt: '2026-12-10T00:00:00Z',
  checksum: 'a'.repeat(64),
  application: {
    name: 'Generic Ticket App',
    navigationGroup: true,
  },
  pages: [
    {pageKey: 'main', name: 'Home', kind: 'MAIN', sortOrder: 0, formCode: 'ticket_form'},
  ],
  forms: [
    {code: 'ticket_form', name: 'Ticket Form', document: {contractVersion: '1.0'}},
  ],
  rebindItems: [],
});

test('bundle URLs and filenames sanitize unsafe path characters', () => {
  assert.equal(bundleExportUrl('app/1', 'PUBLISHED'), '/app/applications/app%2F1/bundle?source=PUBLISHED');
  assert.equal(bundlePreviewUrl(), '/app/applications/bundles/preview');
  assert.equal(bundleImportUrl(), '/app/applications/bundles/import');
  assert.equal(bundleFileName('  通用工单 / v1: 测试  ', 'DRAFT'), '通用工单-v1-测试-draft.bundle.json');
  assert.equal(bundleFileName('///', 'PUBLISHED'), 'application-published.bundle.json');
});

test('parseBundleText validates format version, structure and JSON syntax', () => {
  assert.deepEqual(parseBundleText('   '), {ok: false, reason: 'empty'});
  assert.deepEqual(parseBundleText('{not-json'), {ok: false, reason: 'invalidJson'});
  assert.deepEqual(parseBundleText('[]'), {ok: false, reason: 'invalidFormat'});
  assert.deepEqual(
    parseBundleText(JSON.stringify({...validBundle(), formatVersion: 'simplepoint.app.bundle/v2'})),
    {ok: false, reason: 'unsupportedVersion'},
  );
  assert.deepEqual(
    parseBundleText(JSON.stringify({...validBundle(), checksum: ''})),
    {ok: false, reason: 'invalidFormat'},
  );

  const parsed = parseBundleText(JSON.stringify(validBundle()));
  assert.equal(parsed.ok, true);
  if (parsed.ok) {
    assert.equal(parsed.bundle.application.name, 'Generic Ticket App');
    assert.deepEqual(parsed.bundle.rebindItems, []);
  }
});

test('buildImportCommand omits blank overrides and aligns name with nameLocalization', () => {
  const bundle = validBundle();
  assert.deepEqual(buildImportCommand(bundle, {}), {bundle});
  assert.deepEqual(
    buildImportCommand(bundle, {
      name: 'ignored',
      nameLocalization: {defaultValue: 'Imported App', defaultLocale: 'en-US', translations: {'zh-CN': '导入应用'}},
      description: 'Draft copy',
      navigationGroup: false,
    }),
    {
      bundle,
      overrides: {
        name: 'Imported App',
        nameLocalization: {defaultValue: 'Imported App', defaultLocale: 'en-US', translations: {'zh-CN': '导入应用'}},
        description: 'Draft copy',
        navigationGroup: false,
      },
    },
  );
});
