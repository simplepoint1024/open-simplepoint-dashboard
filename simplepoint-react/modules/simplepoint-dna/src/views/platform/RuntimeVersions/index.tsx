import SimpleTable from '@simplepoint/components/SimpleTable';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {useEffect, useMemo} from 'react';
import {
  runtimeConfig,
  runtimeEndpoint,
  runtimePageLoader,
  useRuntimeColumns,
  type RuntimeVersion,
} from '../RuntimeGovernance/shared';

function RuntimeVersionsSession() {
  const {ensure, locale} = useI18n();
  const {commonDateColumns} = useRuntimeColumns();

  useEffect(() => {
    void ensure(runtimeConfig.i18nNamespaces);
  }, [ensure, locale]);

  const loadVersions = useMemo(() => runtimePageLoader<RuntimeVersion>('/versions'), []);

  return (
    <SimpleTable<RuntimeVersion>
      baseUrl={runtimeEndpoint + '/versions'}
      name="dna-runtime-versions"
      i18nNamespaces={runtimeConfig.i18nNamespaces}
      loadPage={loadVersions}
      columnOverrides={commonDateColumns}
    />
  );
}

export default function RuntimeVersions() {
  const scope = useQueryScope();
  return <RuntimeVersionsSession key={JSON.stringify(scope)} />;
}
