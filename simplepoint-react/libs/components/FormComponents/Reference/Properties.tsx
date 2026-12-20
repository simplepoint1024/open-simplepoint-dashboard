import {useContext} from 'react';
import {Alert, Card, Typography} from 'antd';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {resolveLocalizedText} from '@simplepoint/shared/i18n/localizedText';
import EntitySelect from '../../EntitySelect';
import HelpTip from '../../HelpTip';
import SForm from '../../SForm';
import TableActions from '../../Table/Actions';
import type {DesignerPropertyEditorProps} from '../../FormDesigner/extensions';
import {designerFormContext} from '../../FormDesigner/presentation';
import {InlineRelationContext, type InlineRelationState} from '../../FormDesigner/relations/InlineRelationContext';
import {relationTargetIdentity} from '../../FormDesigner/relations/catalog';
import {changeRelationTarget} from '../../FormDesigner/relations/edit';
import RelationCondition from '../../FormDesigner/relations/Condition';
import ContextFilters from '../../FormDesigner/relations/ContextFilters';
import Mappings from '../../FormDesigner/relations/Mappings';

function InlineRelationStatusBanner({state}: {state: InlineRelationState}) {
  const {t} = useI18n();
  return (
    <>
      {state.loading ? <Alert type="info" showIcon title={t('loading', '加载中')} /> : null}
      {state.metadataError ? (
        <Alert
          type="error"
          showIcon
          title={t('app.relation.metadataFailed', '目标资源定义加载失败，请重试。')}
          action={
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'retry',
                  icon: 'ReloadOutlined',
                  sort: 0,
                  size: 'small',
                  text: t('table.retry', '重试'),
                  disabled: state.disabled || state.loading,
                },
              ]}
              onButtonEvents={{retry: state.retryMetadata}}
            />
          }
        />
      ) : null}
      {state.status !== 'synced' && state.statusMessage ? (
        <Alert
          type={state.status === 'error' ? 'error' : 'warning'}
          showIcon
          title={state.statusMessage}
          action={
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'discard',
                  icon: 'UndoOutlined',
                  sort: 0,
                  size: 'small',
                  text: t('app.relation.discardIncomplete', '恢复原配置'),
                },
              ]}
              onButtonEvents={{discard: state.discardIncomplete}}
            />
          }
        />
      ) : null}
    </>
  );
}

