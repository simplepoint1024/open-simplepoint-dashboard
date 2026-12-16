import {AimOutlined, BulbOutlined, CopyOutlined} from '@simplepoint/shared/types/icon';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import TableActions from '@simplepoint/components/Table/Actions';
import {Alert, App as AntApp, Collapse, Space, Tag, Typography} from 'antd';
import {copyTextToClipboard, type SqlDiagnosticError} from '../shared';

type SqlErrorBannerProps = {
  error: SqlDiagnosticError;
  onJumpToPosition?: (line: number, column?: number, endLine?: number, endColumn?: number) => void;
  onClose?: () => void;
};

const resolveStageBadge = (
  stage: string | undefined,
  t: (key: string, fallback: string) => string,
): {color: string; label: string} => {
  switch ((stage ?? '').toUpperCase()) {
    case 'PARSE':
      return {color: 'error', label: t('dna.federation.sqlConsole.page.diagnostic.stage.PARSE', '语法解析')};
    case 'VALIDATE':
      return {color: 'orange', label: t('dna.federation.sqlConsole.page.diagnostic.stage.VALIDATE', '语义校验')};
    case 'POLICY':
      return {color: 'gold', label: t('dna.federation.sqlConsole.page.diagnostic.stage.POLICY', '策略拦截')};
    case 'CONNECTION':
      return {color: 'magenta', label: t('dna.federation.sqlConsole.page.diagnostic.stage.CONNECTION', '连接异常')};
    case 'TIMEOUT':
      return {color: 'volcano', label: t('dna.federation.sqlConsole.page.diagnostic.stage.TIMEOUT', '执行超时')};
    case 'CANCELLED':
      return {color: 'default', label: t('dna.federation.sqlConsole.page.diagnostic.stage.CANCELLED', '已取消')};
    case 'EXECUTION':
      return {color: 'red', label: t('dna.federation.sqlConsole.page.diagnostic.stage.EXECUTION', '执行失败')};
    default:
      return {color: 'error', label: t('dna.federation.sqlConsole.page.diagnostic.stage.UNKNOWN', '执行失败')};
  }
};

export const SqlErrorBanner = ({error, onJumpToPosition, onClose}: SqlErrorBannerProps) => {
  const {t} = useI18n();
  const {message} = AntApp.useApp();
  const diag = error.diagnostic;
  const stageBadge = resolveStageBadge(diag?.stage, t);
  const hasPosition = typeof diag?.line === 'number' && diag.line > 0;
  const detailText = diag?.detail && diag.detail !== error.summary ? diag.detail : null;
  const pushedSqls = diag?.pushedSqls ?? [];

  const handleCopyDiagnostic = async () => {
    const lines = [
      `[${diag?.stage || 'ERROR'}] ${error.summary}`,
      error.code ? `Code: ${error.code}` : '',
      diag?.sqlState ? `SQLState: ${diag.sqlState}` : '',
      diag?.vendorCode != null ? `VendorCode: ${diag.vendorCode}` : '',
      hasPosition ? `Location: line ${diag?.line}${diag?.column ? `, column ${diag.column}` : ''}` : '',
      diag?.hint ? `Hint: ${diag.hint}` : '',
      detailText ? `\nDetail:\n${detailText}` : '',
      pushedSqls.length ? `\nPushed SQL:\n${pushedSqls.join('\n;\n')}` : '',
    ].filter(Boolean);
    const copied = await copyTextToClipboard(lines.join('\n'));
    if (copied) {
      message.success(t('dna.federation.sqlConsole.page.success.copied', '已复制到剪贴板'));
    }
  };

  const positionLabel = hasPosition
    ? t('dna.federation.sqlConsole.page.diagnostic.location', '第 {line} 行，第 {column} 列')
      .replace('{line}', String(diag?.line ?? 1))
      .replace('{column}', String(diag?.column ?? 1))
    : null;

  const bannerActions = [
    ...(hasPosition && onJumpToPosition ? [{
      key: 'jumpToError',
      sort: 0,
      size: 'small' as const,
      type: 'link' as const,
      icon: <AimOutlined />,
      text: t('dna.federation.sqlConsole.page.diagnostic.jumpTo', '定位错误'),
      onClick: () => onJumpToPosition(
        diag!.line!,
        diag?.column ?? undefined,
        diag?.endLine ?? undefined,
        diag?.endColumn ?? undefined,
      ),
    }] : []),
    {
      key: 'copyDiagnostic',
      sort: 1,
      size: 'small' as const,
      type: 'text' as const,
      icon: <CopyOutlined />,
      text: t('dna.federation.sqlConsole.page.diagnostic.copy', '复制诊断'),
      onClick: () => void handleCopyDiagnostic(),
    },
  ];

  const collapseItems = [
    ...(detailText ? [{
      key: 'detail',
      label: t('dna.federation.sqlConsole.page.diagnostic.rawDetail', '底层详细错误信息'),
      children: <pre className="dna-sql-diag-pre">{detailText}</pre>,
    }] : []),
    ...(pushedSqls.length > 0 ? [{
      key: 'pushed',
      label: t('dna.federation.sqlConsole.page.diagnostic.pushedSql', '失败前下推 SQL ({count})')
        .replace('{count}', String(pushedSqls.length)),
      children: (
        <pre className="dna-sql-diag-pre">
          {pushedSqls.map((s, idx) => `-- Pushdown SQL ${idx + 1}\n${s}`).join('\n\n')}
        </pre>
      ),
    }] : []),
  ];

  return (
    <Alert
      className="dna-sql-diag-banner"
      type={diag?.stage === 'CANCELLED' ? 'warning' : 'error'}
      showIcon
      closable={Boolean(onClose)}
      onClose={onClose}
      title={
        <Space wrap size={6} align="center">
          <Tag color={stageBadge.color} style={{marginInlineEnd: 0}}>{stageBadge.label}</Tag>
          {error.code ? <Tag style={{marginInlineEnd: 0}}>{error.code}</Tag> : null}
          {diag?.sqlState ? <Tag color="blue" style={{marginInlineEnd: 0}}>SQLState {diag.sqlState}</Tag> : null}
          {diag?.vendorCode != null ? <Tag style={{marginInlineEnd: 0}}>#{diag.vendorCode}</Tag> : null}
          {positionLabel ? <Tag color="volcano" style={{marginInlineEnd: 0}}>{positionLabel}</Tag> : null}
          <Typography.Text strong>{error.summary}</Typography.Text>
        </Space>
      }
      action={<TableActions selectedKeys={[]} selectedRows={[]} buttons={bannerActions} />}
      description={
        <Space orientation="vertical" size={6} style={{display: 'flex', marginTop: 4}}>
          {diag?.hint ? (
            <div className="dna-sql-diag-hint">
              <BulbOutlined /> <strong>{t('dna.federation.sqlConsole.page.diagnostic.hint', '排查建议')}：</strong>
              <span>{diag.hint}</span>
            </div>
          ) : null}
          {collapseItems.length > 0 ? (
            <Collapse size="small" ghost items={collapseItems} />
          ) : null}
        </Space>
      }
    />
  );
};
