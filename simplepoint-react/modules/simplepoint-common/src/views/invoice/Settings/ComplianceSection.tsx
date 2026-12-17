import type {RJSFSchema} from '@rjsf/utils';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {useData} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {Alert, App, Card, Space, Spin} from 'antd';
import {useCallback, useEffect, useMemo, useRef, useState} from 'react';
import {
  type BudgetBasis,
  type ComplianceRuleConfigView,
  invoiceApi,
  type RuleAction,
  toMoneyString,
} from '@/api/invoice';

interface ComplianceFormValues {
  defaultBudgetBasis: BudgetBasis;
  buyerMatchAction: RuleAction;
  requireVerifiedAction: RuleAction;
  allowSandboxAsVerified: boolean;
  issueDateMaxDays: number;
  issueDateAction: RuleAction;
  crossYearAction: RuleAction;
  sensitiveGoodsAction: RuleAction;
  sensitiveGoodsKeywordsText: string;
  requireOriginalArchiveAction: RuleAction;
  prePaymentReverifyEnabled: boolean;
  prePaymentReverifyMinAmount: number;
  prePaymentReverifyIntervalDays: number;
  allowCrossUserShare: boolean;
}

function toComplianceForm(view: ComplianceRuleConfigView): ComplianceFormValues {
  return {
    defaultBudgetBasis: view.defaultBudgetBasis ?? 'GROSS',
    buyerMatchAction: view.buyerMatchAction ?? 'WARN',
    requireVerifiedAction: view.requireVerifiedAction ?? 'WARN',
    allowSandboxAsVerified: view.allowSandboxAsVerified !== false,
    issueDateMaxDays: view.issueDateMaxDays ?? 365,
    issueDateAction: view.issueDateAction ?? 'WARN',
    crossYearAction: view.crossYearAction ?? 'WARN',
    sensitiveGoodsAction: view.sensitiveGoodsAction ?? 'WARN',
    sensitiveGoodsKeywordsText: (view.sensitiveGoodsKeywords ?? []).join(', '),
    requireOriginalArchiveAction: view.requireOriginalArchiveAction ?? 'WARN',
    prePaymentReverifyEnabled: view.prePaymentReverifyEnabled !== false,
    prePaymentReverifyMinAmount: Number(toMoneyString(view.prePaymentReverifyMinAmount ?? 1000)),
    prePaymentReverifyIntervalDays: view.prePaymentReverifyIntervalDays ?? 3,
    allowCrossUserShare: view.allowCrossUserShare !== false,
  };
}

const COMPLIANCE_UI_SCHEMA = {
  allowSandboxAsVerified: {'ui:widget': 'Switch'},
  prePaymentReverifyEnabled: {'ui:widget': 'Switch'},
  allowCrossUserShare: {'ui:widget': 'Switch'},
  sensitiveGoodsKeywordsText: {'ui:widget': 'textarea'},
};

interface ComplianceSectionProps {
  canManageSettings: boolean;
  onBusyChange: (busy: boolean) => void;
}

