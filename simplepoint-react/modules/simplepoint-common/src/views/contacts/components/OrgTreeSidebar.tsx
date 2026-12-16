import {Empty, Space, Spin, Switch, Tree, Typography} from 'antd';
import type {DataNode, EventDataNode} from 'antd/es/tree';
import TableActions from '@simplepoint/components/Table/Actions';
import type {TableButtonProps} from '@simplepoint/components/Table';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import type {ContactOrgNode} from '@/api/contacts';
import {ALL_ORG_KEY, resolveSelectedOrgId} from './model';

export type OrgTreeNode = DataNode & {
  key: string;
  org: ContactOrgNode;
  children?: OrgTreeNode[];
};

export function toOrgTreeNodes(nodes: ContactOrgNode[]): OrgTreeNode[] {
  return nodes.map(org => ({
    key: org.id,
    org,
    isLeaf: !org.hasChildren,
    title: (
      <span className="sp-contacts-org-tree-node">
        <span>{org.name}</span>
        <span className="sp-contacts-org-count">({org.totalMemberCount})</span>
      </span>
    ),
  }));
}

type Props = {
  treeData: OrgTreeNode[];
  treeLoading: boolean;
  selectedOrgId?: string;
  currentUserOrgId?: string | null;
  includeSubOrgs: boolean;
  onSelectOrg: (orgId: string | undefined) => void;
  onIncludeSubOrgsChange: (checked: boolean) => void;
  onLoadChildren: (node: EventDataNode<OrgTreeNode>) => Promise<void>;
};

export default function OrgTreeSidebar({
  treeData,
  treeLoading,
  selectedOrgId,
  currentUserOrgId,
  includeSubOrgs,
  onSelectOrg,
  onIncludeSubOrgsChange,
  onLoadChildren,
}: Props) {
  const {t} = useI18n();

  const orgShortcutButtons: TableButtonProps[] = [
    {
      key: 'allOrgs',
      sort: 0,
      text: t('contacts.org.all', '全部成员'),
      icon: 'TeamOutlined',
      type: selectedOrgId ? 'default' : 'primary',
      onClick: () => onSelectOrg(undefined),
    },
    ...(currentUserOrgId
      ? [
          {
            key: 'myDept',
            sort: 1,
            text: t('contacts.org.myDepartment', '我的部门'),
            icon: 'ApartmentOutlined',
            type: selectedOrgId === currentUserOrgId ? 'primary' : 'default',
            onClick: () => onSelectOrg(currentUserOrgId),
          } satisfies TableButtonProps,
        ]
      : []),
  ];

  return (
    <aside className="sp-contacts-org-sidebar">
      <div className="sp-contacts-org-sidebar-head">
        <Typography.Text strong>{t('contacts.org.treeTitle', '组织架构')}</Typography.Text>
        <TableActions
          appearance="toolbar"
          buttons={orgShortcutButtons}
          selectedKeys={[]}
          selectedRows={[]}
        />
        <Space size={8}>
          <Switch
            size="small"
            checked={includeSubOrgs}
            onChange={checked => onIncludeSubOrgsChange(checked)}
          />
          <Typography.Text type="secondary">
            {t('contacts.org.includeSubOrgs', '包含子部门')}
          </Typography.Text>
        </Space>
      </div>
      <div className="sp-contacts-org-sidebar-body">
        {treeLoading ? (
          <div style={{display: 'flex', justifyContent: 'center', padding: 24}}>
            <Spin size="small" />
          </div>
        ) : treeData.length === 0 ? (
          <Empty
            image={Empty.PRESENTED_IMAGE_SIMPLE}
            description={t('contacts.org.empty', '暂无组织部门')}
          />
        ) : (
          <Tree<OrgTreeNode>
            blockNode
            treeData={treeData}
            loadData={onLoadChildren}
            selectedKeys={selectedOrgId ? [selectedOrgId] : [ALL_ORG_KEY]}
            onSelect={keys => {
              const normalizedKeys = keys.map(k => (typeof k === 'bigint' ? String(k) : k));
              onSelectOrg(resolveSelectedOrgId(normalizedKeys));
            }}
          />
        )}
      </div>
    </aside>
  );
}
