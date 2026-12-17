import type {RJSFSchema} from '@rjsf/utils';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import TableActions from '@simplepoint/components/Table/Actions';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {Alert, Space} from 'antd';
import {useMemo, useRef} from 'react';
import type {RiskAlertView} from '@/api/invoice';

export interface ResolveFormValues {
  status: 'ACKNOWLEDGED' | 'RESOLVED';
  resolutionNote: string;
}

const RESOLVE_UI_SCHEMA = {
  resolutionNote: {'ui:widget': 'textarea'},
};

interface ResolveDrawerProps {
  alert: RiskAlertView | null;
  formData: ResolveFormValues;
  saving: boolean;
  onChange: (next: ResolveFormValues) => void;
  onSubmit: (values: ResolveFormValues) => void;
  onClose: () => void;
}

export default function ResolveDrawer({alert, formData, saving, onChange, onSubmit, onClose}: ResolveDrawerProps) {
  const {t} = useI18n();
  const formRef = useRef<SFormHandle>(null);

  const schema = useMemo<RJSFSchema>(
    () => ({
      type: 'object',
      required: ['status', 'resolutionNote'],
      properties: {
        status: {
          type: 'string',
          title: t('invoice.risks.resolve.statusField', '处置结论状态'),
          oneOf: [
            {
              const: 'ACKNOWLEDGED',
              title: t('invoice.risks.resolve.acknowledgedOption', '已确认跟踪（待线下补票或冲销）'),
            },
            {
              const: 'RESOLVED',
              title: t('invoice.risks.resolve.resolvedOption', '已解决闭环（已完成红冲退回或核实放行）'),
            },
          ],
        },
        resolutionNote: {
          type: 'string',
          title: t('invoice.risks.resolve.noteField', '财务处置记录与结论说明'),
          maxLength: 500,
        },
      },
    }),
    [t],
  );

  return (
    <ResourceDrawer
      open={Boolean(alert)}
      placement="right"
      defaultWidth={560}
      locked={saving}
      title={t('invoice.risks.resolveModalTitle', '处置发票风险预警工单')}
      onClose={onClose}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'cancel',
              sort: 0,
              text: t('cancel', '取消'),
              disabled: saving,
              onClick: onClose,
            },
            {
              key: 'submit',
              sort: 1,
              type: 'primary',
              icon: 'CheckOutlined',
              text: t('action.confirm', '确认'),
              loading: saving,
              onClick: () => formRef.current?.submit(),
            },
          ]}
        />
      }
    >
      {alert ? (
        <Space orientation="vertical" size={12} style={{width: '100%'}}>
          <Alert
            type="warning"
            showIcon
            title={alert.title}
            description={
              alert.description ||
              t('invoice.risks.affectedSummary', '涉及 {records} 笔单据、{allocations} 条分摊台账。', {
                records: alert.affectedRecordIds.length,
                allocations: alert.affectedAllocationIds.length,
              })
            }
          />
          <SForm
            key={alert.id}
            ref={formRef}
            hideSubmit
            i18nNamespaces={['invoice', 'common']}
            disabled={saving}
            schema={schema}
            uiSchema={RESOLVE_UI_SCHEMA}
            formData={formData}
            onChange={(event) => onChange((event.formData ?? formData) as ResolveFormValues)}
            onSubmit={(event) => onSubmit(event.formData as ResolveFormValues)}
          />
        </Space>
      ) : null}
    </ResourceDrawer>
  );
}