export default function ComplianceSection({canManageSettings, onBusyChange}: ComplianceSectionProps) {
  const {t} = useI18n();
  const {message} = App.useApp();
  const operation = useOperationScope('invoice.settings.compliance');
  const formRef = useRef<SFormHandle>(null);

  const query = useData<ComplianceRuleConfigView>(
    ['common', 'invoice', 'compliance-rules'],
    ({signal}) => invoiceApi.getComplianceRules(signal),
    {retry: false},
  );

  const [formData, setFormData] = useState<ComplianceFormValues | null>(null);
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    if (query.data) {
      setFormData(toComplianceForm(query.data));
    }
  }, [query.data]);

  useEffect(() => {
    onBusyChange(saving || operation.busy);
  }, [onBusyChange, operation.busy, saving]);

  const ruleActionOptions = useMemo<Array<{const: RuleAction; title: string}>>(
    () => [
      {const: 'OFF', title: t('invoice.compliance.action.off', '关闭（不检查）')},
      {const: 'WARN', title: t('invoice.compliance.action.warn', '预警提醒（允许继续提交）')},
      {const: 'BLOCK', title: t('invoice.compliance.action.block', '强拦截（禁止提交）')},
    ],
    [t],
  );

  const budgetBasisOptions = useMemo<Array<{const: BudgetBasis; title: string}>>(
    () => [
      {
        const: 'GROSS',
        title: t('invoice.budgetBasis.grossOption', '按价税合计（含税金额）扣减费用与预算'),
      },
      {
        const: 'EXCL_DEDUCTIBLE_TAX',
        title: t('invoice.budgetBasis.exclTaxOption', '可抵扣专票按不含税金额扣减费用与预算（进项税单列）'),
      },
    ],
    [t],
  );

  const schema = useMemo<RJSFSchema>(
    () => ({
      type: 'object',
      properties: {
        defaultBudgetBasis: {
          type: 'string',
          title: t('invoice.compliance.field.defaultBudgetBasis', '全局默认预算与费用扣减口径'),
          oneOf: budgetBasisOptions,
        },
        buyerMatchAction: {
          type: 'string',
          title: t('invoice.compliance.field.buyerMatchAction', '1. 购方抬头与税号一致校验'),
          oneOf: ruleActionOptions,
        },
        requireVerifiedAction: {
          type: 'string',
          title: t('invoice.compliance.field.requireVerifiedAction', '2. 报销提交前真伪查验要求'),
          oneOf: ruleActionOptions,
        },
        allowSandboxAsVerified: {
          type: 'boolean',
          title: t(
            'invoice.compliance.field.allowSandboxAsVerified',
            '3. 允许内置沙箱查验结果视为通过（未购买第三方税局通道时建议开启）',
          ),
        },
        issueDateMaxDays: {
          type: 'integer',
          title: t('invoice.compliance.field.issueDateMaxDays', '4. 发票开票有效期上限（天）'),
          minimum: 1,
          maximum: 3650,
        },
        issueDateAction: {
          type: 'string',
          title: t('invoice.compliance.field.issueDateAction', '4a. 超期发票处置策略'),
          oneOf: ruleActionOptions,
        },
        crossYearAction: {
          type: 'string',
          title: t('invoice.compliance.field.crossYearAction', '5. 跨年发票处置策略'),
          oneOf: ruleActionOptions,
        },
        sensitiveGoodsAction: {
          type: 'string',
          title: t('invoice.compliance.field.sensitiveGoodsAction', '6. 敏感品名黑名单校验策略'),
          oneOf: ruleActionOptions,
        },
        sensitiveGoodsKeywordsText: {
          type: 'string',
          title: t(
            'invoice.compliance.field.sensitiveGoodsKeywords',
            '6a. 敏感品名黑名单关键词（逗号分隔，如：烟酒, 购物卡, 礼品, 珠宝）',
          ),
          maxLength: 1000,
        },
        requireOriginalArchiveAction: {
          type: 'string',
          title: t('invoice.compliance.field.requireOriginalArchive', '7. 电子发票原件归档要求'),
          oneOf: ruleActionOptions,
        },
        prePaymentReverifyEnabled: {
          type: 'boolean',
          title: t('invoice.compliance.field.prePaymentReverifyEnabled', '8. 开启付款前自动红冲/作废复验防线'),
        },
        prePaymentReverifyMinAmount: {
          type: 'number',
          title: t('invoice.compliance.field.prePaymentReverifyMinAmount', '8a. 触发付款前自动复验的最低金额（元）'),
          minimum: 0,
        },
        prePaymentReverifyIntervalDays: {
          type: 'integer',
          title: t('invoice.compliance.field.prePaymentReverifyIntervalDays', '8b. 距上次查验超过多少天触发复验'),
          minimum: 0,
          maximum: 365,
        },
        allowCrossUserShare: {
          type: 'boolean',
          title: t(
            'invoice.compliance.field.allowCrossUserShare',
            '允许员工将合开发票一键分享给同事、部门或企业收票池复用',
          ),
        },
      },
    }),
    [budgetBasisOptions, ruleActionOptions, t],
  );

  const handleSave = useCallback(
    async (values: ComplianceFormValues) => {
      if (!canManageSettings) return;
      const req = operation.begin();
      if (!req) return;
      setSaving(true);
      try {
        const keywords = (values.sensitiveGoodsKeywordsText ?? '')
          .split(/[,，\n]/)
          .map((item) => item.trim())
          .filter(Boolean);
        const updated = await invoiceApi.updateComplianceRules(
          {
            defaultBudgetBasis: values.defaultBudgetBasis,
            buyerMatchAction: values.buyerMatchAction,
            requireVerifiedAction: values.requireVerifiedAction,
            allowSandboxAsVerified: values.allowSandboxAsVerified === true,
            issueDateMaxDays: Math.max(1, Number(values.issueDateMaxDays) || 365),
            issueDateAction: values.issueDateAction,
            crossYearAction: values.crossYearAction,
            sensitiveGoodsAction: values.sensitiveGoodsAction,
            sensitiveGoodsKeywords: keywords,
            requireOriginalArchiveAction: values.requireOriginalArchiveAction,
            prePaymentReverifyEnabled: values.prePaymentReverifyEnabled === true,
            prePaymentReverifyMinAmount: toMoneyString(values.prePaymentReverifyMinAmount ?? 1000),
            prePaymentReverifyIntervalDays: Math.max(0, Number(values.prePaymentReverifyIntervalDays) || 0),
            allowCrossUserShare: values.allowCrossUserShare === true,
          },
          req.signal,
        );
        if (!operation.current(req.signal)) return;
        setFormData(toComplianceForm(updated));
        if (operation.isSelected()) {
          message.success(t('invoice.compliance.saved', '合规风控与预算口径策略已保存并即时生效'));
        }
        await query.refetch();
      } catch (cause) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(resolveApiErrorMessage(cause, t('invoice.compliance.saveFailed', '保存合规规则失败')));
        }
      } finally {
        operation.finish(req);
        if (operation.current()) setSaving(false);
      }
    },
    [canManageSettings, message, operation, query, t],
  );

  return (
    <Spin spinning={query.isFetching && !formData}>
      <Space orientation="vertical" size={14} style={{width: '100%', maxWidth: 840}}>
        {query.error ? (
          <Alert
            type="error"
            showIcon
            title={resolveApiErrorMessage(query.error, t('invoice.compliance.loadFailed', '加载合规规则配置失败'))}
            action={
              <TableActions
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[
                  {
                    key: 'retry',
                    sort: 0,
                    text: t('table.retry', '重试'),
                    onClick: () => void query.refetch(),
                  },
                ]}
              />
            }
          />
        ) : null}

        {formData ? (
          <Card size="small">
            <SForm
              ref={formRef}
              hideSubmit
              i18nNamespaces={['invoice', 'common']}
              disabled={!canManageSettings || saving}
              schema={schema}
              uiSchema={COMPLIANCE_UI_SCHEMA}
              formData={formData}
              onChange={(event) => setFormData((event.formData ?? formData) as ComplianceFormValues)}
              onSubmit={(event) => void handleSave(event.formData as ComplianceFormValues)}
            />
            {canManageSettings ? (
              <div style={{marginTop: 12, display: 'flex', justifyContent: 'flex-end'}}>
                <TableActions
                  selectedKeys={[]}
                  selectedRows={[]}
                  buttons={[
                    {
                      key: 'resetCompliance',
                      sort: 0,
                      icon: 'ReloadOutlined',
                      text: t('invoice.patrol.action.reset', '恢复已保存值'),
                      disabled: saving || !query.data,
                      onClick: () => query.data && setFormData(toComplianceForm(query.data)),
                    },
                    {
                      key: 'saveCompliance',
                      sort: 1,
                      type: 'primary',
                      icon: 'SaveOutlined',
                      text: t('invoice.compliance.save', '保存合规与口径策略'),
                      loading: saving,
                      onClick: () => formRef.current?.submit(),
                    },
                  ]}
                />
              </div>
            ) : null}
          </Card>
        ) : null}
      </Space>
    </Spin>
  );
}
