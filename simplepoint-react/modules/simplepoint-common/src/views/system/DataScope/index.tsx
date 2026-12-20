import type {RJSFSchema} from '@rjsf/utils';
import SimpleTable from '@simplepoint/components/SimpleTable';
import type {SimpleTableBeforeSubmitContext} from '@simplepoint/components/SimpleTable/types';
import TableActions from '@simplepoint/components/Table/Actions';
import api from '@/api/index';
import {useCallback, useEffect, useMemo, useRef, useState} from 'react';
import {Alert} from 'antd';
import {get, post} from '@simplepoint/shared/api/methods';
import {useOwnedData} from '@simplepoint/shared/hooks/useOwnedData';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {usePageActive} from '@simplepoint/shared/page/hooks';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {usePermissionLabels} from '@simplepoint/shared/hooks/usePermissionLabels';
import {expressionLabels, expressionWords, contextNames, type PermissionMetadataField} from '@simplepoint/shared/i18n/permissionLabels';
import EffectiveScopePreview, {type EffectiveScopePreviewHandle} from './EffectiveScopePreview';
import {prepareScopeData, scopeFormSchema, scopeFormUiSchema, scopeTableSchema, type ScopeDraftRecord} from './model';

const baseConfig = api['rbac-data-scopes'];
const expressionBase = `${baseConfig.baseUrl}/expression`;

export default function DataScopePage() {
  return <DataScopeSession key={JSON.stringify(useQueryScope())} />;
}
function DataScopeSession() {
  const operation = useOperationScope(), active = usePageActive();
  const {ensure, locale, t} = useI18n();
  const preview = useRef(false), interaction = useRef(false);
  const previewRef = useRef<EffectiveScopePreviewHandle>(null);
  const [previewOpen, setPreviewOpen] = useState(false), [locked, setLocked] = useState(false);
  const onPreview = useCallback((open: boolean) => {preview.current = open; setPreviewOpen(open);}, []);
  const onLock = useCallback((busy: boolean) => {interaction.current = busy; setLocked(busy);}, []);
  const {labels, data: presentation} = usePermissionLabels();
  useEffect(() => {void ensure([...baseConfig.i18nNamespaces, 'permissions']);}, [ensure, locale]);
  const {data: catalog, error, refetch} = useOwnedData<Record<string, unknown>>(['permission-expression-catalog'],
    ({signal}) => get(`${expressionBase}/catalog`, undefined, {signal, notifyOnError: false}), {staleTime: 30_000, retry: false});
  const schemaTransform = useCallback((schema: RJSFSchema) => scopeTableSchema(schema, labels.scope), [labels]);
  const displayExpression = (value: string, row: {resourceCode?: string}) => {
    if (!value) return '—';
    const fields: Record<string, PermissionMetadataField> = Object.assign(
      {},
      ...(presentation?.pages[row.resourceCode ?? '']?.models ?? []).map(model => model.properties),
    );
    return expressionLabels(Object.fromEntries(Object.entries(fields).map(([name, field]) => [name, labels.field(name, field, row.resourceCode)])),
      Object.fromEntries(contextNames.map(name => [name, labels.context(name)])), expressionWords(t)).encode(value);
  };
  const pages = useMemo(() => Object.keys(catalog ?? {}).map(code => ({const: code, title: labels.page(code)})), [catalog, labels]);
  const formSchemaTransform = useCallback((schema: RJSFSchema, editing: ScopeDraftRecord | null) => scopeFormSchema(schema, editing, pages), [pages]);
  const beforeSubmit = useCallback(async ({formData, signal}: SimpleTableBeforeSubmitContext) => {
    const draft = formData as ScopeDraftRecord;
    if (draft?.type === 'EXPRESSION') {
      const result = await post<{expression: string}>(`${expressionBase}/validate`,
        {resourceCode: draft.resourceCode, expression: draft.expression}, {signal, notifyOnError: false});
      return {...draft, expression: result.expression, customDeptIds: []};
    }
    return prepareScopeData(draft);
  }, []);
  return <div className="data-scope-page" style={{height: '100%', width: '100%', minWidth: 0, minHeight: 0, display: 'flex', flexDirection: 'column'}}>
    {error && <Alert type="error" title={t('data-scopes.expression.loadFailed', '字段元数据加载失败')}
      action={<TableActions selectedKeys={[]} selectedRows={[]} buttons={[{key: 'retry', sort: 0, text: t('table.retry', '重试'), onClick: () => {
        if (operation.current() && operation.isSelected() && active) void refetch();
      }}]} />} />}
    <div style={{flex: 1, minHeight: 0, minWidth: 0}}>
      <SimpleTable {...baseConfig} drawerWidth="min(960px, 100vw)" confirmDiscard
        schemaStaleTime={30_000} allowTabEviction={!previewOpen}
        onInteractionLockChange={onLock}
        isButtonDisabled={button => preview.current || (button.key === 'effective' && (interaction.current || locked || !operation.selected))}
        customButtonEvents={{
          effective: () => previewRef.current?.open(),
        }}
        rowSelection={{isRowSelectable: () => !preview.current}}
        initialValues={{type: 'SELF', customDeptIds: []}}
        submitRefreshTargets={{page: true, schema: false}} deleteRefreshTargets={{page: true, schema: false}}
        schemaTransform={schemaTransform}
        columnOverrides={{
          type: {render: value => labels.scope(value)},
          expression: {render: displayExpression},
          customDeptIds: {
            render: (value: unknown) => {
              if (!Array.isArray(value) || value.length === 0) return '—';
              return value
                .map(id => {
                  const key = String(id);
                  return presentation?.organizations?.[key] || t('permissions.unavailable', '名称暂不可用');
                })
                .join('、');
            },
          },
        }}
        formSchemaTransform={formSchemaTransform} beforeSubmit={beforeSubmit}
        formDataTransform={(next, previous) => next?.resourceCode !== previous?.resourceCode ? {...next, expression: ''} : next}
        formUiSchema={scopeFormUiSchema} />
    </div>
    <EffectiveScopePreview ref={previewRef} isBlocked={() => interaction.current || locked} onOpenChange={onPreview} />
  </div>;
}
