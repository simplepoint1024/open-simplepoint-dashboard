import TableActions from '@simplepoint/components/Table/Actions';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {Alert, Spin} from 'antd';
import RuntimeNodes from '../McpServers/Runtime/RuntimeNodes';
import {useRuntimePermissions} from '../McpServers/Runtime/useRuntimePermissions';

function McpRuntimeNodesSession() {
  const {config, t, permissions, loading, error, retry} = useRuntimePermissions();

  if (!permissions) {
    return error ? (
      <Alert
        showIcon
        type="error"
        message={t('ai.mcp.center.error.permissions', 'MCP 中心权限加载失败')}
        description={error}
        action={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[{key: 'retry', sort: 1, text: t('ai.mcp.action.retry', '重试'), size: 'small'}]}
            onButtonEvents={{retry}}
          />
        }
      />
    ) : (
      <div style={{flex: 1, minHeight: 0, display: 'flex', alignItems: 'center', justifyContent: 'center'}}>
        <Spin spinning={loading} />
      </div>
    );
  }

  return <RuntimeNodes active nodesUrl={config.nodesUrl} />;
}

export default function McpRuntimeNodesPage() {
  const scope = useQueryScope();
  return (
    <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column', overflow: 'hidden'}}>
      <McpRuntimeNodesSession key={JSON.stringify(scope)} />
    </div>
  );
}
