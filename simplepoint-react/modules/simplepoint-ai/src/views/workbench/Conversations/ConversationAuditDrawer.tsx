import SafeMarkdown from '@simplepoint/components/Portal/SafeMarkdown';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import StatusTag from '@simplepoint/components/StatusTag';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {Card, Collapse, Descriptions, Empty, Space, Spin, Tag, Typography} from 'antd';
import {useEffect, useState} from 'react';
import {fetchAuditConversationDetail, type ConversationDetailView} from '@/api/agent';

export function ConversationAuditDrawer({
  open,
  conversationId,
  onClose,
}: {
  open: boolean;
  conversationId: string | null;
  onClose: () => void;
}) {
  const {t} = useI18n();
  const [loading, setLoading] = useState(false);
  const [detail, setDetail] = useState<ConversationDetailView | null>(null);

  useEffect(() => {
    if (!open || !conversationId) {
      setDetail(null);
      return;
    }
    setLoading(true);
    void fetchAuditConversationDetail(conversationId)
      .then(setDetail)
      .finally(() => setLoading(false));
  }, [open, conversationId]);

  return (
    <ResourceDrawer
      open={open}
      placement="right"
      defaultWidth={760}
      title={t('ai.conversations.drawer.detailTitle', '会话与工具轨迹审计')}
      onClose={onClose}
    >
      {loading ? (
        <div style={{padding: 40, textAlign: 'center'}}>
          <Spin />
        </div>
      ) : !detail ? (
        <Empty />
      ) : (
        <Space orientation="vertical" size={14} style={{width: '100%'}}>
          <Descriptions bordered size="small" column={2}>
            <Descriptions.Item label={t('ai.conversations.field.title', '会话标题')}>
              {detail.conversation.title}
            </Descriptions.Item>
            <Descriptions.Item label={t('ai.conversations.field.agentName', '智能体')}>
              {detail.conversation.agentName} ({detail.conversation.agentCode})
            </Descriptions.Item>
            <Descriptions.Item label={t('ai.conversations.field.userName', '发起用户')}>
              {detail.conversation.userName || '-'}
            </Descriptions.Item>
            <Descriptions.Item label={t('ai.conversations.field.totalTokens', '消耗 Token')}>
              {detail.conversation.totalTokens}
            </Descriptions.Item>
            <Descriptions.Item label={t('ai.conversations.field.thinkingEffort', '思考强度')}>
              {detail.conversation.thinkingEffort || '-'}
            </Descriptions.Item>
            <Descriptions.Item label={t('ai.conversations.field.lastMessageAt', '最近活跃时间')}>
              {formatDateTime(detail.conversation.lastMessageAt)}
            </Descriptions.Item>
          </Descriptions>

          {(detail.messages ?? []).map(msg => (
            <Card
              key={msg.id}
              size="small"
              title={
                <Space size={8}>
                  <Tag color={msg.role === 'USER' ? 'blue' : 'green'}>{msg.role}</Tag>
                  {msg.modelId && <Tag>{msg.modelId}</Tag>}
                  {msg.thinkingEffort && <Tag color="purple">{msg.thinkingEffort}</Tag>}
                  <Typography.Text type="secondary" style={{fontSize: 12}}>
                    {formatDateTime(msg.createdAt)}
                  </Typography.Text>
                </Space>
              }
            >
              <Space orientation="vertical" size={8} style={{width: '100%'}}>
                {msg.reasoningContent && (
                  <Collapse
                    size="small"
                    items={[
                      {
                        key: 'r',
                        label: t('ai.copilot.thinkingSection', '深度思考过程'),
                        children: (
                          <Typography.Paragraph type="secondary" style={{whiteSpace: 'pre-wrap', margin: 0}}>
                            {msg.reasoningContent}
                          </Typography.Paragraph>
                        ),
                      },
                    ]}
                  />
                )}
                {msg.toolTraces && msg.toolTraces.length > 0 && (
                  <Collapse
                    size="small"
                    items={[
                      {
                        key: 't',
                        label: `${t('ai.copilot.toolTraceSection', '工具调用轨迹')} (${msg.toolTraces.length})`,
                        children: (
                          <Space orientation="vertical" size={6} style={{width: '100%'}}>
                            {msg.toolTraces.map((tr, i) => (
                              <div key={i} style={{fontSize: 12}}>
                                <Space size={6}>
                                  <Typography.Text strong>{tr.toolName || tr.toolCode}</Typography.Text>
                                  <StatusTag tone={tr.status === 'SUCCESS' ? 'success' : 'warning'} label={tr.status} />
                                  <Typography.Text type="secondary">{tr.durationMillis}ms</Typography.Text>
                                </Space>
                                <Typography.Paragraph code style={{margin: '4px 0 0', fontSize: 11}}>
                                  {tr.argumentsJson}
                                </Typography.Paragraph>
                              </div>
                            ))}
                          </Space>
                        ),
                      },
                    ]}
                  />
                )}
                {msg.content && <SafeMarkdown content={msg.content} />}
              </Space>
            </Card>
          ))}
        </Space>
      )}
    </ResourceDrawer>
  );
}
