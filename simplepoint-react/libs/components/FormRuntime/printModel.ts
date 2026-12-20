import type {
  ApplicationFormRuntimeView,
  FormFieldDefinition,
  FormPrintOrientation,
  FormPrintPaperSize,
} from './contracts.ts';
import {QR_MAX_UTF8_BYTES} from './qrCode.ts';

const SAFE_LOGO_OBJECT_ID = /^[A-Za-z0-9][A-Za-z0-9_.:-]{0,127}$/;

export type ResolvedPrintConfig = {
  customEnabled: boolean;
  paperSize: FormPrintPaperSize;
  orientation: FormPrintOrientation;
  headerTitle: string;
  subtitle?: string;
  logoObjectId?: string;
  logoContentPath?: string;
  showQrCode: boolean;
  watermarkText?: string;
  signatureLabels: string[];
  footerNote?: string;
  hiddenFieldIds: ReadonlySet<string>;
  qrPayload: string;
};

export function isSafeLogoObjectId(value: string | null | undefined): value is string {
  if (!value) return false;
  const trimmed = value.trim();
  return Boolean(trimmed) && !trimmed.includes('..') && SAFE_LOGO_OBJECT_ID.test(trimmed);
}

export function buildRecordQrPayload(
  descriptor: Pick<ApplicationFormRuntimeView, 'applicationId' | 'pageId'>,
  recordId: string,
  origin?: string,
): string {
  const hashRoute = `#/app/runtime/${encodeURIComponent(descriptor.applicationId)}/${encodeURIComponent(descriptor.pageId)}?recordId=${encodeURIComponent(recordId)}`;
  const fullUrl = origin ? `${origin.replace(/\/+$/, '')}/${hashRoute}` : hashRoute;
  if (new TextEncoder().encode(fullUrl).length <= QR_MAX_UTF8_BYTES) {
    return fullUrl;
  }
  return `sp:record:${descriptor.applicationId}/${descriptor.pageId}/${recordId}`;
}

export function resolvePrintConfig(
  descriptor: Pick<ApplicationFormRuntimeView, 'applicationId' | 'pageId' | 'pageName' | 'formName' | 'document'>,
  recordId: string,
  origin?: string,
): ResolvedPrintConfig {
  const template = descriptor.document.printTemplate;
  const customEnabled = Boolean(template?.enabled);
  const fallbackTitle = descriptor.pageName || descriptor.formName;

  if (!customEnabled || !template) {
    return {
      customEnabled: false,
      paperSize: 'A4',
      orientation: 'PORTRAIT',
      headerTitle: fallbackTitle,
      showQrCode: false,
      signatureLabels: [],
      hiddenFieldIds: new Set<string>(),
      qrPayload: buildRecordQrPayload(descriptor, recordId, origin),
    };
  }

  const paperSize: FormPrintPaperSize = template.paperSize === 'LETTER' ? 'LETTER' : 'A4';
  const orientation: FormPrintOrientation = template.orientation === 'LANDSCAPE' ? 'LANDSCAPE' : 'PORTRAIT';
  const logoObjectId = isSafeLogoObjectId(template.logoObjectId) ? template.logoObjectId.trim() : undefined;
  const signatureLabels = (template.signatureLabels ?? [])
    .map((label) => label.trim())
    .filter(Boolean)
    .slice(0, 8);

  return {
    customEnabled: true,
    paperSize,
    orientation,
    headerTitle: template.headerTitle?.trim() || fallbackTitle,
    subtitle: template.subtitle?.trim() || undefined,
    logoObjectId,
    logoContentPath: logoObjectId
      ? `/common/object-storage/objects/${encodeURIComponent(logoObjectId)}/content`
      : undefined,
    showQrCode: Boolean(template.showQrCode),
    watermarkText: template.watermarkText?.trim() || undefined,
    signatureLabels,
    footerNote: template.footerNote?.trim() || undefined,
    hiddenFieldIds: new Set((template.hiddenFieldIds ?? []).filter(Boolean)),
    qrPayload: buildRecordQrPayload(descriptor, recordId, origin),
  };
}

/** Builds a strictly whitelisted @page CSS rule for browser print and PDF export. */
export function printPageRuleCss(paperSize: FormPrintPaperSize, orientation: FormPrintOrientation): string {
  const sizeToken = paperSize === 'LETTER' ? 'letter' : 'A4';
  const orientationToken = orientation === 'LANDSCAPE' ? 'landscape' : 'portrait';
  return `@page { size: ${sizeToken} ${orientationToken}; margin: 12mm; }`;
}

export function filterPrintableFields(
  fields: readonly FormFieldDefinition[],
  hiddenFieldIds: ReadonlySet<string>,
  invoiceFieldIds: ReadonlySet<string>,
  recordValues: Record<string, unknown> | undefined,
  isInvoiceValue: (value: unknown) => boolean,
): FormFieldDefinition[] {
  return fields.filter(
    (field) =>
      !hiddenFieldIds.has(field.fieldId) &&
      (field.type !== 'JSON' || invoiceFieldIds.has(field.fieldId) || isInvoiceValue(recordValues?.[field.fieldId])),
  );
}
