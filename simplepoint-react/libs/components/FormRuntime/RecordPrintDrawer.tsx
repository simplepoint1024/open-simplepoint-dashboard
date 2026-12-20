import './print.css';
import {useEffect, useMemo, useState, type ReactNode} from 'react';
import {Space, Tag} from 'antd';
import ResourceDrawer from '../ResourceDrawer';
import TableActions from '../Table/Actions';
import FormReferenceValue from '../FormComponents/Reference/Value';
import {ReferenceActionsScope} from '../FormComponents/Reference/NavigationContext';
import {formatInvoiceFieldSummary, INVOICE_COMPONENT, parseInvoiceFieldValue} from '../FormComponents/Invoice/model';
import {request} from '@simplepoint/shared/api/client';
import {formatDateTime, formatTemporal} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import type {ApplicationFormRuntimeView, FormComponentDefinition, FormFieldDefinition} from './contracts';
import type {FormRecord} from './recordTableModel';
import {filterPrintableFields, printPageRuleCss, resolvePrintConfig} from './printModel';
import {generateQrCode} from './qrCode';

type DetailRowPayload = {id?: string; values?: Record<string, unknown>};

const WATERMARK_SLOTS = Array.from({length: 12}, (_, index) => index);

function renderFieldValue(
  field: FormFieldDefinition,
  value: unknown,
  locale: string,
  record: FormRecord,
  yesLabel: string,
  noLabel: string,
): ReactNode {
  if (value == null || value === '') return '—';
  if (field.reference?.relationId) {
    return (
      <ReferenceActionsScope disabled>
        <FormReferenceValue value={value} relationId={field.reference.relationId} />
      </ReferenceActionsScope>
    );
  }
  const identityLabel = record.valueLabels?.[field.fieldId];
  if (
    identityLabel &&
    typeof identityLabel === 'object' &&
    'label' in identityLabel &&
    typeof (identityLabel as {label?: unknown}).label === 'string' &&
    (identityLabel as {label: string}).label
  ) {
    return (identityLabel as {label: string}).label;
  }
  const refSnap = record.referenceSnapshots?.find(
    (snap) => !snap.detailId && snap.fieldId === field.fieldId && snap.label,
  );
  if (refSnap?.label) return refSnap.label;
  if (field.choices?.length) {
    const matched = field.choices.find((option) => String(option.value) === String(value));
    if (matched) return matched.label;
  }
  if (field.type === 'BOOLEAN') {
    return value === true || value === 'true' ? yesLabel : noLabel;
  }
  if (field.type === 'DATE' || field.type === 'DATETIME' || field.type === 'TIME') {
    return formatTemporal(value, {
      locale,
      kind: field.type === 'DATE' ? 'date' : field.type === 'TIME' ? 'time' : 'datetime',
    });
  }
  if (field.type === 'JSON' && parseInvoiceFieldValue(value)) {
    return formatInvoiceFieldSummary(value);
  }
  if (typeof value === 'object') {
    return JSON.stringify(value);
  }
  return String(value);
}

function parseDetailRows(raw: unknown): DetailRowPayload[] {
  if (!Array.isArray(raw)) return [];
  return raw.filter((item): item is DetailRowPayload => Boolean(item) && typeof item === 'object');
}

