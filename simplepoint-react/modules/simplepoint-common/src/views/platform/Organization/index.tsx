import api from '@/api';
import SimpleTable from '@simplepoint/components/SimpleTable';
import type {SimpleTablePageRequest} from '@simplepoint/components/SimpleTable/types';
import type {OrganizationOption} from '@simplepoint/components/OrganizationSelect';
import {get} from '@simplepoint/shared/api/methods';
import {normalizePage, type RawPage} from '@simplepoint/shared/types/request';
import type {Key} from 'react';
import {useCallback, useRef, useState, useSyncExternalStore} from 'react';
import {EMPTY_QUERY_SCOPE, getQueryScopeSnapshot, subscribeQueryScope} from '@simplepoint/shared/api/queryScope';
import OrganizationMembersPanel from './OrganizationMembersPanel';
import OrganizationInfoPanel, {type OrganizationDetails} from './OrganizationInfoPanel';
import {useQueryClient} from '@tanstack/react-query';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {useSchema} from '@simplepoint/shared/hooks/useSchema';
import {scopedQueryKey} from '@simplepoint/shared/api/queryScope';
import './index.css';

const baseConfig = api['platform.organizations'];
const treeEndpoint = `${baseConfig.baseUrl}/tree`;

type OrganizationRow = OrganizationOption & {
  children?: OrganizationRow[];
};

const canIdentify = (record: OrganizationRow) => !!record.id && record.id !== '***';
const hasChildren = (record: OrganizationRow) => canIdentify(record) && record.hasChildren;

const App = () => {
  const scope = useSyncExternalStore(subscribeQueryScope, getQueryScopeSnapshot, () => EMPTY_QUERY_SCOPE);
  return <OrganizationWorkspace key={scope} scope={scope}/>;
};

const OrganizationWorkspace = ({scope}: {scope: string}) => {
  const [drawerOpen, setDrawerOpen] = useState(false);
  const [tableBlocked, setTableBlocked] = useState(false);
  const client = useQueryClient(), queryScope = useQueryScope();
  const organizationSchema = useSchema(baseConfig.baseUrl);
  const leaderField = organizationSchema.data?.schema.properties?.leaderId;
  const [editingRecord, setEditingRecord] = useState<OrganizationRow | null>(null);
  const [initialValues, setInitialValues] = useState<Record<string, unknown>>({});
  const [treeMode, setTreeMode] = useState(true);
  const [selectedOrganization, setSelectedOrganization] = useState<OrganizationRow>();
  const [membersBlocked, setMembersBlocked] = useState(false), membersBlockedRef = useRef(false);
  const onMembersBlocked = useCallback((blocked: boolean) => {membersBlockedRef.current = blocked; setMembersBlocked(blocked);}, []);

  const loadPage = useCallback(async ({page, size, filters, sort, signal}: SimpleTablePageRequest) => {
    const flat = Object.keys(filters).length > 0 || (Array.isArray(sort) ? sort.length > 0 : Boolean(sort));
    setTreeMode(!flat);
    return normalizePage(await get<RawPage<OrganizationRow>>(flat ? baseConfig.baseUrl : treeEndpoint, {
      ...filters, page, size, ...(sort ? {sort} : {}),
    }, {signal}));
  }, []);

  const loadChildrenPage = useCallback(async (record: OrganizationRow, page: number, signal: AbortSignal) => {
    const result = normalizePage(await get<RawPage<OrganizationRow>>(treeEndpoint, {
      treeParentId: record.id, page, size: 50,
    }, {signal}));
    return {content: result.content, hasNext: result.page.number + 1 < result.page.totalPages};
  }, []);

  const customButtonEvents = {
    add: (_keys: Key[], rows: OrganizationRow[]) => {
      if (membersBlockedRef.current) return;
      setEditingRecord(null);
      setInitialValues({
        parentId: rows?.[0]?.id ?? undefined,
        enabled: true,
      });
      setDrawerOpen(true);
    },
  };

  const formSchemaTransform = useCallback((
    schema: {properties?: Record<string, Record<string, unknown> & {'x-ui'?: Record<string, unknown> & {options?: Record<string, unknown>}}>; [key: string]: unknown},
    currentEditing: OrganizationRow | null,
  ) => {
    const parentId = schema?.properties?.parentId;
    if (!parentId) return schema;
    const xUi = parentId['x-ui'] ?? {};
    return {
      ...schema,
      properties: {
        ...schema.properties,
        parentId: {
          ...parentId,
          'x-ui': {
            ...xUi,
            widget: 'OrganizationSelect',
            options: {
              ...(xUi.options ?? {}),
              ...(currentEditing?.id ? {excludeId: String(currentEditing.id)} : {}),
            },
          },
        },
      },
    };
  }, []);

  const handleDrawerOpenChange = (open: boolean) => {
    setDrawerOpen(open);
    if (!open) {
      setEditingRecord(null);
      setInitialValues({});
    }
  };

  return <div className="organization-workspace">
    <div className="organization-workspace-list">
    <SimpleTable
      {...baseConfig}
      loadPage={loadPage}
      loadEditingRecord={async (record, signal) => (await get<OrganizationDetails>(`${baseConfig.baseUrl}/${encodeURIComponent(record.id)}`, undefined, {signal})).record as OrganizationRow}
      defaultSubmitDataTransform={data => leaderField && typeof leaderField === 'object' && !leaderField.readOnly && leaderField['x-field-access'] !== 'MASKED'
        ? {...data, leaderId: data.leaderId ?? null} : data}
      afterSubmit={() => client.invalidateQueries({queryKey: scopedQueryKey(queryScope, ['organization-detail'])})}
      onInteractionLockChange={setTableBlocked}
      onReadAccessDenied={() => setSelectedOrganization(undefined)}
      tree={treeMode ? {hasChildren, loadChildrenPage} : undefined}
      drawerOpen={drawerOpen}
      onDrawerOpenChange={handleDrawerOpenChange}
      editingRecord={editingRecord}
      onEditingRecordChange={setEditingRecord}
      initialValues={initialValues}
      customButtonEvents={customButtonEvents}
      formSchemaTransform={formSchemaTransform}
      isButtonDisabled={() => membersBlocked}
      rowSelection={{selectedKeys: selectedOrganization ? [selectedOrganization.id] : [], isRowSelectable: record => !membersBlockedRef.current && canIdentify(record)}}
      onSelectionChange={(_keys, rows) => {if (!membersBlockedRef.current) setSelectedOrganization(rows[rows.length - 1]);}}
    />
    </div>
    <div className="organization-workspace-detail">
      <OrganizationInfoPanel key={selectedOrganization?.id ?? 'none'} organizationId={selectedOrganization?.id} baseUrl={baseConfig.baseUrl}/>
      <OrganizationMembersPanel organization={selectedOrganization} scope={scope} onBlockedChange={onMembersBlocked} externalBlocked={tableBlocked}/>
    </div>
  </div>;
};

export default App;
