import type {DesignDocument, FormPrintOrientation, FormPrintPaperSize, FormPrintTemplate} from './contracts.ts';

export const PRINT_HEADER_TITLE_MAX = 120;
export const PRINT_SUBTITLE_MAX = 200;
export const PRINT_WATERMARK_MAX = 80;
export const PRINT_FOOTER_NOTE_MAX = 500;
export const PRINT_SIGNATURE_MAX_COUNT = 8;
export const PRINT_SIGNATURE_LABEL_MAX = 60;
export const DEFAULT_SIGNATURE_PRESET: readonly string[] = ['制单人', '审核人', '批准人'];

const LOGO_OBJECT_ID_PATTERN = /^[A-Za-z0-9][A-Za-z0-9_.:-]{0,127}$/;

export const DEFAULT_PRINT_TEMPLATE: FormPrintTemplate = {
  enabled: false,
  paperSize: 'A4',
  orientation: 'PORTRAIT',
  showQrCode: false,
  signatureLabels: [],
  hiddenFieldIds: [],
};

export type PrintTemplateIssue =
  | 'paperSize'
  | 'orientation'
  | 'headerTitle'
  | 'subtitle'
  | 'logoObjectId'
  | 'watermarkText'
  | 'footerNote'
  | 'signatureCount'
  | 'signatureLabel'
  | 'hiddenFieldIds';

/** Matches Java String.codePointCount(0, s.length()) for surrogate-pair-safe bounds. */
export function codePointLength(value: string): number {
  return Array.from(value).length;
}

export function isValidLogoObjectId(value: string): boolean {
  const trimmed = value.trim();
  return Boolean(trimmed) && !trimmed.includes('..') && LOGO_OBJECT_ID_PATTERN.test(trimmed);
}

function optionalText(value: string | null | undefined): string | undefined {
  if (typeof value !== 'string') return undefined;
  return value.trim() ? value : undefined;
}

function compareCodeUnits(left: string, right: string): number {
  return left < right ? -1 : left > right ? 1 : 0;
}

/** Validates a print template against the exact server FormDocumentValidator contract. */
export function validatePrintTemplate(
  template: FormPrintTemplate,
  validFieldIds: ReadonlySet<string>,
): PrintTemplateIssue[] {
  const issues: PrintTemplateIssue[] = [];
  if (template.paperSize !== 'A4' && template.paperSize !== 'LETTER') {
    issues.push('paperSize');
  }
  if (template.orientation !== 'PORTRAIT' && template.orientation !== 'LANDSCAPE') {
    issues.push('orientation');
  }
  if (template.headerTitle != null && codePointLength(template.headerTitle) > PRINT_HEADER_TITLE_MAX) {
    issues.push('headerTitle');
  }
  if (template.subtitle != null && codePointLength(template.subtitle) > PRINT_SUBTITLE_MAX) {
    issues.push('subtitle');
  }
  if (template.logoObjectId != null && template.logoObjectId !== '' && !isValidLogoObjectId(template.logoObjectId)) {
    issues.push('logoObjectId');
  }
  if (template.watermarkText != null && codePointLength(template.watermarkText) > PRINT_WATERMARK_MAX) {
    issues.push('watermarkText');
  }
  if (template.footerNote != null && codePointLength(template.footerNote) > PRINT_FOOTER_NOTE_MAX) {
    issues.push('footerNote');
  }
  const labels = template.signatureLabels ?? [];
  if (labels.length > PRINT_SIGNATURE_MAX_COUNT) {
    issues.push('signatureCount');
  }
  if (labels.some((item) => !item.trim() || codePointLength(item) > PRINT_SIGNATURE_LABEL_MAX)) {
    issues.push('signatureLabel');
  }
  const hidden = template.hiddenFieldIds ?? [];
  if (new Set(hidden).size !== hidden.length || hidden.some((id) => !validFieldIds.has(id))) {
    issues.push('hiddenFieldIds');
  }
  return issues;
}

/** Produces a canonical backend-compatible FormPrintTemplate omitting empty optional fields. */
export function normalizePrintTemplate(
  template: FormPrintTemplate,
  validFieldIds: ReadonlySet<string>,
): FormPrintTemplate {
  const paperSize: FormPrintPaperSize = template.paperSize === 'LETTER' ? 'LETTER' : 'A4';
  const orientation: FormPrintOrientation = template.orientation === 'LANDSCAPE' ? 'LANDSCAPE' : 'PORTRAIT';
  const headerTitle = optionalText(template.headerTitle);
  const subtitle = optionalText(template.subtitle);
  const rawLogo = template.logoObjectId?.trim();
  const logoObjectId = rawLogo && isValidLogoObjectId(rawLogo) ? rawLogo : undefined;
  const watermarkText = optionalText(template.watermarkText);
  const footerNote = optionalText(template.footerNote);
  const signatureLabels = (template.signatureLabels ?? [])
    .map((item) => item.trim())
    .filter(Boolean)
    .slice(0, PRINT_SIGNATURE_MAX_COUNT);
  const hiddenFieldIds = Array.from(
    new Set((template.hiddenFieldIds ?? []).filter((id) => validFieldIds.has(id))),
  ).sort(compareCodeUnits);

  return {
    enabled: Boolean(template.enabled),
    paperSize,
    orientation,
    ...(headerTitle ? {headerTitle} : {}),
    ...(subtitle ? {subtitle} : {}),
    ...(logoObjectId ? {logoObjectId} : {}),
    showQrCode: Boolean(template.showQrCode),
    ...(watermarkText ? {watermarkText} : {}),
    ...(signatureLabels.length ? {signatureLabels} : {}),
    ...(footerNote ? {footerNote} : {}),
    ...(hiddenFieldIds.length ? {hiddenFieldIds} : {}),
  };
}

/** Immutably updates or removes printTemplate without manufacturing absent legacy metadata. */
export function updateDocumentPrintTemplate(
  document: DesignDocument,
  nextTemplate: FormPrintTemplate | undefined,
): DesignDocument {
  if (!nextTemplate) {
    const copy = {...document};
    delete copy.printTemplate;
    return copy;
  }
  const validFieldIds = new Set(document.fields.map((field) => field.fieldId));
  return {
    ...document,
    printTemplate: normalizePrintTemplate(nextTemplate, validFieldIds),
  };
}