export default function RecordPrintDrawer({
  descriptor,
  record,
  open,
  onClose,
}: {
  descriptor: ApplicationFormRuntimeView;
  record: FormRecord;
  open: boolean;
  onClose: () => void;
}) {
  const {t, locale} = useI18n();
  const selected = usePageSelected();
  const active = open && selected;
  const [openedAt, setOpenedAt] = useState(() => new Date().toISOString());
  const [logoUrl, setLogoUrl] = useState<string>();

  useEffect(() => {
    if (open) setOpenedAt(new Date().toISOString());
  }, [open, record.id]);

  const origin = typeof window !== 'undefined' ? window.location.origin : undefined;
  const printConfig = useMemo(() => resolvePrintConfig(descriptor, record.id, origin), [descriptor, record.id, origin]);

  // Inject strictly whitelisted @page paper size & orientation CSS while print preview is active.
  useEffect(() => {
    if (!active || typeof document === 'undefined') return;
    const style = document.createElement('style');
    style.dataset.spPrintPage = 'true';
    style.textContent = printPageRuleCss(printConfig.paperSize, printConfig.orientation);
    document.head.appendChild(style);
    return () => {
      style.remove();
    };
  }, [active, printConfig.paperSize, printConfig.orientation]);

  // Load authenticated tenant logo through platform client so tenant/session headers are attached.
  useEffect(() => {
    if (!active || !printConfig.logoContentPath) {
      setLogoUrl(undefined);
      return;
    }
    const controller = new AbortController();
    let objectUrl: string | undefined;
    const loadLogo = async () => {
      try {
        const blob = await request<Blob>(printConfig.logoContentPath!, {
          method: 'GET',
          responseType: 'blob',
          signal: controller.signal,
          notifyOnError: false,
        });
        if (controller.signal.aborted || !blob || blob.size === 0 || !blob.type.startsWith('image/')) {
          return;
        }
        objectUrl = URL.createObjectURL(blob);
        setLogoUrl(objectUrl);
      } catch {
        // Missing or unauthorized logo must never block printing the business document.
        if (!controller.signal.aborted) setLogoUrl(undefined);
      }
    };
    void loadLogo();
    return () => {
      controller.abort();
      if (objectUrl) URL.revokeObjectURL(objectUrl);
    };
  }, [active, printConfig.logoContentPath]);

  const qrMatrix = useMemo(
    () => (printConfig.showQrCode ? generateQrCode(printConfig.qrPayload) : undefined),
    [printConfig.showQrCode, printConfig.qrPayload],
  );

  const printedAt = useMemo(() => formatDateTime(openedAt, locale), [openedAt, locale]);
  const yesLabel = t('app.print.yes', '是');
  const noLabel = t('app.print.no', '否');

  const invoiceFieldIds = useMemo(() => {
    const ids = new Set<string>();
    const visit = (node: FormComponentDefinition) => {
      if (node.componentType === INVOICE_COMPONENT && node.fieldId) ids.add(node.fieldId);
      node.children.forEach(visit);
    };
    descriptor.document.scenes.forEach((scene) => visit(scene.root));
    return ids;
  }, [descriptor.document.scenes]);

  const visibleFields = useMemo(
    () =>
      filterPrintableFields(
        descriptor.document.fields,
        printConfig.hiddenFieldIds,
        invoiceFieldIds,
        record.values,
        (value) => Boolean(parseInvoiceFieldValue(value)),
      ),
    [descriptor.document.fields, printConfig.hiddenFieldIds, invoiceFieldIds, record.values],
  );

  const details = descriptor.document.details ?? [];
  const resolveSystemUser = (key: string) => {
    const labeled = record.systemLabels?.[key];
    if (
      labeled &&
      typeof labeled === 'object' &&
      'label' in labeled &&
      typeof (labeled as {label?: unknown}).label === 'string'
    ) {
      return (labeled as {label: string}).label;
    }
    return record.systemValues?.[key] ? String(record.systemValues[key]) : '—';
  };
  const createdBy = resolveSystemUser('createdBy');
  const updatedBy = resolveSystemUser('updatedBy');
  const createdAt = record.systemValues?.createdAt
    ? formatDateTime(String(record.systemValues.createdAt), locale)
    : '—';
  const updatedAt = record.systemValues?.updatedAt
    ? formatDateTime(String(record.systemValues.updatedAt), locale)
    : '—';

  const layoutFields = useMemo(() => {
    const items: Array<{field: FormFieldDefinition; wide: boolean}> = [];
    let col = 0;
    for (let index = 0; index < visibleFields.length; index++) {
      const field = visibleFields[index];
      const next = visibleFields[index + 1];
      if (field.type === 'TEXT') {
        items.push({field, wide: true});
        col = 0;
      } else if (col === 0 && (!next || next.type === 'TEXT')) {
        items.push({field, wide: true});
        col = 0;
      } else {
        items.push({field, wide: false});
        col = col === 0 ? 1 : 0;
      }
    }
    return items;
  }, [visibleFields]);

  const orientationLabel =
    printConfig.orientation === 'LANDSCAPE'
      ? t('app.print.orientation.landscape', '横向')
      : t('app.print.orientation.portrait', '纵向');
  const signatureColumns = Math.max(1, Math.min(printConfig.signatureLabels.length, 4));

  return (
    <ResourceDrawer
      open={open}
      rootClassName="sp-record-print-drawer"
      placement="right"
      defaultWidth={printConfig.orientation === 'LANDSCAPE' ? 1080 : 900}
      title={t('app.print.title', '打印预览')}
      onClose={onClose}
    >
      <div className="sp-print-toolbar">
        <Space size={8} wrap>
          <Tag>
            {printConfig.paperSize} · {orientationLabel}
          </Tag>
          <span className="sp-print-toolbar-hint">
            {t('app.print.hint', '预览遵循当前字段权限，点击右侧按钮可直接打印或另存为 PDF。')}
          </span>
        </Space>
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'print',
              sort: 0,
              type: 'primary',
              icon: 'PrinterOutlined',
              text: t('app.print.action', '打印 / 导出 PDF'),
            },
          ]}
          onButtonEvents={{print: () => window.print()}}
        />
      </div>
      <article
        className={`sp-print-sheet is-${printConfig.paperSize.toLowerCase()} is-${printConfig.orientation.toLowerCase()}`}
        data-paper-size={printConfig.paperSize}
        data-orientation={printConfig.orientation}
      >
        {printConfig.watermarkText && (
          <div className="sp-print-watermark" aria-hidden="true">
            {WATERMARK_SLOTS.map((slot) => (
              <span key={slot} className="sp-print-watermark-item">
                {printConfig.watermarkText}
              </span>
            ))}
          </div>
        )}

        <div className="sp-print-content">
          <header className="sp-print-header">
            <div className="sp-print-brand">
              {logoUrl && <img className="sp-print-logo" src={logoUrl} alt={printConfig.headerTitle} />}
              <div className="sp-print-heading">
                <h2 className="sp-print-title">{printConfig.headerTitle}</h2>
                {printConfig.subtitle && <div className="sp-print-custom-subtitle">{printConfig.subtitle}</div>}
                <div className="sp-print-subtitle">
                  {t('app.print.recordMeta', '单据编号：{id} · 打印时间：{time}', {id: record.id, time: printedAt})}
                </div>
              </div>
            </div>
            <div className="sp-print-header-aside">
              <Tag color={record.state === 'SUBMITTED' ? 'blue' : 'default'}>
                {record.state === 'SUBMITTED'
                  ? t('app.runtime.record.state.submitted', '已提交')
                  : t('app.runtime.record.state.draft', '草稿')}
              </Tag>
              {qrMatrix && (
                <div className="sp-print-qr-box">
                  <svg
                    className="sp-print-qr-svg"
                    viewBox={`-2 -2 ${qrMatrix.size + 4} ${qrMatrix.size + 4}`}
                    width={76}
                    height={76}
                    role="img"
                    aria-label={t('app.print.qrAlt', '单据核验二维码')}
                  >
                    <rect x={-2} y={-2} width={qrMatrix.size + 4} height={qrMatrix.size + 4} fill="#ffffff" />
                    <path d={qrMatrix.svgPath} fill="#111827" shapeRendering="crispEdges" />
                  </svg>
                  <span className="sp-print-qr-caption">{t('app.print.scanVerify', '扫码核验')}</span>
                </div>
              )}
            </div>
          </header>

          <div className="sp-print-grid">
            {layoutFields.map(({field, wide}) => (
              <div key={field.fieldId} className={`sp-print-cell${wide ? ' is-wide' : ''}`}>
                <div className="sp-print-cell-label">{field.label}</div>
                <div className="sp-print-cell-value">
                  {renderFieldValue(field, record.values?.[field.fieldId], locale, record, yesLabel, noLabel)}
                </div>
              </div>
            ))}
          </div>

          {details.map((detail) => {
            const rows = parseDetailRows(record.values?.[detail.detailId]);
            const cols = detail.fields.filter(
              (field) =>
                field.type !== 'JSON' || rows.some((r) => Boolean(parseInvoiceFieldValue(r.values?.[field.fieldId]))),
            );
            if (!cols.length) return null;
            const gridTemplateColumns = `44px repeat(${cols.length}, minmax(0, 1fr))`;
            return (
              <section key={detail.detailId} className="sp-print-section">
                <h3 className="sp-print-section-title">
                  {detail.label} ({rows.length})
                </h3>
                <div className="sp-print-detail-grid">
                  <div className="sp-print-detail-row is-head" style={{gridTemplateColumns}}>
                    <div className="sp-print-detail-col">#</div>
                    {cols.map((col) => (
                      <div key={col.fieldId} className="sp-print-detail-col">
                        {col.label}
                      </div>
                    ))}
                  </div>
                  {rows.length === 0 ? (
                    <div className="sp-print-detail-row" style={{gridTemplateColumns: '1fr'}}>
                      <div className="sp-print-detail-col sp-print-detail-empty">
                        {t('app.print.emptyDetail', '暂无明细行')}
                      </div>
                    </div>
                  ) : (
                    rows.map((row, index) => (
                      <div key={row.id ?? String(index)} className="sp-print-detail-row" style={{gridTemplateColumns}}>
                        <div className="sp-print-detail-col">{index + 1}</div>
                        {cols.map((col) => (
                          <div key={col.fieldId} className="sp-print-detail-col">
                            {renderFieldValue(col, row.values?.[col.fieldId], locale, record, yesLabel, noLabel)}
                          </div>
                        ))}
                      </div>
                    ))
                  )}
                </div>
              </section>
            );
          })}

          {printConfig.signatureLabels.length > 0 && (
            <section
              className="sp-print-signatures"
              style={{gridTemplateColumns: `repeat(${signatureColumns}, minmax(0, 1fr))`}}
            >
              {printConfig.signatureLabels.map((label, index) => (
                <div key={`${label}-${index}`} className="sp-print-signature-box">
                  <div className="sp-print-signature-label">{label}</div>
                  <div className="sp-print-signature-line">
                    <span>{t('app.print.signatureSign', '签字：')}</span>
                    <span className="sp-print-signature-rule" />
                  </div>
                  <div className="sp-print-signature-line">
                    <span>{t('app.print.signatureDate', '日期：')}</span>
                    <span className="sp-print-signature-rule" />
                  </div>
                </div>
              ))}
            </section>
          )}

          {printConfig.footerNote && <div className="sp-print-note">{printConfig.footerNote}</div>}

          <footer className="sp-print-footer">
            <span>
              {t('app.runtime.record.createdBy', '创建人')}: {createdBy}
            </span>
            <span>
              {t('app.runtime.record.createdAt', '创建时间')}: {createdAt}
            </span>
            <span>
              {t('app.runtime.record.updatedBy', '更新人')}: {updatedBy}
            </span>
            <span>
              {t('app.runtime.record.updatedAt', '更新时间')}: {updatedAt}
            </span>
          </footer>
        </div>
      </article>
    </ResourceDrawer>
  );
}
