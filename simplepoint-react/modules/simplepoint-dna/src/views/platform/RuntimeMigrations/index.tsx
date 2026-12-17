import SimpleTable from '@simplepoint/components/SimpleTable';
import {get, post} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useOwnedReads} from '@simplepoint/shared/hooks/useOwnedReads';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {usePageRetention} from '@simplepoint/shared/page/hooks';
import {Alert, App, Modal} from 'antd';
import {useEffect, useMemo, useState} from 'react';
import {resolveErrorMessage} from '../shared';
import {
  MigrationDetailDrawer,
  recoverableStatuses,
  runtimeConfig,
  runtimeEndpoint,
  runtimePageLoader,
  useRuntimeColumns,
  type RuntimeMigration,
  type RuntimePublication,
} from '../RuntimeGovernance/shared';

function RuntimeMigrationsSession() {
  const {t, ensure, locale} = useI18n();
  const {message} = App.useApp();
  const [revision, setRevision] = useState(0);
  const detailScope = useOperationScope('dna.runtime.migrations');
  const reads = useOwnedReads(detailScope, true);
  const [confirmation, setConfirmation] = useState<{migration: RuntimeMigration; action: 'retry' | 'recover'}>();
  const [publication, setPublication] = useState<RuntimePublication>();
  const {commonDateColumns, statusColumns} = useRuntimeColumns();

  const detailLoading = reads.loading.length > 0;

  usePageRetention(
    !publication && !confirmation && !detailScope.busy,
    Boolean(confirmation) || detailScope.busy,
  );

  useEffect(() => {
    setPublication(undefined);
    setConfirmation(undefined);
    reads.clearErrors();
  }, [detailScope.current]);

  useEffect(() => {
    void ensure(runtimeConfig.i18nNamespaces);
  }, [ensure, locale]);

  const loadMigrations = useMemo(() => runtimePageLoader<RuntimeMigration>('/migrations'), []);

  const openMigration = (migration: RuntimeMigration) => {
    reads.cancel('migration');
    reads.clearErrors('migration');
    setPublication(undefined);
    void reads.run(
      'migration',
      (signal) =>
        get<RuntimePublication>(runtimeEndpoint + '/migrations/' + encodeURIComponent(migration.id), undefined, {
          signal,
          notifyOnError: false,
        }),
      setPublication,
    );
  };

  const retryMigration = (migration: RuntimeMigration) => {
    if (migration.status === 'FAILED') setConfirmation({migration, action: 'retry'});
  };

  const recoverMigration = (migration: RuntimeMigration) => {
    if (recoverableStatuses.has(migration.status)) setConfirmation({migration, action: 'recover'});
  };

  const confirmMigration = async () => {
    if (!confirmation) return;
    const operation = detailScope.begin();
    if (!operation) return;
    const {migration, action} = confirmation;
    try {
      await post(runtimeEndpoint + '/migrations/' + encodeURIComponent(migration.id) + '/' + action, undefined, {
        params: {expectedVersion: migration.expectedModelVersion},
        signal: operation.signal,
        notifyOnError: false,
      });
      if (detailScope.current(operation.signal)) {
        setConfirmation(undefined);
        setRevision((value) => value + 1);
        message.success(
          action === 'retry'
            ? t('dna.runtime.retryStarted', '迁移重试已完成')
            : t('dna.runtime.recoverCompleted', '迁移已隔离并转为失败状态'),
        );
      }
    } catch (error) {
      if (detailScope.current(operation.signal)) {
        message.error(
          resolveErrorMessage(
            error,
            action === 'retry'
              ? t('dna.runtime.retryFailed', '迁移重试失败')
              : t('dna.runtime.recoverFailed', '迁移恢复失败'),
          ),
        );
      }
    } finally {
      detailScope.finish(operation);
    }
  };

  return (
    <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column', overflow: 'hidden'}}>
      {reads.errors.migration ? (
        <Alert
          type="error"
          showIcon
          style={{marginBottom: 8, flexShrink: 0}}
          title={resolveErrorMessage(reads.errors.migration, t('dna.runtime.loadMigrationFailed', '迁移详情加载失败'))}
        />
      ) : null}
      <div style={{flex: 1, minHeight: 0}}>
        <SimpleTable<RuntimeMigration>
          baseUrl={runtimeEndpoint + '/migrations'}
          name="dna-runtime-migrations"
          i18nNamespaces={runtimeConfig.i18nNamespaces}
          loadPage={loadMigrations}
          queryContext={String(revision)}
          columnOverrides={{...commonDateColumns, ...statusColumns}}
          isButtonDisabled={() => detailScope.busy || detailLoading || Boolean(confirmation)}
          customButtonEvents={{
            view: (_keys, rows) => {
              if (rows[0]) openMigration(rows[0]);
            },
            recover: (_keys, rows) => {
              if (rows[0]) recoverMigration(rows[0]);
            },
            retry: (_keys, rows) => {
              if (rows[0]) retryMigration(rows[0]);
            },
          }}
        />
      </div>

      <Modal
        open={Boolean(confirmation) && detailScope.selected}
        confirmLoading={detailScope.busy}
        title={
          confirmation?.action === 'retry'
            ? t('dna.runtime.confirmRetry', '确认重试这个迁移？')
            : t('dna.runtime.confirmRecover', '确认隔离并终止这个无活动迁移？')
        }
        okButtonProps={{danger: confirmation?.action === 'recover'}}
        closable={!detailScope.busy}
        maskClosable={!detailScope.busy}
        keyboard={!detailScope.busy}
        onOk={() => void confirmMigration()}
        onCancel={() => {
          if (!detailScope.isBusy()) setConfirmation(undefined);
        }}
      >
        {confirmation?.action === 'recover'
          ? t('dna.runtime.recoverHint', '达到服务端无活动阈值后，迁移会转为失败；请检查目标表后再执行重试。')
          : null}
      </Modal>

      <MigrationDetailDrawer
        publication={publication}
        loading={detailLoading}
        onClose={() => {
          reads.cancel('migration');
          setPublication(undefined);
        }}
      />
    </div>
  );
}

export default function RuntimeMigrations() {
  const scope = useQueryScope();
  return <RuntimeMigrationsSession key={JSON.stringify(scope)} />;
}
