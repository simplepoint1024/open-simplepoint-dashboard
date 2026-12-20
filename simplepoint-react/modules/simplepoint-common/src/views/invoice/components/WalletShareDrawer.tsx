import type {RJSFSchema} from '@rjsf/utils';
import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import ReferenceLabel from '@simplepoint/components/ReferenceLabel';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {Descriptions, Divider, Space, Tag, Typography} from 'antd';
import {useMemo, useRef} from 'react';
import {
  formatInvoiceMoney,
  type InvoiceRecordView,
  SHARE_TARGET_LABELS,
  type ShareGrantView,
  type ShareTargetType,
} from '@/api/invoice';

export interface ShareFormValues {
  grantTargetType: ShareTargetType;
  grantTargetId?: string;
  grantTargetName?: string;
  maxShareGross?: number;
}

interface WalletShareDrawerProps {
  invoice: InvoiceRecordView | null;
  grants: ShareGrantView[];
  loadingGrants: boolean;
  formData: ShareFormValues;
  saving: boolean;
  busy: boolean;
  onChange: (next: ShareFormValues) => void;
  onSubmit: (values: ShareFormValues) => void;
  onRevoke: (grant: ShareGrantView) => void;
  onClose: () => void;
}

export default function WalletShareDrawer({
  invoice,
  grants,
  loadingGrants,
  formData,
  saving,
  busy,
  onChange,
  onSubmit,
  onRevoke,
  onClose,
}: WalletShareDrawerProps) {
  const {t, locale} = useI18n();
  const formRef = useRef<SFormHandle>(null);

  const schema = useMemo<RJSFSchema>(() => {
    const props: Record<string, RJSFSchema> = {
      grantTargetType: {
        type: 'string',
        title: t('invoice.share.field.targetType', '共享对象类型'),
        oneOf: [
          {const: 'USER', title: t('invoice.share.targetUser', '指定同事（仅对方可见）')},
          {const: 'DEPARTMENT', title: t('invoice.share.targetDept', '指定部门（部门成员共享）')},
          {
            const: 'TENANT_POOL',
            title: t('invoice.share.targetPool', '放入企业公共收票池（财务/全员可用）'),
          },
        ],
      },
    };
    const required: string[] = ['grantTargetType'];
    if (formData.grantTargetType !== 'TENANT_POOL') {
      props.grantTargetId = {
        type: 'string',
        title:
          formData.grantTargetType === 'USER'
            ? t('invoice.share.field.selectUser', '选择同事')
            : t('invoice.share.field.selectDept', '选择部门'),
      };
      required.push('grantTargetId');
      props.grantTargetName = {
        type: 'string',
        title: t('invoice.share.field.targetName', '备注显示名（可选）'),
        maxLength: 100,
      };
    }
    props.maxShareGross = {
      type: 'number',
      title: t('invoice.share.field.maxShareGross', '允许使用金额上限（元，留空表示不限）'),
      minimum: 0.01,
    };
    return {type: 'object', required, properties: props};
  }, [formData.grantTargetType, t]);

  const uiSchema = useMemo(() => {
    if (formData.grantTargetType === 'USER') {
      return {grantTargetId: {'ui:widget': 'UserSelect'}};
    }
    if (formData.grantTargetType === 'DEPARTMENT') {
      return {grantTargetId: {'ui:widget': 'OrganizationSelect'}};
    }
    return {};
  }, [formData.grantTargetType]);

  const columns = useMemo<ColumnsType<ShareGrantView>>(
    () => [
      {
        title: t('invoice.share.col.type', '共享类型'),
        dataIndex: 'grantTargetType',
        key: 'grantTargetType',
        width: 120,
        render: (type: ShareTargetType) => <Tag color="blue">{SHARE_TARGET_LABELS[type] ?? type}</Tag>,
      },
      {
        title: t('invoice.share.col.target', '共享对象'),
        dataIndex: 'grantTargetName',
        key: 'grantTargetName',
        render: (_, grant) => {
          if (grant.grantTargetType === 'TENANT_POOL') {
            return grant.grantTargetName || t('invoice.share.poolDefaultTarget', '企业公共收票池');
          }
          if (grant.grantTargetId) {
            return (
              <ReferenceLabel
                value={grant.grantTargetId}
                projection={{id: grant.grantTargetId, label: grant.grantTargetName || null}}
              />
            );
          }
          return grant.grantTargetName || '—';
        },
      },
      {
        title: t('invoice.share.col.maxShareGross', '可用上限'),
        dataIndex: 'maxShareGross',
        key: 'maxShareGross',
        width: 110,
        render: (val: number | string | null | undefined) =>
          val != null ? formatInvoiceMoney(val) : t('invoice.share.unlimited', '不限'),
      },
      {
        title: t('invoice.share.col.status', '状态'),
        dataIndex: 'grantStatus',
        key: 'grantStatus',
        width: 90,
        render: (status: string) => (
          <StatusTag
            label={
              status === 'ACTIVE'
                ? t('invoice.share.status.active', '生效中')
                : t('invoice.share.status.revoked', '已撤回')
            }
            tone={status === 'ACTIVE' ? 'success' : 'neutral'}
          />
        ),
      },
      {
        title: t('invoice.share.col.grantedAt', '授权时间'),
        dataIndex: 'grantedAt',
        key: 'grantedAt',
        width: 155,
        render: (val: string | null | undefined) => (val ? formatDateTime(val, locale) : '—'),
      },
      {
        title: t('table.actions', '操作'),
        key: 'actions',
        width: 90,
        render: (_, grant) =>
          grant.grantStatus === 'ACTIVE' ? (
            <TableActions
              appearance="row"
              selectedKeys={[grant.id]}
              selectedRows={[grant]}
              buttons={[
                {
                  key: 'revoke',
                  sort: 0,
                  danger: true,
                  icon: 'CloseOutlined',
                  text: t('invoice.share.action.revoke', '撤销'),
                  disabled: busy,
                  onClick: () => onRevoke(grant),
                },
              ]}
            />
          ) : (
            '—'
          ),
      },
    ],
    [busy, locale, onRevoke, t],
  );

  return (
    <ResourceDrawer
      open={Boolean(invoice)}
      placement="right"
      defaultWidth={700}
      locked={saving}
      title={t('invoice.share.modalTitle', '分享发票给同事 / 部门 / 企业池')}
      onClose={onClose}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'close',
              sort: 0,
              text: t('close', '关闭'),
              disabled: saving,
              onClick: onClose,
            },
            {
              key: 'grant',
              sort: 1,
              type: 'primary',
              icon: 'TeamOutlined',
              text: t('invoice.share.confirmGrant', '确认共享'),
              loading: saving,
              onClick: () => formRef.current?.submit(),
            },
          ]}
        />
      }
    >
      {invoice ? (
        <Space orientation="vertical" size={12} style={{width: '100%'}}>
          <Descriptions size="small" column={2} bordered>
            <Descriptions.Item label={t('invoice.field.sellerName', '销方名称')}>
              {invoice.sellerName || invoice.invoiceNo}
            </Descriptions.Item>
            <Descriptions.Item label={t('invoice.field.availableGross', '剩余可用')}>
              <Typography.Text strong>{formatInvoiceMoney(invoice.availableGross)}</Typography.Text>
            </Descriptions.Item>
          </Descriptions>

          <SForm
            key={invoice.id}
            ref={formRef}
            hideSubmit
            i18nNamespaces={['invoice', 'common']}
            disabled={saving}
            schema={schema}
            uiSchema={uiSchema}
            formData={formData}
            onChange={(event) => onChange((event.formData ?? formData) as ShareFormValues)}
            onSubmit={(event) => onSubmit(event.formData as ShareFormValues)}
          />

          <Divider style={{margin: '4px 0'}} />

          <Typography.Text strong>
            {t('invoice.share.existingList', '已创建的共享授权')}（{grants.length}）
          </Typography.Text>

          <DataTable<ShareGrantView>
            rowKey="id"
            size="small"
            settings={false}
            selectable={false}
            cards={false}
            pagination={false}
            defaultOrder="provided"
            loading={loadingGrants}
            dataSource={grants}
            columns={columns}
            scroll={{x: 600, y: 220}}
            query={{
              mode: 'local',
              scope: 'complete',
              contextKey: invoice.id,
              fields: {
                grantTargetType: {type: 'string'},
                grantTargetName: {type: 'string'},
                grantStatus: {type: 'string'},
                grantedAt: {type: 'date'},
              },
            }}
          />
        </Space>
      ) : null}
    </ResourceDrawer>
  );
}
