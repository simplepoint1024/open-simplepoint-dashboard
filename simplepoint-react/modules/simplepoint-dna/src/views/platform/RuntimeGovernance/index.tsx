import DataTable from '@simplepoint/components/DataTable';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import SimpleTable from '@simplepoint/components/SimpleTable';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {get, post} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useOwnedReads} from '@simplepoint/shared/hooks/useOwnedReads';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {usePageRetention} from '@simplepoint/shared/page/hooks';
import {Alert, App, Descriptions, Spin} from 'antd';
import {useEffect, useMemo, useState} from 'react';
import {formatDateTime, resolveErrorMessage} from '../shared';
import ModelDefinition from './ModelDefinition';
import {
  MigrationDetailDrawer,
  runtimeConfig,
  runtimeEndpoint,
  runtimePageLoader,
  useRuntimeColumns,
  type RuntimeModel,
  type RuntimeModelDetail,
  type RuntimePlan,
  type RuntimePublication,
  type RuntimeReview,
  type RuntimeStep,
} from './shared';
import {runtimeStatus} from './status';

function RuntimeModelsSession() {
  const {t, ensure, locale} = useI18n();
  const {message} = App.useApp();
  const [revision, setRevision] = useState(0);
  const [modelDetail, setModelDetail] = useState<RuntimeModelDetail>();
  const [modelId, setModelId] = useState<string>();
  const detailScope = useOperationScope('dna.runtime.models');
  const reads = useOwnedReads(detailScope, true);
  const [plan, setPlan] = useState<RuntimePlan & Omit<RuntimeReview, 'plan'>>();
  const [publication, setPublication] = useState<RuntimePublication>();
  const {commonDateColumns, statusColumns, detailColumns} = useRuntimeColumns();

  const detailLoading = reads.loading.length > 0;
  const modelError = reads.errors.model
    ? resolveErrorMessage(reads.errors.model, t('dna.runtime.model.detailFailed', '模型详情加载失败'))
    : '';

  usePageRetention(!modelId && !plan && !publication && !detailScope.busy, detailScope.busy);

  useEffect(() => {
    setModelId(undefined);
    setModelDetail(undefined);
    setPlan(undefined);
    setPublication(undefined);
    reads.clearErrors();
  }, [detailScope.current]);

  useEffect(() => {
    if (!detailScope.selected && !modelDetail) setModelId(undefined);
  }, [detailScope.selected, modelDetail]);

  useEffect(() => {
    void ensure(runtimeConfig.i18nNamespaces);
  }, [ensure, locale]);

  const loadModels = useMemo(() => runtimePageLoader<RuntimeModel>('/models'), []);

  const openModel = (model: RuntimeModel) => {
    reads.cancel('model');
    reads.clearErrors('model');
    setModelId(model.id);
    setModelDetail(undefined);
    void reads.run(
      'model',
      (signal) =>
        get<RuntimeModelDetail>(runtimeEndpoint + '/models/' + encodeURIComponent(model.id), undefined, {
          signal,
          notifyOnError: false,
        }),
      setModelDetail,
    );
  };

  const openPlan = (model: RuntimeModel) => {
    if (detailScope.isBusy()) return;
    reads.cancel('plan');
    reads.clearErrors('plan');
    setPlan(undefined);
    void reads.run(
      'plan',
      (signal) =>
        get<RuntimeReview>(runtimeEndpoint + '/models/' + encodeURIComponent(model.id) + '/review', undefined, {
          signal,
          notifyOnError: false,
        }),
      (review) =>
        setPlan({
          ...review.plan,
          expectedVersion: review.expectedVersion,
          canPublish: review.canPublish,
        }),
    );
  };

  const publishReviewed = async () => {
    if (!plan?.canPublish) return;
    const operation = detailScope.begin();
    if (!operation) return;
    const reviewed = plan;
    try {
      const result = await post<RuntimePublication>(
        runtimeEndpoint + '/models/' + encodeURIComponent(reviewed.physicalModelId) + '/publish',
        {
          targetVersion: reviewed.targetVersion,
          expectedVersion: reviewed.expectedVersion,
          actualChecksum: reviewed.actualChecksum,
          targetChecksum: reviewed.targetChecksum,
        },
        {signal: operation.signal, notifyOnError: false},
      );
      if (detailScope.current(operation.signal)) {
        setPlan(undefined);
        setPublication(result);
        setRevision((value) => value + 1);
      }
    } catch (error) {
      if (detailScope.current(operation.signal)) {
        message.error(
          resolveErrorMessage(error, t('dna.runtime.publishFailed', '迁移未完成，请检查状态或重新评审计划')),
        );
      }
    } finally {
      detailScope.finish(operation);
    }
  };

  return (
    <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column', overflow: 'hidden'}}>
      {reads.errors.plan ? (
        <Alert
          type="error"
          showIcon
          style={{marginBottom: 8, flexShrink: 0}}
          title={resolveErrorMessage(reads.errors.plan, t('dna.runtime.loadPlanFailed', '迁移计划加载失败'))}
        />
      ) : null}
      <div style={{flex: 1, minHeight: 0}}>
        <SimpleTable<RuntimeModel>
          baseUrl={runtimeEndpoint + '/models'}
          name="dna-runtime-models"
          i18nNamespaces={runtimeConfig.i18nNamespaces}
          loadPage={loadModels}
          queryContext={String(revision)}
          columnOverrides={{...commonDateColumns, ...statusColumns}}
          isButtonDisabled={() => detailScope.busy || detailLoading}
          customButtonEvents={{
            view: (_keys, rows) => {
              if (rows[0]) openModel(rows[0]);
            },
            plan: (_keys, rows) => {
              if (rows[0]) openPlan(rows[0]);
            },
          }}
        />
      </div>

      <ResourceDrawer
        rootClassName="sp-simple-table-drawer"
        placement="right"
        defaultWidth={800}
        title={t('dna.runtime.model.detail', '物理模型详情')}
        open={Boolean(modelId)}
        onClose={() => {
          setModelId(undefined);
          setModelDetail(undefined);
          reads.cancel('model');
          reads.clearErrors('model');
        }}
      >
        <Spin spinning={detailLoading}>
          {modelError ? (
            <Alert
              type="error"
              showIcon
              title={modelError}
              action={
                <TableActions
                  selectedKeys={[]}
                  selectedRows={[]}
                  buttons={[{key: 'retry', sort: 0, text: t('dna.runtime.model.retry', '重试')}]}
                  onButtonEvents={{
                    retry: () => {
                      if (modelId) openModel({id: modelId} as RuntimeModel);
                    },
                  }}
                />
              }
            />
          ) : null}
          {modelDetail ? (
            <>
              <Descriptions
                column={2}
                size="small"
                items={[
                  {key: 'name', label: t('dna.runtime.column.displayName', '名称'), children: modelDetail.model.displayName},
                  {
                    key: 'status',
                    label: t('dna.runtime.column.status', '状态'),
                    children: <StatusTag {...runtimeStatus(modelDetail.model.status, t)} />,
                  },
                  {key: 'model', label: t('dna.runtime.column.physicalModelId', '模型 ID'), children: modelDetail.model.id},
                  {key: 'app', label: t('dna.runtime.column.appId', '应用 ID'), children: modelDetail.model.appId},
                  {key: 'form', label: t('dna.runtime.column.formId', '表单 ID'), children: modelDetail.model.formId},
                  {key: 'latest', label: t('dna.runtime.column.latestVersion', '最新版本'), children: modelDetail.model.latestVersion},
                  {
                    key: 'active',
                    label: t('dna.runtime.column.activeVersion', '活动版本'),
                    children: modelDetail.model.activeVersion ?? '—',
                  },
                  {
                    key: 'updated',
                    label: t('dna.runtime.column.updatedAt', '更新时间'),
                    children: formatDateTime(modelDetail.model.updatedAt),
                  },
                ]}
              />
              <div style={{marginTop: 16, marginBottom: 8}}>{t('dna.runtime.model.schema', '最新模型定义')}</div>
              <ModelDefinition source={modelDetail.schemaJson} />
            </>
          ) : null}
        </Spin>
      </ResourceDrawer>

      <ResourceDrawer
        placement="right"
        defaultWidth={960}
        title={t('dna.runtime.plan.title', '结构差异与迁移计划')}
        open={Boolean(plan)}
        locked={detailScope.busy}
        onClose={() => {
          if (!detailScope.isBusy()) {
            reads.cancel('plan');
            setPlan(undefined);
          }
        }}
        footer={
          plan?.canPublish ? (
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'publish',
                  sort: 0,
                  icon: 'CloudUploadOutlined',
                  type: 'primary',
                  disabled: detailScope.busy,
                  text: t('dna.runtime.action.publishReviewed', '执行已评审迁移'),
                },
              ]}
              onButtonEvents={{publish: () => void publishReviewed()}}
            />
          ) : undefined
        }
      >
        <Spin spinning={detailLoading}>
          {plan ? (
            <>
              <Descriptions size="small" column={2} style={{marginBottom: 16}}>
                <Descriptions.Item label={t('dna.runtime.column.physicalModelId', '模型 ID')}>
                  {plan.physicalModelId}
                </Descriptions.Item>
                <Descriptions.Item label={t('dna.runtime.column.targetVersion', '目标版本')}>
                  {plan.targetVersion}
                </Descriptions.Item>
                <Descriptions.Item label={t('dna.runtime.column.dialectId', '方言')}>
                  {plan.dialectId}
                </Descriptions.Item>
                <Descriptions.Item label={t('dna.runtime.column.risk', '风险')}>
                  <StatusTag {...runtimeStatus(plan.risk, t)} />
                </Descriptions.Item>
              </Descriptions>
              <DataTable<RuntimeStep>
                storageKey="dna.runtime.plan.steps"
                rowKey="sequence"
                query={{
                  mode: 'local',
                  scope: 'complete',
                  fields: {
                    sequence: {type: 'number'},
                    operation: {type: 'string'},
                    logicalObject: {type: 'string'},
                    risk: {type: 'string'},
                    status: {type: 'string'},
                    attempts: {type: 'number'},
                    errorCode: {type: 'string'},
                  },
                }}
                columns={detailColumns}
                dataSource={plan.steps}
                pagination={false}
              />
            </>
          ) : null}
        </Spin>
      </ResourceDrawer>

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

export default function RuntimeGovernance() {
  const scope = useQueryScope();
  return <RuntimeModelsSession key={JSON.stringify(scope)} />;
}
