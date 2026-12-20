import {useI18n} from '@/layouts/i18n/useI18n';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {DownOutlined, UpOutlined} from '@simplepoint/shared/types/icon';
import {Alert, App as AntdApp, Empty, Input, Spin, Tag} from 'antd';
import React, {useCallback, useRef, useState} from 'react';
import {
  type MobileApprovalTask,
  approveMobileTask,
  claimMobileApproval,
  isEnglishLocale,
  onKeyActivate,
  rejectMobileTask,
} from './api';

export interface MobileApprovalsTabProps {
  tasks: MobileApprovalTask[];
  loading: boolean;
  error?: string | null;
  forbidden?: boolean;
  onRefresh: () => void;
  onOpenDesktopTask: (taskId: string) => void;
}

export const MobileApprovalsTab: React.FC<MobileApprovalsTabProps> = ({
  tasks,
  loading,
  error,
  forbidden,
  onRefresh,
  onOpenDesktopTask,
}) => {
  const {locale} = useI18n();
  const {message} = AntdApp.useApp();
  const isEn = isEnglishLocale(locale);
  const pick = (zh: string, en: string) => (isEn ? en : zh);

  const [expandedId, setExpandedId] = useState<string | null>(null);
  const [comments, setComments] = useState<Record<string, string>>({});
  const [busyTaskId, setBusyTaskId] = useState<string | null>(null);
  const busyLockRef = useRef(false);

  const runAction = useCallback(
    async (task: MobileApprovalTask, action: 'claim' | 'approve' | 'reject') => {
      if (busyLockRef.current) return;
      const comment = (comments[task.taskId] ?? '').trim();
      if (action === 'reject' && !comment) {
        message.warning(pick('驳回前请先填写驳回原因', 'Please enter a reason before rejecting'));
        return;
      }

      busyLockRef.current = true;
      setBusyTaskId(task.taskId);
      try {
        if (action === 'claim') {
          await claimMobileApproval(task.taskId);
          message.success(pick('已认领任务', 'Task claimed'));
        } else if (action === 'approve') {
          await approveMobileTask(task.taskId, comment);
          message.success(pick('审批已同意通过', 'Approval completed'));
          setExpandedId(null);
        } else {
          await rejectMobileTask(task.taskId, comment);
          message.success(pick('审批已驳回', 'Task rejected'));
          setExpandedId(null);
        }
        setComments(prev => {
          const next = {...prev};
          delete next[task.taskId];
          return next;
        });
        onRefresh();
      } catch (err) {
        message.error(resolveApiErrorMessage(err, pick('操作失败，请重试', 'Action failed, please retry')));
      } finally {
        busyLockRef.current = false;
        setBusyTaskId(null);
      }
    },
    [comments, isEn, message, onRefresh],
  );

  return (
    <div>
      <div className="sp-m-section-head">
        <span className="sp-m-section-title">
          {pick('审批待办', 'Pending Approvals')} ({tasks.length})
        </span>
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'refreshApprovals',
              sort: 0,
              size: 'small',
              type: 'text',
              icon: 'ReloadOutlined',
              text: pick('刷新', 'Refresh'),
              loading,
              disabled: loading || Boolean(busyTaskId),
              onClick: onRefresh,
            },
          ]}
        />
      </div>

      {error ? (
        <Alert
          type="error"
          showIcon
          title={error}
          style={{marginBottom: 12}}
          action={
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'retryApprovals',
                  sort: 0,
                  size: 'small',
                  text: pick('重试', 'Retry'),
                  onClick: onRefresh,
                },
              ]}
            />
          }
        />
      ) : null}

      {forbidden ? (
        <div className="sp-m-card sp-m-center-state">
          <Empty description={pick('当前空间未启用流程审批权限，请切换到企业组织空间', 'Approvals require an organization workspace')} />
        </div>
      ) : loading && tasks.length === 0 ? (
        <div className="sp-m-center-state">
          <Spin />
        </div>
      ) : tasks.length === 0 ? (
        <div className="sp-m-card sp-m-center-state">
          <Empty description={pick('太棒了，当前没有待处理审批', 'All caught up! No pending approvals.')} />
        </div>
      ) : (
        <div className="sp-m-list">
          {tasks.map(task => {
            const expanded = expandedId === task.id;
            const isBusy = busyTaskId === task.taskId;
            const anyBusy = Boolean(busyTaskId);

            return (
              <div
                key={task.id}
                className={`sp-m-item-card${expanded ? ' sp-m-item-card-expanded' : ''}`}
              >
                <div
                  role="button"
                  tabIndex={0}
                  className="sp-m-item-head"
                  aria-expanded={expanded}
                  onClick={() => setExpandedId(prev => (prev === task.id ? null : task.id))}
                  onKeyDown={onKeyActivate(() => setExpandedId(prev => (prev === task.id ? null : task.id)))}
                >
                  <div style={{flex: 1, minWidth: 0}}>
                    <div className="sp-m-item-title">{task.title}</div>
                    <div className="sp-m-item-meta">
                      {task.definitionName ? (
                        <Tag color="blue" variant="filled" style={{marginInlineEnd: 0}}>
                          {task.definitionName}
                        </Tag>
                      ) : null}
                      {task.taskName ? <span>{task.taskName}</span> : null}
                      {task.starterName ? (
                        <span>
                          {pick('发起人', 'By')}: {task.starterName}
                        </span>
                      ) : null}
                    </div>
                  </div>
                  <div style={{display: 'flex', alignItems: 'center', gap: 6, flexShrink: 0}}>
                    <StatusTag
                      label={task.claimable && !task.actionable ? pick('待认领', 'Claimable') : pick('待审批', 'Pending')}
                      tone={task.claimable && !task.actionable ? 'warning' : 'processing'}
                    />
                    {expanded ? <UpOutlined style={{fontSize: 11, opacity: 0.5}} /> : <DownOutlined style={{fontSize: 11, opacity: 0.5}} />}
                  </div>
                </div>

                {expanded ? (
                  <div className="sp-m-inline-detail">
                    <div className="sp-m-kv-grid">
                      <div>
                        <span className="sp-m-kv-label">{pick('当前节点', 'Node')}: </span>
                        <span className="sp-m-kv-value">{task.taskName || '—'}</span>
                      </div>
                      <div>
                        <span className="sp-m-kv-label">{pick('发起人', 'Starter')}: </span>
                        <span className="sp-m-kv-value">{task.starterName || '—'}</span>
                      </div>
                      <div>
                        <span className="sp-m-kv-label">{pick('提交时间', 'Created')}: </span>
                        <span className="sp-m-kv-value">
                          {task.createdAt ? formatDateTime(task.createdAt, locale) : '—'}
                        </span>
                      </div>
                      <div>
                        <span className="sp-m-kv-label">{pick('截止时间', 'Due')}: </span>
                        <span className="sp-m-kv-value">{task.dueAt ? formatDateTime(task.dueAt, locale) : '—'}</span>
                      </div>
                    </div>

                    <Input.TextArea
                      rows={2}
                      maxLength={500}
                      disabled={anyBusy}
                      value={comments[task.taskId] ?? ''}
                      onChange={event =>
                        setComments(prev => ({
                          ...prev,
                          [task.taskId]: event.target.value,
                        }))
                      }
                      placeholder={pick('填写审批意见（驳回时必填）...', 'Add approval comment (required when rejecting)...')}
                    />

                    <div style={{display: 'flex', alignItems: 'center', justifyContent: 'space-between', flexWrap: 'wrap', gap: 8}}>
                      <TableActions
                        selectedKeys={[]}
                        selectedRows={[]}
                        buttons={[
                          ...(task.claimable && !task.actionable
                            ? [
                                {
                                  key: 'claim',
                                  sort: 0,
                                  type: 'primary' as const,
                                  icon: 'UserAddOutlined',
                                  text: pick('认领任务', 'Claim'),
                                  loading: isBusy,
                                  disabled: anyBusy,
                                  onClick: () => void runAction(task, 'claim'),
                                },
                              ]
                            : [
                                {
                                  key: 'approve',
                                  sort: 0,
                                  type: 'primary' as const,
                                  icon: 'CheckOutlined',
                                  text: pick('同意通过', 'Approve'),
                                  loading: isBusy,
                                  disabled: anyBusy,
                                  onClick: () => void runAction(task, 'approve'),
                                },
                                {
                                  key: 'reject',
                                  sort: 1,
                                  danger: true,
                                  icon: 'CloseOutlined',
                                  text: pick('驳回', 'Reject'),
                                  disabled: anyBusy,
                                  onClick: () => void runAction(task, 'reject'),
                                },
                              ]),
                        ]}
                      />
                      <TableActions
                        selectedKeys={[]}
                        selectedRows={[]}
                        buttons={[
                          {
                            key: 'openDesktop',
                            sort: 0,
                            type: 'link',
                            size: 'small',
                            icon: 'ExpandOutlined',
                            text: pick('桌面表单详情', 'Full Form'),
                            disabled: anyBusy,
                            onClick: () => onOpenDesktopTask(task.taskId),
                          },
                        ]}
                      />
                    </div>
                  </div>
                ) : null}
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
};

export default MobileApprovalsTab;
