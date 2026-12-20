import test from 'node:test';
import assert from 'node:assert/strict';
import {
  codePointLength,
  isValidLogoObjectId,
  normalizePrintTemplate,
  updateDocumentPrintTemplate,
  validatePrintTemplate,
} from './printTemplate.ts';
import {sameDesignDocument} from './draftState.ts';

const baseDoc = {
  contractVersion: '1',
  fields: [
    {fieldId: 'title', label: '标题', type: 'STRING', storageMode: 'STORED', storageRequired: false, submitRequired: true, choices: []},
    {fieldId: 'secret', label: '内部备注', type: 'TEXT', storageMode: 'STORED', storageRequired: false, submitRequired: false, choices: []},
  ],
  indexes: [],
  scenes: [],
  rules: [],
};

test('preserves absent printTemplate on legacy documents and supports clean reset', () => {
  const updated = updateDocumentPrintTemplate(baseDoc, {
    enabled: true,
    paperSize: 'A4',
    orientation: 'PORTRAIT',
    headerTitle: '采购申请单',
    showQrCode: true,
    signatureLabels: ['制单人', '审核人'],
    hiddenFieldIds: ['title', 'secret', 'title', 'unknown'],
  });
  assert.equal('printTemplate' in baseDoc, false);
  assert.deepEqual(updated.printTemplate?.hiddenFieldIds, ['secret', 'title']);
  assert.deepEqual(updated.printTemplate?.signatureLabels, ['制单人', '审核人']);

  const reset = updateDocumentPrintTemplate(updated, undefined);
  assert.equal('printTemplate' in reset, false);
  assert.equal(sameDesignDocument(baseDoc, reset), true);
});

test('sameDesignDocument treats server-canonicalized printTemplate as identical', () => {
  const local = {
    ...baseDoc,
    printTemplate: {
      enabled: true,
      paperSize: 'A4',
      orientation: 'LANDSCAPE',
      headerTitle: '审批单',
      showQrCode: false,
      signatureLabels: [],
      hiddenFieldIds: ['title', 'secret'],
    },
  };
  const remote = {
    ...baseDoc,
    printTemplate: {
      enabled: true,
      paperSize: 'A4',
      orientation: 'LANDSCAPE',
      headerTitle: '审批单',
      showQrCode: false,
      hiddenFieldIds: ['secret', 'title'],
    },
  };
  assert.equal(sameDesignDocument(local, remote), true);
});

test('validates code-point limits, safe logo ids, signature bounds, and unknown hidden fields', () => {
  const validIds = new Set(['title', 'secret']);
  assert.equal(codePointLength('🔒'.repeat(80)), 80);
  assert.equal(isValidLogoObjectId('logo-2026_01.png'), true);
  assert.equal(isValidLogoObjectId('../secret'), false);
  assert.equal(isValidLogoObjectId('javascript:alert(1)'), false);

  assert.deepEqual(
    validatePrintTemplate(
      {
        enabled: true,
        paperSize: 'LETTER',
        orientation: 'LANDSCAPE',
        headerTitle: '标'.repeat(120),
        subtitle: '副'.repeat(200),
        logoObjectId: 'logo_01',
        showQrCode: true,
        watermarkText: '🔒'.repeat(80),
        signatureLabels: ['S1', 'S2', 'S3', 'S4', 'S5', 'S6', 'S7', 'S8'],
        footerNote: '注'.repeat(500),
        hiddenFieldIds: ['title'],
      },
      validIds,
    ),
    [],
  );

  const issues = validatePrintTemplate(
    {
      enabled: true,
      paperSize: 'A4',
      orientation: 'PORTRAIT',
      headerTitle: '标'.repeat(121),
      watermarkText: '🔒'.repeat(81),
      logoObjectId: '../bad',
      showQrCode: false,
      signatureLabels: ['   '],
      hiddenFieldIds: ['missing'],
    },
    validIds,
  );
  assert.ok(issues.includes('headerTitle'));
  assert.ok(issues.includes('watermarkText'));
  assert.ok(issues.includes('logoObjectId'));
  assert.ok(issues.includes('signatureLabel'));
  assert.ok(issues.includes('hiddenFieldIds'));

  const normalized = normalizePrintTemplate(
    {
      enabled: true,
      paperSize: 'A4',
      orientation: 'PORTRAIT',
      headerTitle: '   ',
      logoObjectId: '../bad',
      showQrCode: false,
      signatureLabels: [' 制单人 ', '   ', '审核人'],
      hiddenFieldIds: ['title', 'missing'],
    },
    validIds,
  );
  assert.equal(normalized.headerTitle, undefined);
  assert.equal(normalized.logoObjectId, undefined);
  assert.deepEqual(normalized.signatureLabels, ['制单人', '审核人']);
  assert.deepEqual(normalized.hiddenFieldIds, ['title']);
});
