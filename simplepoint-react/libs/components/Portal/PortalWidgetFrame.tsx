import {formatTemporal} from '@simplepoint/shared/format/temporal';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {createIcon} from '@simplepoint/shared/types/icon';
import {Card, Space, Tag, Tooltip, Typography} from 'antd';
import {useEffect, type ReactNode} from 'react';
import type {TableButtonProps} from '../Table';
import TableActions from '../Table/Actions';
import type {PortalWidgetContext, PortalWidgetInstance} from './types';

export interface PortalWidgetFrameProps {
  instance: PortalWidgetInstance;
  context: PortalWidgetContext;
  icon: string;
  title: string;
  badge?: ReactNode;
  loading?: boolean;
  lastUpdatedAt?: string | null;
  onRefresh?: () => void;
  extraButtons?: TableButtonProps[];
  extraNode?: ReactNode;
  bodyStyle?: React.CSSProperties;
  children: ReactNode;
}

/**
 * Shared portal card shell unifying icon/title header, optional badge, last-updated timestamp,
 * manual refresh button via platform TableActions, and visibility-aware auto-refresh timer.
 */
export default function PortalWidgetFrame({
  instance,
  context,
  icon,
  title,
  badge,
  loading,
  lastUpdatedAt,
  onRefresh,
  extraButtons,
  extraNode,
  bodyStyle,
  children,
}: PortalWidgetFrameProps) {
  const pageSelected = usePageSelected();
  const refreshSeconds = instance.refreshIntervalSeconds ?? 0;

  useEffect(() => {
    if (context.designMode || !onRefresh || !refreshSeconds || refreshSeconds < 15) {
      return;
    }
    const id = window.setInterval(() => {
      if (document.visibilityState === 'visible' && pageSelected) {
        onRefresh();
      }
    }, refreshSeconds * 1000);
    return () => window.clearInterval(id);
  }, [context.designMode, onRefresh, refreshSeconds, pageSelected]);

  const buttons: TableButtonProps[] = [];
  if (!context.designMode && onRefresh) {
    buttons.push({
      key: 'refresh',
      sort: 0,
      icon: 'ReloadOutlined',
      iconOnly: true,
      loading,
      title: context.t('portal.action.retry', '刷新'),
      onClick: onRefresh,
    });
  }
  if (!context.designMode && extraButtons?.length) {
    extraButtons.forEach((btn, idx) => buttons.push({...btn, sort: btn.sort ?? idx + 1}));
  }

  const formattedUpdated = lastUpdatedAt
    ? formatTemporal(lastUpdatedAt, {locale: context.locale, kind: 'datetime'})
    : null;

  return (
    <Card
      size="small"
      title={
        <span className="sp-portal-card-title">
          {createIcon(icon)}
          <span>{title}</span>
          {badge}
          {!context.designMode && refreshSeconds >= 15 && (
            <Tooltip
              title={context.t('portal.widget.autoRefreshTip', '每 {{seconds}} 秒自动刷新', {
                seconds: refreshSeconds,
              })}
            >
              <Tag bordered={false} style={{fontSize: 11, marginInlineStart: 2}}>
                {refreshSeconds}s
              </Tag>
            </Tooltip>
          )}
        </span>
      }
      extra={
        !context.designMode && (formattedUpdated || buttons.length > 0 || extraNode) ? (
          <Space size={6} align="center">
            {formattedUpdated && (
              <Typography.Text type="secondary" style={{fontSize: 11}}>
                {formattedUpdated}
              </Typography.Text>
            )}
            {extraNode}
            {buttons.length > 0 && (
              <TableActions
                appearance="row"
                selectedKeys={[]}
                selectedRows={[]}
                buttons={buttons}
              />
            )}
          </Space>
        ) : undefined
      }
      styles={bodyStyle ? {body: bodyStyle} : undefined}
      style={{height: '100%'}}
    >
      {children}
    </Card>
  );
}
