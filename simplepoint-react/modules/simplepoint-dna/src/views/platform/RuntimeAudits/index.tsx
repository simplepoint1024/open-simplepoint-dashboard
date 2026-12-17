import SimpleTable from '@simplepoint/components/SimpleTable';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {useEffect, useMemo} from 'react';
import {
  runtimeConfig,
  runtimeEndpoint,
  runtimePageLoader,
  useRuntimeColumns,
  type RuntimeAudit,
} from '../RuntimeGovernance/shared';

function RuntimeAuditsSession() {
  const {ensure, locale} = useI18n();
  const {commonDateColumns, statusColumns} = useRuntimeColumns();

  useEffect(() => {
    void ensure(runtimeConfig.i18nNamespaces);
  }, [ensure, locale]);

  const loadAudits = useMemo(() => runtimePageLoader<RuntimeAudit>('/audits'), []);

  return (
    <SimpleTable<RuntimeAudit>
      baseUrl={runtimeEndpoint + '/audits'}
      name="dna-runtime-audits"
      i18nNamespaces={runtimeConfig.i18nNamespaces}
      loadPage={loadAudits}
      columnOverrides={{...commonDateColumns, ...statusColumns}}
    />
  );
}

export default function RuntimeAudits() {
  const scope = useQueryScope();
  return <RuntimeAuditsSession key={JSON.stringify(scope)} />;
}
