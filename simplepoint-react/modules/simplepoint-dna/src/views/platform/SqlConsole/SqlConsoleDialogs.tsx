import {WarningOutlined} from '@simplepoint/shared/types/icon';
import type {TranslateFn} from '@simplepoint/shared/i18n/translator';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {Alert, Input, Modal, Space} from 'antd';
import {
  SqlActiveQueriesDrawer,
  SqlDdlModal,
  SqlHistoryDrawer,
  SqlParameterModal,
  SqlSaveArtifactModal,
  SqlTemplatesDrawer,
  type ParameterFieldState,
} from './SqlConsoleDrawers';
import type {DangerousSqlCheck} from './sqlConsoleParameters';
import type {QueryTemplateRecord, SqlHistoryItem} from './types';
import type {DdlModalState} from './useSqlMetadataExplorer';
import type {RenameTabState} from './useSqlWorksheets';

export type ParamModalState = {
  open: boolean;
  mode: 'explain' | 'query';
  targetSql: string;
  fields: ParameterFieldState[];
};

export type DangerModalState = {
  open: boolean;
  sql: string;
  check: DangerousSqlCheck | null;
  onConfirm: (() => void) | null;
};

type SqlConsoleDialogsProps = {
  t: TranslateFn;
  templatesOpen: boolean;
  onCloseTemplates: () => void;
  onApplyTemplate: (template: QueryTemplateRecord, newTab: boolean) => void;
  historyOpen: boolean;
  onCloseHistory: () => void;
  onReplayHistory: (item: SqlHistoryItem, autoRun: boolean) => void;
  activeQueriesOpen: boolean;
  onCloseActiveQueries: () => void;
  paramModal: ParamModalState;
  onChangeParamFields: (fields: ParameterFieldState[]) => void;
  onCancelParamModal: () => void;
  onConfirmParamModal: (payload: {namedParameters: Record<string, unknown>; positionalParameters: unknown[]}) => void;
  saveArtifactMode: 'template' | 'view' | null;
  activeCatalogId?: string;
  catalogCode?: string;
  saveArtifactSql: string;
  onCloseSaveArtifact: () => void;
  ddlModal: DdlModalState;
  onCloseDdl: () => void;
  onInsertDdlSql: (ddlText: string) => void;
  renameTabState: RenameTabState | null;
  onChangeRenameTitle: (title: string) => void;
  onCancelRename: () => void;
  onCommitRename: () => void;
  dangerModal: DangerModalState;
  onCancelDanger: () => void;
  onConfirmDanger: () => void;
};

export function SqlConsoleDialogs({
  t,
  templatesOpen,
  onCloseTemplates,
  onApplyTemplate,
  historyOpen,
  onCloseHistory,
  onReplayHistory,
  activeQueriesOpen,
  onCloseActiveQueries,
  paramModal,
  onChangeParamFields,
  onCancelParamModal,
  onConfirmParamModal,
  saveArtifactMode,
  activeCatalogId,
  catalogCode,
  saveArtifactSql,
  onCloseSaveArtifact,
  ddlModal,
  onCloseDdl,
  onInsertDdlSql,
  renameTabState,
  onChangeRenameTitle,
  onCancelRename,
  onCommitRename,
  dangerModal,
  onCancelDanger,
  onConfirmDanger,
}: SqlConsoleDialogsProps) {
  const selected = usePageSelected();
  return (
    <>
      <SqlTemplatesDrawer
        open={templatesOpen}
        onClose={onCloseTemplates}
        onApplyTemplate={onApplyTemplate}
      />
      <SqlHistoryDrawer
        open={historyOpen}
        onClose={onCloseHistory}
        onReplay={onReplayHistory}
      />
      <SqlActiveQueriesDrawer
        open={activeQueriesOpen}
        onClose={onCloseActiveQueries}
      />
      <SqlParameterModal
        open={paramModal.open}
        fields={paramModal.fields}
        onChange={onChangeParamFields}
        onCancel={onCancelParamModal}
        onConfirm={onConfirmParamModal}
      />
      <SqlSaveArtifactModal
        mode={saveArtifactMode}
        catalogId={activeCatalogId}
        catalogCode={catalogCode}
        sql={saveArtifactSql}
        onClose={onCloseSaveArtifact}
      />
      <SqlDdlModal
        open={ddlModal.open}
        title={ddlModal.title}
        loading={ddlModal.loading}
        ddl={ddlModal.ddl}
        error={ddlModal.error}
        onClose={onCloseDdl}
        onInsertSql={onInsertDdlSql}
      />
      <Modal
        open={Boolean(renameTabState) && selected}
        title={t('dna.federation.sqlConsole.page.tab.renameTitle', '重命名工作表')}
        onCancel={onCancelRename}
        onOk={onCommitRename}
        destroyOnHidden
      >
        <Input
          value={renameTabState?.title ?? ''}
          onChange={e => onChangeRenameTitle(e.target.value)}
          onPressEnter={onCommitRename}
        />
      </Modal>
      <Modal
        open={dangerModal.open && selected}
        title={
          <span>
            <WarningOutlined style={{color: '#faad14', marginRight: 6}} />{' '}
            {t('dna.federation.sqlConsole.page.danger.title', '高危 SQL 变更确认')}
          </span>
        }
        okText={t('dna.federation.sqlConsole.page.danger.confirm', '确认继续执行')}
        okButtonProps={{danger: true}}
        cancelText={t('cancel', '取消')}
        onCancel={onCancelDanger}
        onOk={onConfirmDanger}
        destroyOnHidden
      >
        <Space orientation="vertical" size={10} style={{display: 'flex'}}>
          <Alert
            type="warning"
            showIcon
            title={
              dangerModal.check?.reason === 'DELETE_WITHOUT_WHERE'
                ? t('dna.federation.sqlConsole.page.danger.deleteNoWhere', '检测到不带 WHERE 条件的 DELETE 语句，将删除整表数据！')
                : dangerModal.check?.reason === 'UPDATE_WITHOUT_WHERE'
                  ? t('dna.federation.sqlConsole.page.danger.updateNoWhere', '检测到不带 WHERE 条件的 UPDATE 语句，将更新整表数据！')
                  : t('dna.federation.sqlConsole.page.danger.ddl', '检测到高危结构变更（DROP / TRUNCATE / ALTER），可能造成不可逆数据丢失！')
            }
          />
          <pre className="dna-sql-inspector-pre">{dangerModal.sql}</pre>
        </Space>
      </Modal>
    </>
  );
}
