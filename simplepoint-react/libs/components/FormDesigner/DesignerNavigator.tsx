import {useEffect, useMemo, useState} from 'react';
import {Drawer, Tabs} from 'antd';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {createIcon} from '@simplepoint/shared/types/icon';
import DataTable from '../DataTable';
import TableActions from '../Table/Actions';
import {designFields, type AnalyzedField, type FieldTarget} from './fieldAnalysis';
import DesignerDiagnostics from './DesignerDiagnostics';
import DesignerOutline from './DesignerOutline';
import type {DesignDocument} from './contracts';
import type {DesignerCalculations} from './CalculationFieldEditor';

type Props = {
  document: DesignDocument;
  selectedId: string;
  open?: 'tree' | 'fields' | 'checks';
  catalog: DesignerCalculations;
  onClose: () => void;
  onSelect: (componentId: string) => void;
  onField: (target: FieldTarget) => void;
};

/** Focused diagnostics and navigation drawer; outline is also embedded directly in the left sidebar. */
export default function DesignerNavigator({document, selectedId, open, catalog, onClose, onSelect, onField}: Props) {
  const {t} = useI18n(),
    selected = usePageSelected();
  const [tab, setTab] = useState(open);
  useEffect(() => {
    if (open) setTab(open);
  }, [open]);
  const fields = useMemo(() => designFields(document), [document]);
  const locateField = (field: FieldTarget) => {
    onClose();
    onField(field);
  };
  return (
    <Drawer
      className="sp-form-designer-navigation"
      placement="right"
      size={560}
      open={Boolean(open) && selected}
      onClose={onClose}
      title={tab === 'checks' ? t('app.designer.check', '配置检查') : t('app.designer.navigator', '结构导航')}
      destroyOnHidden
    >
      <Tabs
        activeKey={tab}
        onChange={(key) => setTab(key as typeof tab)}
        items={[
          {
            key: 'checks',
            icon: createIcon('CheckCircleOutlined'),
            label: t('app.designer.check', '配置检查'),
            children: <DesignerDiagnostics document={document} catalog={catalog} onLocate={locateField} />,
          },
          {
            key: 'fields',
            icon: createIcon('UnorderedListOutlined'),
            label: t('app.designer.fields', '全部字段'),
            children: (
              <DataTable<AnalyzedField>
                rowKey="key"
                dataSource={fields}
                cards={false}
                settings={false}
                selectable={false}
                pagination={{pageSize: 15}}
                query={{
                  mode: 'local',
                  scope: 'complete',
                  contextKey: 'design-fields',
                  fields: {label: {type: 'string'}},
                }}
                scroll={{x: 380, y: 500}}
                columns={[
                  {key: 'label', dataIndex: 'label', title: t('app.designer.fieldLabel', '字段名称')},
                  {
                    key: 'actions',
                    title: t('app.designer.actions', '操作'),
                    width: 90,
                    render: (_, row) => (
                      <TableActions
                        appearance="row"
                        selectedKeys={[]}
                        selectedRows={[]}
                        buttons={[
                          {key: 'locate', sort: 0, icon: 'AimOutlined', text: t('app.designer.locate', '定位')},
                        ]}
                        onButtonEvents={{locate: () => locateField(row)}}
                      />
                    ),
                  },
                ]}
              />
            ),
          },
          {
            key: 'tree',
            icon: createIcon('ApartmentOutlined'),
            label: t('app.designer.outline', '组件大纲'),
            children: (
              <DesignerOutline
                document={document}
                selectedId={selectedId}
                onSelect={(componentId) => {
                  onClose();
                  onSelect(componentId);
                }}
              />
            ),
          },
        ]}
      />
    </Drawer>
  );
}
