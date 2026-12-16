import {
  DeleteOutlined,
  EditOutlined,
  EyeOutlined,
  FileTextOutlined,
  PlusOutlined,
} from '@simplepoint/shared/types/icon';
import type {TranslateFn} from '@simplepoint/shared/i18n/translator';
import {Dropdown, type MenuProps} from 'antd';
import type {MetadataTreeNode} from '../metadataTree';
import type {SqlTemplateKind} from './sqlConsoleUtils';

type SqlMetadataNodeTitleProps = {
  node: MetadataTreeNode;
  t: TranslateFn;
  onSelectNode: (node: MetadataTreeNode) => void;
  onOpenDdl: (node: MetadataTreeNode) => void;
  onGenerateSql: (node: MetadataTreeNode, kind: SqlTemplateKind) => void;
};

export function SqlMetadataNodeTitle({
  node,
  t,
  onSelectNode,
  onOpenDdl,
  onGenerateSql,
}: SqlMetadataNodeTitleProps) {
  if (node.type !== 'TABLE' && node.type !== 'VIEW') {
    return <>{node.title}</>;
  }

  const items: MenuProps['items'] = [
    {
      key: 'SELECT',
      icon: <EyeOutlined />,
      label: t('dna.federation.sqlConsole.page.context.generateSelect', '生成 SELECT 语句'),
    },
    {
      key: 'DDL',
      icon: <FileTextOutlined />,
      label: t('dna.federation.sqlConsole.page.context.viewDdl', '查看建表 DDL'),
    },
    ...(node.type === 'TABLE'
      ? ([
          {type: 'divider' as const},
          {
            key: 'INSERT',
            icon: <PlusOutlined />,
            label: t('dna.federation.sqlConsole.page.context.generateInsert', '生成 INSERT 语句'),
          },
          {
            key: 'UPDATE',
            icon: <EditOutlined />,
            label: t('dna.federation.sqlConsole.page.context.generateUpdate', '生成 UPDATE 语句'),
          },
          {
            key: 'DELETE',
            danger: true,
            icon: <DeleteOutlined />,
            label: t('dna.federation.sqlConsole.page.context.generateDelete', '生成 DELETE 语句'),
          },
        ] satisfies MenuProps['items'])
      : []),
  ];

  return (
    <Dropdown
      trigger={['contextMenu']}
      menu={{
        items,
        onClick: ({key, domEvent}) => {
          domEvent.stopPropagation();
          if (key === 'DDL') {
            onOpenDdl(node);
          } else {
            onGenerateSql(node, key as SqlTemplateKind);
          }
        },
      }}
    >
      <span className="dna-sql-tree-node-title" onContextMenu={() => onSelectNode(node)}>
        {node.title}
      </span>
    </Dropdown>
  );
}
