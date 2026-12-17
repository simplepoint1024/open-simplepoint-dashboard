import api from '@/api';
import SimpleTable from '@simplepoint/components/SimpleTable';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {Tag} from 'antd';
import {useEffect, useMemo} from 'react';
import {invocationBillingStatusTag, invocationOperationLabel, invocationStatusTag} from '../Billing/labels';
import {formatBillingAmount} from '../Billing/model';

const config = api['ai-workbench.billing'];

function InvocationsSession() {
  const {t, ensure, locale} = useI18n();

  useEffect(() => {
    void ensure(config.i18nNamespaces);
  }, [ensure, locale]);

  const invocationColumns = useMemo(
    () => ({
      status: {
        width: 120,
        render: (value: string) => {
          const status = invocationStatusTag(t, value);
          return <Tag color={status.color}>{status.label}</Tag>;
        },
      },
      operation: {
        width: 130,
        render: (value: string) => invocationOperationLabel(t, value),
      },
      modelId: {width: 260, ellipsis: true},
      durationMillis: {width: 130},
      inputTokens: {width: 120},
      outputTokens: {width: 120},
      totalTokens: {width: 120},
      billingStatus: {
        width: 130,
        render: (value: string) => {
          const status = invocationBillingStatusTag(t, value);
          return <Tag color={status.color}>{status.label}</Tag>;
        },
      },
      billingCurrency: {width: 100},
      totalCost: {
        width: 210,
        render: (value: unknown, record: {billingCurrency?: string}) =>
          formatBillingAmount(value, record.billingCurrency || '', locale),
      },
      startedAt: {width: 190},
    }),
    [locale, t],
  );

  return (
    <div
      className="ai-billing-invocations"
      style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column'}}
    >
      <SimpleTable<object>
        baseUrl={config.invocationsUrl}
        i18nNamespaces={config.i18nNamespaces}
        name="ai-workbench-billing-invocations"
        columnOverrides={invocationColumns}
      />
    </div>
  );
}

export default function Invocations() {
  const scope = useQueryScope();
  return <InvocationsSession key={JSON.stringify(scope)} />;
}
