import {useContext, useRef, useState} from 'react';
import {Alert, Card, Modal, Tabs, Typography} from 'antd';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOwnedData} from '@simplepoint/shared/hooks/useOwnedData';
import {usePageRetention, usePageSelected} from '@simplepoint/shared/page/hooks';
import {createIcon} from '@simplepoint/shared/types/icon';
import {resolveLocalizedText} from '@simplepoint/shared/i18n/localizedText';
import EntitySelect from '../../EntitySelect';
import ResourceDrawer from '../../ResourceDrawer';
import SForm, {type SFormHandle} from '../../SForm';
import TableActions from '../../Table/Actions';
import HelpTip from '../../HelpTip';
import type {DesignDocument} from '../contracts';
import type {FormRelationField} from '../relationContracts';
import {designerFormContext} from '../presentation';
import {sameDesignValue} from '../draftState';
import {DesignerRelationContext} from './Context';
import {relationTargetIdentity, type DesignerRelationDirectory} from './catalog';
import {applyRelationEdit, fieldRelation, relationSourceField, RelationEditError} from './model';
import {changeRelationTarget, compileRelationDraft, relationDraft} from './edit';
import RelationCondition from './Condition';
import ContextFilters from './ContextFilters';
import Mappings from './Mappings';

type Props = {
  document: DesignDocument;
  source: FormRelationField;
  disabled: boolean;
  onChange: (document: DesignDocument) => void;
  onClose: () => void;
};

/** The owning document receives one immutable command; cancel and obsolete scopes never write. */
export default function RelationEditor(props: Props) {
  const directory = useContext(DesignerRelationContext);
  return (
    directory &&
    !fieldRelation(props.document, props.source)?.retiredByCollectionId && (
      <RelationEditorSession key={JSON.stringify([directory.key, props.source])} {...props} directory={directory} />
    )
  );
}

