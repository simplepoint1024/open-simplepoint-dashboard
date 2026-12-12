import {Alert, Spin} from 'antd';
import {useEffect, type ReactNode} from 'react';
import {useNavigate} from 'react-router';
import {get, useData} from '@simplepoint/shared/api/methods';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import type {WorkflowOverview} from '@simplepoint/shared/workflow/api';
import TableActions from '../Table/Actions';

/** The domain classifies organization/platform/personal scopes; an arbitrary stored tenant ID is not proof. */
export default function WorkspaceBoundary({kind, fallback, fallbackAction, children}: {
  kind: 'todos' | 'matters';
  fallback?: ReactNode;
  fallbackAction?: ReactNode;
  children: ReactNode;
}) {
  const {t, ensure, locale} = useI18n();
  const navigate = useNavigate();
  useEffect(() => {void ensure(['workflow']);}, [ensure, locale]);
  const query = useData(['workflow', 'overview'], ({signal}) => get<WorkflowOverview>('/workflow/overview', undefined, {signal}), {
    retry: false, staleTime: 30_000,
  });
  const retry = <TableActions selectedKeys={[]} selectedRows={[]} buttons={[{
    key: 'retry', sort: 1, text: t('workflow.retry', '重试'), onClick: () => void query.refetch(),
  }]}/>;
  if (!query.data) return query.error ? <Alert type="error" showIcon title={t('workflow.loadFailed', '数据加载失败')} action={retry}/> : <Spin/>;
  if (!query.data.tenantWorkspace) {
    return <Alert type="info" showIcon action={fallbackAction} title={kind === 'todos'
      ? t('workflow.personal.tenantRequired', '请切换到组织工作空间查看工作流待办')
      : t('workflow.personal.mattersTenantRequired', '请切换到组织工作空间查看流程事项')}/>;
  }
  const permitted = kind === 'todos' ? query.data.canViewTodos : query.data.canViewMatters;
  if (!permitted) {
    const title = t('workflow.personal.permissionRequired', '尚未开通此工作流功能，请联系管理员授权');
    if (fallback) {
      return <div className="workflow-workspace-boundary" style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column', gap: 12}}>
        <Alert type="info" showIcon title={title}
          description={t('workflow.personal.fallbackActive', '已自动切换为轻量个人视图，您仍可正常查看和管理个人记录。')}/>
        <div style={{flex: 1, minHeight: 0, display: 'flex', flexDirection: 'column'}}>{fallback}</div>
      </div>;
    }
    const shortcuts = fallbackAction ?? (kind === 'todos' ? <TableActions selectedKeys={[]} selectedRows={[]} buttons={[
      {key: 'items', sort: 1, text: t('workflow.personal.openMyItems', '查看我的事项')},
      {key: 'messages', sort: 2, text: t('workflow.personal.openMyMessages', '查看我的消息')},
    ]} onButtonEvents={{
      items: () => void navigate('/my/items'),
      messages: () => void navigate('/my/messages'),
    }}/> : undefined);
    return <Alert type="info" showIcon title={title}
      description={kind === 'todos'
        ? t('workflow.personal.todosPermissionGuide', '如需处理个人事项或查看系统通知，可前往「我的事项」或「我的消息」。')
        : undefined}
      action={shortcuts}/>;
  }
  // A transient summary refresh failure must not unmount a user's typed form. Each actual operation remains server-authorized.
  return <div className="workflow-workspace-boundary">
    {query.error && <Alert type="warning" showIcon title={t('workflow.loadFailed', '数据加载失败')} action={retry}/>}
    {children}
  </div>;
}
