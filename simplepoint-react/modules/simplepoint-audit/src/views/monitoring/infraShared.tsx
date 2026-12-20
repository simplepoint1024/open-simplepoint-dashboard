import StatusTag, {type StatusTone} from '@simplepoint/components/StatusTag';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {useEffect, useState} from 'react';
import {fetchInfraCapabilities, type InfraCapabilities} from '@/api/infra';

export const EMPTY_INFRA_CAPABILITIES: InfraCapabilities = {
  scopeType: 'NONE',
  canViewCockpit: false,
  canViewProviders: false,
  canManageProviders: false,
  canViewServices: false,
  canViewRoutes: false,
  canRefreshRoutes: false,
  canViewMq: false,
  canOperateMq: false,
  canReplayEvents: false,
  canViewConfig: false,
  canEditConfig: false,
  canDeleteConfig: false,
  canRollbackConfig: false,
  canRefreshConfig: false,
};

export function useInfraPageContext() {
  const {t, ensure, locale} = useI18n();
  const scope = useQueryScope();
  const scopeKey = JSON.stringify(scope);
  const [capabilities, setCapabilities] = useState<InfraCapabilities>(EMPTY_INFRA_CAPABILITIES);

  useEffect(() => {
    void ensure(['common', 'monitoring-infra']);
  }, [ensure, locale]);

  useEffect(() => {
    const controller = new AbortController();
    fetchInfraCapabilities(controller.signal)
      .then((res) => {
        if (!controller.signal.aborted && res) setCapabilities(res);
      })
      .catch(() => {
        if (!controller.signal.aborted) setCapabilities(EMPTY_INFRA_CAPABILITIES);
      });
    return () => controller.abort();
  }, [scopeKey]);

  const formatTime = (value?: string | null) =>
    value ? formatDateTime(value, locale) : '—';

  return {t, locale, scopeKey, capabilities, formatTime};
}

export function healthTone(status?: string | null): StatusTone {
  const upper = String(status ?? '').toUpperCase();
  if (upper === 'UP' || upper === 'RUNNING' || upper === 'DONE') return 'success';
  if (upper === 'DOWN' || upper === 'DEAD' || upper === 'FAILED') return 'error';
  if (upper === 'DEGRADED' || upper === 'PENDING' || upper === 'PROCESSING' || upper === 'IDLE') {
    return 'warning';
  }
  return 'neutral';
}

export function HealthBadge({status}: {status?: string | null}) {
  return <StatusTag tone={healthTone(status)} label={status || 'UNKNOWN'} />;
}
