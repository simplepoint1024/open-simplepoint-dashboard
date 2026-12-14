import StatusTag from '../StatusTag';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';

export function WorkflowStatus({value}: {value: string}) {
  const {t} = useI18n();
  const labels: Record<string, string> = {
    APPROVED: t('workflow.status.APPROVED', '通过'), REJECTED: t('workflow.status.REJECTED', '驳回'),
    WITHDRAWN: t('workflow.status.WITHDRAWN', '撤回'), CANCELED: t('workflow.status.CANCELED', '取消'),
    COMPLETED: t('workflow.status.COMPLETED', '已完成'), RUNNING: t('workflow.status.RUNNING', '进行中'),
    PENDING: t('workflow.status.PENDING', '待处理'),
    ACTIVE: t('workflow.status.ACTIVE', '当前处理'),
    STARTED: t('workflow.status.STARTED', '发起'), CLAIMED: t('workflow.status.CLAIMED', '认领'),
    RESUBMITTED: t('workflow.status.RESUBMITTED', '重新发起'),
    TRANSFERRED: t('workflow.status.TRANSFERRED', '转交'),
    DELEGATED: t('workflow.status.DELEGATED', '委派'),
    DELEGATE_RESOLVED: t('workflow.status.DELEGATE_RESOLVED', '委派回复'),
    ADDED_CC: t('workflow.status.ADDED_CC', '追加抄送'),
    REMINDED: t('workflow.status.REMINDED', '催办'),
    AUTO_DELEGATED: t('workflow.status.AUTO_DELEGATED', '代理转交'),
  };
  return <StatusTag label={labels[value] ?? value} tone={value === 'APPROVED' || value === 'COMPLETED' || value === 'DELEGATE_RESOLVED' ? 'success'
    : value === 'REJECTED' ? 'error'
    : value === 'RUNNING' || value === 'ACTIVE' || value === 'DELEGATED' || value === 'TRANSFERRED' || value === 'AUTO_DELEGATED' ? 'processing'
    : value === 'REMINDED' ? 'warning' : 'neutral'}/>;
}