/** Tab 1: 数据来源 — target form selection, cardinality, display/search fields and quick toggles. */
export function ReferenceDataSourceProperties({node}: DesignerPropertyEditorProps) {
  const {t, locale} = useI18n();
  const state = useContext(InlineRelationContext);
  if (!node.fieldId || !state) return null;
  if (state.retired) {
    return (
      <Alert type="info" showIcon title={t('app.relation.collection.retiredSource', '此引用字段已配置为停用。')} />
    );
  }
  const {directory, draft, metadata, disabled, updateDraft} = state;
  const options = (searchable = false) =>
    metadata?.fields
      .filter((field) => !searchable || field.searchable)
      .map((field) => ({
        const: field.fieldId,
        title: resolveLocalizedText(field.labelLocalization, locale, undefined, 'TENANT', field.label).text,
      })) ?? [];
  const fieldOptions = options();
  const searchableOptions = options(true);
  const multiSelectItems = (items: {const: string; title: string}[], selected?: string[]) => {
    if (items.length > 0) return {type: 'string' as const, oneOf: items};
    const preserved = (selected ?? []).filter(Boolean).map((id) => ({const: id, title: id}));
    return preserved.length > 0 ? {type: 'string' as const, oneOf: preserved} : {type: 'string' as const};
  };

  return (
    <div className="sp-form-relation-inline" data-relation-panel="dataSource">
      <InlineRelationStatusBanner state={state} />
      {directory ? (
        <div className="sp-form-relation-target">
          <label htmlFor="relation_target">{t('app.relation.target', '目标业务表单')}</label>
          <div>
            <EntitySelect
              id="relation_target"
              endpoint={directory.endpoint}
              source={directory.source}
              disabled={disabled}
              value={draft.target?.accessResourceId}
              onChange={(id, option) => {
                if (!disabled) {
                  updateDraft((current) =>
                    changeRelationTarget(current, id ? relationTargetIdentity(option?.metadata?.target) : undefined),
                  );
                }
              }}
            />
          </div>
        </div>
      ) : (
        <Alert
          type="info"
          showIcon
          title={t('app.relation.directoryUnavailable', '当前设计环境未提供可关联的目标表单目录。')}
        />
      )}

      {draft.target ? (
        <>
          <SForm
            formContext={designerFormContext}
            key={`ref-source:${node.componentId}:${draft.target.accessResourceId}:${Boolean(metadata)}`}
            idPrefix="relation_settings"
            hideSubmit
            disabled={disabled || !metadata}
            schema={{
              type: 'object',
              required: ['cardinality', 'labelFieldId'],
              properties: {
                cardinality: {
                  type: 'string',
                  title: t('app.relation.cardinality', '关系类型'),
                  oneOf: [
                    {
                      const: 'MANY_TO_ONE',
                      title: t('app.relation.manyToOneDesc', '多对一（多条单据可引用同一目标记录）'),
                    },
                    {
                      const: 'ONE_TO_ONE',
                      title: t('app.relation.oneToOneDesc', '一对一（每条目标记录仅可被引用一次）'),
                    },
                  ],
                },
                labelFieldId: {
                  type: 'string',
                  minLength: 1,
                  title: t('app.relation.labelField', '显示名称字段'),
                  oneOf: [{const: '', title: t('app.relation.chooseField', '请选择字段')}, ...fieldOptions],
                },
                searchFieldIds: {
                  type: 'array',
                  title: t('app.relation.searchFields', '支持搜索的字段'),
                  maxItems: 8,
                  uniqueItems: true,
                  items: multiSelectItems(searchableOptions, draft.searchFieldIds),
                },
                displayFieldIds: {
                  type: 'array',
                  title: t('app.relation.displayFields', '下拉展示列'),
                  maxItems: 12,
                  uniqueItems: true,
                  items: multiSelectItems(fieldOptions, draft.displayFieldIds),
                },
                autoSelectSingle: {
                  type: 'boolean',
                  title: t('app.relation.autoSelectSingle', '唯一候选自动选中'),
                  description: t(
                    'app.relation.autoSelectSingleHint',
                    '当候选记录仅有一条且当前未选值时自动选中并带出关联字段。',
                  ),
                },
                allowDrillThrough: {
                  type: 'boolean',
                  title: t('app.relation.drillThrough', '允许打开关联详情'),
                  description: t('app.relation.drillThroughHint', '仍需目标资源、数据及字段的有效读取权限。'),
                },
              },
            }}
            formData={draft}
            onChange={({formData}, changed) => {
              if (!changed || !formData || disabled || !metadata) return;
              updateDraft((current) => ({
                ...current,
                cardinality: formData.cardinality,
                labelFieldId: formData.labelFieldId,
                searchFieldIds: formData.searchFieldIds ?? [],
                displayFieldIds: formData.displayFieldIds ?? [],
                allowDrillThrough: Boolean(formData.allowDrillThrough),
                autoSelectSingle: Boolean(formData.autoSelectSingle),
              }));
            }}
          />
          {draft.cardinality === 'ONE_TO_ONE' ? (
            <HelpTip>
              {t('app.relation.uniqueHint', '同一租户内，一个目标只能被该关系引用一次。明细中的唯一性覆盖全部父记录。')}
            </HelpTip>
          ) : null}
        </>
      ) : (
        <Typography.Text type="secondary" className="sp-form-inspector-muted">
          {t(
            'app.relation.unconfiguredHint',
            '选择目标业务表单后，可设置下拉展示字段、筛选联动，以及选中后自动带出数据。',
          )}
        </Typography.Text>
      )}
    </div>
  );
}

