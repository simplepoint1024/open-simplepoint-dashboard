import {useContext} from 'react';
import {Tooltip} from 'antd';
import {createIcon} from '@simplepoint/shared/types/icon';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import DataTable from '../../DataTable';
import TableActions from '../../Table/Actions';
import type {FormComponentDefinition} from '../../FormRuntime/contracts';
import type {DesignDocument} from '../../FormDesigner/contracts';
import {DetailCanvasContext} from '../../FormDesigner/DetailCanvasContext';
import {detailIdentity} from './model';

export default function DetailPreview({node, document}: {node: FormComponentDefinition; document: DesignDocument}) {
  const {t} = useI18n();
  const controller = useContext(DetailCanvasContext);
  const detailId = detailIdentity(node);
  const detail = document.details?.find((item) => item.detailId === detailId);
  const selectedFieldId =
    controller?.selectedDetailField?.detailId === detailId ? controller.selectedDetailField.fieldId : undefined;

  if (!controller || !detail) {
    return (
      <div className="sp-form-detail-preview" aria-hidden>
        <DataTable
          rowKey="key"
          dataSource={[{key: 'preview'}]}
          pagination={false}
          settings={false}
          cards={false}
          columns={detail?.fields.map((field) => ({key: field.fieldId, title: field.label, render: () => '—'})) ?? []}
        />
      </div>
    );
  }

  return (
    <div className="sp-form-detail-preview is-interactive" onClick={(event) => event.stopPropagation()}>
      <div className="sp-form-detail-preview-bar">
        <span className="sp-form-detail-preview-hint">
          {t('app.designer.detailClickHint', '点击列标题即可在右侧直接配置该明细列')}
        </span>
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'addColumn',
              sort: 0,
              size: 'small',
              type: 'text',
              icon: 'PlusOutlined',
              text: t('app.designer.addDetailColumn', '添加列'),
              disabled: controller.disabled || detail.fields.length >= 48,
            },
          ]}
          onButtonEvents={{
            addColumn: () => controller.onAddDetailField(detail.detailId, node.componentId),
          }}
        />
      </div>
      <div className="sp-form-detail-columns">
        {detail.fields.map((field) => {
          const active = selectedFieldId === field.fieldId;
          return (
            <Tooltip
              key={field.fieldId}
              title={t('app.designer.clickEditDetailColumn', '点击编辑明细列「{name}」', {name: field.label})}
            >
              <div
                role="button"
                tabIndex={0}
                data-detail-field={`${detail.detailId}:${field.fieldId}`}
                className={`sp-form-detail-column-chip${active ? ' is-selected' : ''}`}
                onClick={(event) => {
                  event.stopPropagation();
                  controller.onSelectDetailField({
                    detailId: detail.detailId,
                    fieldId: field.fieldId,
                    componentId: node.componentId,
                  });
                }}
                onKeyDown={(event) => {
                  if (event.key === 'Enter' || event.key === ' ') {
                    event.preventDefault();
                    event.stopPropagation();
                    controller.onSelectDetailField({
                      detailId: detail.detailId,
                      fieldId: field.fieldId,
                      componentId: node.componentId,
                    });
                  }
                }}
              >
                <div className="sp-form-detail-column-header">
                  <span className="sp-form-detail-column-label">
                    {field.label}
                    {field.submitRequired ? <em> *</em> : null}
                  </span>
                  {field.calculation ? <span className="sp-form-logic-badge is-formula">fx</span> : null}
                  {field.storageMode === 'REFERENCE' ? (
                    <span className="sp-form-logic-badge is-relation">{createIcon('LinkOutlined')}</span>
                  ) : null}
                </div>
                <div className="sp-form-detail-column-sample">—</div>
              </div>
            </Tooltip>
          );
        })}
      </div>
    </div>
  );
}