function RelationEditorSession({
  document,
  source,
  disabled,
  onChange,
  onClose,
  directory,
}: Props & {directory: DesignerRelationDirectory}) {
  const {t, locale} = useI18n(),
    selected = usePageSelected();
  const [base] = useState(() => structuredClone(fieldRelation(document, source)));
  const [baseField] = useState(() => structuredClone(relationSourceField(document, source)));
  const [initial] = useState(() => relationDraft(base));
  const [value, setValue] = useState(initial),
    [tab, setTab] = useState('relation');
  const [failure, setFailure] = useState(''),
    [discard, setDiscard] = useState(false);
  const form = useRef<SFormHandle>(null),
    locked = disabled || !selected;
  usePageRetention(false, true);
  const query = useOwnedData(
    ['form-relation-target', directory.key, directory.endpoint, value.target],
    ({signal}) => directory.describe(value.target!, signal),
    {
      enabled: selected && Boolean(value.target),
      retry: false,
      staleTime: 0,
      gcTime: 0,
      refetchOnMount: 'always',
      refetchOnWindowFocus: 'always',
    },
  );
  // A returning tab must reauthorize before exposing target fields or enabling a commit.
  const metadata = selected && !query.isFetching && !query.error ? query.data : undefined;
  const close = () => {
    if (!selected) return;
    if (sameDesignValue(value, initial)) onClose();
    else setDiscard(true);
  };
  const update = (next: typeof value) => {
    if (!locked) {
      setValue(next);
      setFailure('');
    }
  };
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
  const apply = () => {
    if (locked || !metadata || !baseField) return;
    try {
      onChange(
        applyRelationEdit(document, source, baseField, base, compileRelationDraft(value, source, metadata, document)),
      );
      onClose();
    } catch (error) {
      setFailure(
        error instanceof RelationEditError && error.code === 'conflict'
          ? t('app.designer.dataConflict', '该定义已发生变化，请关闭后重新编辑。')
          : t('app.relation.invalid', '请检查目标资源、显示字段、筛选条件和关联校验规则。'),
      );
    }
  };

  const filterBadgeCount = (value.candidate ? 1 : 0) + value.contextFilters.length + (value.qualification ? 1 : 0);
  const mappingCount = value.mappings?.length ?? 0;

  return (
    <>
      <ResourceDrawer
        open={selected}
        placement="right"
        collapsible
        defaultWidth={960}
        rootClassName="sp-form-relation-modal"
        locked={discard}
        title={`${baseField?.label ?? ''} · ${t('app.relation.configure', '配置关联')}`}
        onClose={close}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {key: 'cancel', icon: 'CloseOutlined', sort: 0, text: t('app.designer.cancelData', '取消')},
              {
                key: 'apply',
                icon: 'CheckOutlined',
                sort: 1,
                type: 'primary',
                text: t('app.designer.applyData', '应用修改'),
                disabled: locked || !metadata,
              },
            ]}
            onButtonEvents={{
              cancel: close,
              apply: () => {
                if (!locked && metadata) form.current?.submit();
              },
            }}
          />
        }
      >
        {failure && <Alert type="error" showIcon title={failure} style={{marginBottom: 12}} />}
        {value.target && query.isFetching && (
          <Alert type="info" showIcon title={t('loading', '加载中')} style={{marginBottom: 12}} />
        )}
        {value.target && query.error && (
          <Alert
            type="error"
            showIcon
            title={t('app.relation.metadataFailed', '目标资源定义加载失败，请重试。')}
            style={{marginBottom: 12}}
            action={
              <TableActions
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[
                  {
                    key: 'retry',
                    icon: 'ReloadOutlined',
                    sort: 0,
                    text: t('table.retry', '重试'),
                    disabled: locked || query.isFetching,
                  },
                ]}
                onButtonEvents={{
                  retry: () => {
                    if (!locked) void query.refetch();
                  },
                }}
              />
            }
          />
        )}
        <Tabs
          activeKey={tab}
          onChange={setTab}
          items={[
            {
              key: 'relation',
              icon: createIcon('DatabaseOutlined'),
              label: t('app.relation.tabDataSource', '数据来源'),
              forceRender: true,
              children: (
                <>
                  <div className="sp-form-relation-target">
                    <label htmlFor="relation_target">{t('app.relation.target', '目标业务资源')}</label>
                    <div>
                      <EntitySelect
                        id="relation_target"
                        endpoint={directory.endpoint}
                        source={directory.source}
                        disabled={locked}
                        value={value.target?.accessResourceId}
                        onChange={(id, option) => {
                          if (!locked)
                            update(
                              changeRelationTarget(
                                value,
                                id ? relationTargetIdentity(option?.metadata?.target) : undefined,
                              ),
                            );
                        }}
                      />
                    </div>
                  </div>
                  <SForm
                    formContext={designerFormContext}
                    ref={form}
                    idPrefix="relation_settings"
                    hideSubmit
                    disabled={locked || !metadata}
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
                          title: t('app.relation.searchFields', '搜索字段'),
                          maxItems: 8,
                          uniqueItems: true,
                          items: multiSelectItems(searchableOptions, value.searchFieldIds),
                        },
                        displayFieldIds: {
                          type: 'array',
                          title: t('app.relation.displayFields', '下拉展示列'),
                          maxItems: 12,
                          uniqueItems: true,
                          items: multiSelectItems(fieldOptions, value.displayFieldIds),
                        },
                        allowDrillThrough: {
                          type: 'boolean',
                          title: t('app.relation.drillThrough', '允许打开关联详情'),
                          description: t('app.relation.drillThroughHint', '仍需目标资源、数据及字段的有效读取权限。'),
                        },
                        autoSelectSingle: {
                          type: 'boolean',
                          title: t('app.relation.autoSelectSingle', '唯一候选自动选中'),
                          description: t(
                            'app.relation.autoSelectSingleHint',
                            '当候选记录仅有一条且当前未选值时自动选中并带出关联字段。',
                          ),
                        },
                      },
                    }}
                    formData={value}
                    onError={() => setTab('relation')}
                    onChange={({formData}, changed) => {
                      if (changed && formData && !locked && metadata)
                        update({
                          ...value,
                          cardinality: formData.cardinality,
                          labelFieldId: formData.labelFieldId,
                          searchFieldIds: formData.searchFieldIds ?? [],
                          displayFieldIds: formData.displayFieldIds ?? [],
                          allowDrillThrough: Boolean(formData.allowDrillThrough),
                          autoSelectSingle: Boolean(formData.autoSelectSingle),
                        });
                    }}
                    onSubmit={apply}
                  />
                  {value.cardinality === 'ONE_TO_ONE' && (
                    <HelpTip>
                      {t(
                        'app.relation.uniqueHint',
                        '同一租户内，一个目标只能被该关系引用一次。明细中的唯一性覆盖全部父记录。',
                      )}
                    </HelpTip>
                  )}
                </>
              ),
            },
            {
              key: 'filters',
              icon: createIcon('FilterOutlined'),
              label: filterBadgeCount
                ? `${t('app.relation.tabFiltersShort', '筛选校验')} (${filterBadgeCount})`
                : t('app.relation.tabFiltersShort', '筛选校验'),
              children: (
                <div className="sp-form-relation-filter-stack">
                  <Card
                    size="small"
                    data-relation-card="candidate"
                    title={t('app.relation.candidateCardTitle', '1. 固定筛选条件（限制下拉可选项）')}
                  >
                    <Typography.Paragraph type="secondary" style={{marginBottom: 8}}>
                      {t(
                        'app.relation.candidateHint',
                        '仅限制选择时的候选列表（例如只显示“启用中”的供应商），不影响已保存的历史引用。',
                      )}
                    </Typography.Paragraph>
                    <SForm
                      formContext={designerFormContext}
                      hideSubmit
                      disabled={locked || !metadata}
                      idPrefix="relation_candidate"
                      schema={{
                        type: 'object',
                        properties: {
                          enabled: {type: 'boolean', title: t('app.relation.enableCondition', '启用固定筛选条件')},
                        },
                      }}
                      formData={{enabled: Boolean(value.candidate)}}
                      onChange={({formData}, changed) => {
                        if (changed && formData && !locked && metadata)
                          update({
                            ...value,
                            candidate: formData.enabled ? (value.candidate ?? {op: 'and', children: []}) : undefined,
                          });
                      }}
                    />
                    {metadata && value.candidate && (
                      <RelationCondition
                        metadata={metadata}
                        value={value.candidate}
                        disabled={locked}
                        onChange={(condition) => update({...value, candidate: condition})}
                      />
                    )}
                  </Card>

                  <Card
                    size="small"
                    data-relation-card="context"
                    title={t('app.relation.contextCardTitle', '2. 随当前表单字段联动筛选')}
                  >
                    <Typography.Paragraph type="secondary" style={{marginBottom: 8}}>
                      {t(
                        'app.relation.contextCardHint',
                        '根据当前表单已选字段动态过滤候选列表（例如先选“客户”后，再只显示该客户的“合同”）。',
                      )}
                    </Typography.Paragraph>
                    <ContextFilters
                      document={document}
                      source={source}
                      metadata={metadata}
                      value={value.contextFilters}
                      disabled={locked}
                      onChange={(contextFilters) => update({...value, contextFilters})}
                    />
                  </Card>

                  <Card
                    size="small"
                    data-relation-card="qualification"
                    title={t('app.relation.qualificationCardTitle', '3. 提交时服务端复验（防绕过校验）')}
                  >
                    <Typography.Paragraph type="secondary" style={{marginBottom: 8}}>
                      {t(
                        'app.relation.qualificationHint',
                        '由服务端在保存或提交审批时强制复验所选目标是否满足条件，防止目标状态失效后仍被提交。',
                      )}
                    </Typography.Paragraph>
                    <SForm
                      formContext={designerFormContext}
                      hideSubmit
                      disabled={locked || !metadata}
                      idPrefix="relation_qualification"
                      schema={{
                        type: 'object',
                        properties: {
                          enabled: {type: 'boolean', title: t('app.relation.enableQualification', '启用服务端复验')},
                          ...(value.qualification
                            ? {
                                recheck: {
                                  type: 'string' as const,
                                  title: t('app.relation.recheck', '重新校验时机'),
                                  oneOf: [
                                    {const: 'ON_CHANGE', title: t('app.relation.onChange', '新建或变更关联时')},
                                    {
                                      const: 'ON_SUBMIT',
                                      title: t('app.relation.onSubmit', '新建、变更关联及提交审批时'),
                                    },
                                    {const: 'ALWAYS', title: t('app.relation.always', '每次保存或提交时')},
                                  ],
                                },
                              }
                            : {}),
                        },
                      }}
                      formData={{enabled: Boolean(value.qualification), recheck: value.recheck}}
                      onChange={({formData}, changed) => {
                        if (changed && formData && !locked && metadata)
                          update({
                            ...value,
                            qualification: formData.enabled
                              ? (value.qualification ?? {op: 'and', children: []})
                              : undefined,
                            recheck: formData.recheck ?? value.recheck,
                          });
                      }}
                    />
                    {metadata && value.qualification && (
                      <RelationCondition
                        metadata={metadata}
                        value={value.qualification}
                        disabled={locked}
                        onChange={(condition) => update({...value, qualification: condition})}
                      />
                    )}
                  </Card>
                </div>
              ),
            },
            {
              key: 'mappings',
              icon: createIcon('SwapOutlined'),
              label: mappingCount
                ? `${t('app.relation.tabAutofill', '自动带出')} (${mappingCount})`
                : t('app.relation.tabAutofill', '自动带出'),
              children: (
                <Mappings
                  document={document}
                  source={source}
                  relationId={value.relationId}
                  metadata={metadata}
                  value={value.mappings ?? []}
                  disabled={locked}
                  onChange={(mappings) => update({...value, mappings})}
                />
              ),
            },
          ]}
        />
      </ResourceDrawer>
      <Modal
        open={discard && selected}
        wrapClassName="sp-form-data-discard"
        title={t('app.designer.discardDataEdit', '放弃尚未应用的修改？')}
        onCancel={() => setDiscard(false)}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {key: 'continue', icon: 'EditOutlined', sort: 0, text: t('app.designer.continueDataEdit', '继续编辑')},
              {
                key: 'discard',
                icon: 'DeleteOutlined',
                sort: 1,
                danger: true,
                text: t('app.designer.discardData', '放弃修改'),
              },
            ]}
            onButtonEvents={{
              continue: () => setDiscard(false),
              discard: () => {
                if (selected) onClose();
              },
            }}
          />
        }
      />
    </>
  );
}