/** Tab 2: 筛选校验 — fixed filter, dynamic form-field filter, and submit-time server verification. */
export function ReferenceFiltersProperties({node, document}: DesignerPropertyEditorProps) {
  const {t} = useI18n();
  const state = useContext(InlineRelationContext);
  if (!node.fieldId || !state) return null;
  if (state.retired) {
    return (
      <Alert type="info" showIcon title={t('app.relation.collection.retiredSource', '此引用字段已配置为停用。')} />
    );
  }
  const {draft, metadata, disabled, source, updateDraft} = state;
  if (!draft.target) {
    return (
      <div className="sp-form-relation-inline" data-relation-panel="filters">
        <Alert
          type="info"
          showIcon
          title={t('app.relation.selectTargetFirst', '请先在「数据来源」中选择目标业务表单，再配置筛选与校验。')}
        />
      </div>
    );
  }

  return (
    <div className="sp-form-relation-inline" data-relation-panel="filters">
      <InlineRelationStatusBanner state={state} />
      <div className="sp-form-relation-filter-stack">
        <Card
          size="small"
          data-relation-card="candidate"
          title={t('app.relation.candidateCardTitle', '1. 固定筛选条件（限制下拉可选项）')}
        >
          <Typography.Paragraph type="secondary" className="sp-form-inspector-muted" style={{marginBottom: 8}}>
            {t(
              'app.relation.candidateHint',
              '仅限制选择时的候选列表（例如只显示“启用中”的供应商），不影响已保存的历史引用。',
            )}
          </Typography.Paragraph>
          <SForm
            formContext={designerFormContext}
            hideSubmit
            disabled={disabled || !metadata}
            idPrefix="relation_candidate"
            schema={{
              type: 'object',
              properties: {
                enabled: {type: 'boolean', title: t('app.relation.enableCondition', '启用固定筛选条件')},
              },
            }}
            formData={{enabled: Boolean(draft.candidate)}}
            onChange={({formData}, changed) => {
              if (changed && formData && !disabled && metadata) {
                updateDraft((current) => ({
                  ...current,
                  candidate: formData.enabled ? (current.candidate ?? {op: 'and', children: []}) : undefined,
                }));
              }
            }}
          />
          {metadata && draft.candidate ? (
            <div className="sp-form-compact-condition">
              <RelationCondition
                metadata={metadata}
                value={draft.candidate}
                disabled={disabled}
                onChange={(condition) => updateDraft((current) => ({...current, candidate: condition}))}
              />
            </div>
          ) : null}
        </Card>

        <Card
          size="small"
          data-relation-card="context"
          title={t('app.relation.contextCardTitle', '2. 随当前表单字段联动筛选')}
        >
          <Typography.Paragraph type="secondary" className="sp-form-inspector-muted" style={{marginBottom: 8}}>
            {t(
              'app.relation.contextCardHint',
              '根据当前表单已选字段动态过滤候选列表（例如先选“客户”后，再只显示该客户的“合同”）。',
            )}
          </Typography.Paragraph>
          <ContextFilters
            compact
            document={document}
            source={source}
            metadata={metadata}
            value={draft.contextFilters}
            disabled={disabled}
            onChange={(contextFilters) => updateDraft((current) => ({...current, contextFilters}))}
          />
        </Card>

        <Card
          size="small"
          data-relation-card="qualification"
          title={t('app.relation.qualificationCardTitle', '3. 提交时服务端复验（防绕过校验）')}
        >
          <Typography.Paragraph type="secondary" className="sp-form-inspector-muted" style={{marginBottom: 8}}>
            {t(
              'app.relation.qualificationHint',
              '由服务端在保存或提交审批时强制复验所选目标是否满足条件，防止目标状态失效后仍被提交。',
            )}
          </Typography.Paragraph>
          <SForm
            formContext={designerFormContext}
            hideSubmit
            disabled={disabled || !metadata}
            idPrefix="relation_qualification"
            schema={{
              type: 'object',
              properties: {
                enabled: {type: 'boolean', title: t('app.relation.enableQualification', '启用服务端复验')},
                ...(draft.qualification
                  ? {
                      recheck: {
                        type: 'string' as const,
                        title: t('app.relation.recheck', '重新校验时机'),
                        oneOf: [
                          {const: 'ON_CHANGE', title: t('app.relation.onChange', '新建或变更关联时')},
                          {const: 'ON_SUBMIT', title: t('app.relation.onSubmit', '新建、变更关联及提交审批时')},
                          {const: 'ALWAYS', title: t('app.relation.always', '每次保存或提交时')},
                        ],
                      },
                    }
                  : {}),
              },
            }}
            formData={{enabled: Boolean(draft.qualification), recheck: draft.recheck}}
            onChange={({formData}, changed) => {
              if (changed && formData && !disabled && metadata) {
                updateDraft((current) => ({
                  ...current,
                  qualification: formData.enabled ? (current.qualification ?? {op: 'and', children: []}) : undefined,
                  recheck: formData.recheck ?? current.recheck,
                }));
              }
            }}
          />
          {metadata && draft.qualification ? (
            <div className="sp-form-compact-condition">
              <RelationCondition
                metadata={metadata}
                value={draft.qualification}
                disabled={disabled}
                onChange={(condition) => updateDraft((current) => ({...current, qualification: condition}))}
              />
            </div>
          ) : null}
        </Card>
      </div>
    </div>
  );
}

/** Tab 3: 自动带出 — inline field autofill mappings without opening any extra drawer. */
export function ReferenceAutofillProperties({node, document}: DesignerPropertyEditorProps) {
  const {t} = useI18n();
  const state = useContext(InlineRelationContext);
  if (!node.fieldId || !state) return null;
  if (state.retired) {
    return (
      <Alert type="info" showIcon title={t('app.relation.collection.retiredSource', '此引用字段已配置为停用。')} />
    );
  }
  const {draft, metadata, disabled, source, updateDraft} = state;
  if (!draft.target) {
    return (
      <div className="sp-form-relation-inline" data-relation-panel="autofill">
        <Alert
          type="info"
          showIcon
          title={t(
            'app.relation.selectTargetFirstAutofill',
            '请先在「数据来源」中选择目标业务表单，再配置选中后自动带出的字段。',
          )}
        />
      </div>
    );
  }

  return (
    <div className="sp-form-relation-inline" data-relation-panel="autofill">
      <InlineRelationStatusBanner state={state} />
      <Mappings
        compact
        document={document}
        source={source}
        relationId={draft.relationId}
        metadata={metadata}
        value={draft.mappings ?? []}
        disabled={disabled}
        onChange={(mappings) => updateDraft((current) => ({...current, mappings}))}
      />
    </div>
  );
}

export default ReferenceDataSourceProperties;
