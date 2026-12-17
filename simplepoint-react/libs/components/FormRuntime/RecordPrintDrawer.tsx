import './print.css';
import {useEffect, useMemo, useState, type ReactNode} from 'react';
import {Tag} from 'antd';
import ResourceDrawer from '../ResourceDrawer';
import TableActions from '../Table/Actions';
import FormReferenceValue from '../FormComponents/Reference/Value';
import {ReferenceActionsScope} from '../FormComponents/Reference/NavigationContext';
import {formatInvoiceFieldSummary, INVOICE_COMPONENT, parseInvoiceFieldValue} from '../FormComponents/Invoice/model';
import {formatDateTime, formatTemporal} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import type {ApplicationFormRuntimeView, FormComponentDefinition, FormFieldDefinition} from './contracts';
import type {FormRecord} from './recordTableModel';

type DetailRowPayload = {id?: string; values?: Record<string, unknown>};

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
  const [openedAt, setOpenedAt] = useState(() => new Date().toISOString());
  useEffect(() => {
    if (open) setOpenedAt(new Date().toISOString());
  }, [open, record.id]);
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
      descriptor.document.fields.filter(
        (field) =>
          field.type !== 'JSON' ||
          invoiceFieldIds.has(field.fieldId) ||
          Boolean(parseInvoiceFieldValue(record.values?.[field.fieldId])),
      ),
    [descriptor.document.fields, invoiceFieldIds, record.values],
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

  return (
    <ResourceDrawer
      open={open}
      rootClassName="sp-record-print-drawer"
      placement="right"
      defaultWidth={900}
      title={t('app.print.title', '打印预览')}
      onClose={onClose}
    >
      <div className="sp-print-toolbar">
        <span style={{fontSize: 12, color: 'var(--sp-text-secondary, rgba(15,23,42,0.62))'}}>
          {t('app.print.hint', '预览遵循当前字段权限，点击右侧按钮可直接打印或另存为 PDF。')}
        </span>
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
      <article className="sp-print-sheet">
        <header className="sp-print-header">
          <div>
            <h2 className="sp-print-title">{descriptor.pageName || descriptor.formName}</h2>
            <div className="sp-print-subtitle">
              {t('app.print.recordMeta', '单据编号：{id} · 打印时间：{time}', {id: record.id, time: printedAt})}
            </div>
          </div>
          <Tag color={record.state === 'SUBMITTED' ? 'blue' : 'default'}>
            {record.state === 'SUBMITTED'
              ? t('app.runtime.record.state.submitted', '已提交')
              : t('app.runtime.record.state.draft', '草稿')}
          </Tag>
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
                    <div className="sp-print-detail-col" style={{textAlign: 'center', color: '#9ca3af'}}>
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
      </article>
    </ResourceDrawer>
  );
}
