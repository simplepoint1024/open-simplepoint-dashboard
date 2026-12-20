import {Tag, Typography} from 'antd';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {createIcon} from '@simplepoint/shared/types/icon';
import TableActions from '../Table/Actions';
import type {DesignDocument} from './contracts';
import type {RuleEffect} from './ruleModel';
import {summarizeFieldRules} from './propertyInspectorModel';

type Props = {
  document: DesignDocument;
  componentId: string;
  fieldId?: string | null;
  disabled: boolean;
  onAddRule?: (componentId: string) => void;
  onInspectRules?: (componentId: string) => void;
};

/** Inline interactive-rule summary on the selected control so users never hunt across tabs. */
export default function FieldRulesCard({document, componentId, fieldId, disabled, onAddRule, onInspectRules}: Props) {
  const {t} = useI18n();
  const summary = summarizeFieldRules(document, componentId, fieldId);

  const effectShort: Record<RuleEffect, string> = {
    SHOW: t('app.rules.short.show', '按条件显示'),
    HIDE: t('app.rules.short.hide', '按条件隐藏'),
    ENABLE: t('app.rules.short.enable', '按条件启用'),
    DISABLE: t('app.rules.short.disable', '按条件禁用'),
    REQUIRE: t('app.rules.short.require', '按条件必填'),
    OPTIONAL: t('app.rules.short.optional', '按条件可选'),
  };

  if (!onAddRule && !onInspectRules && summary.total === 0) return null;

  return (
    <div className="sp-form-inspector-card">
      <div className="sp-form-inspector-card-header">
        <span className="sp-form-inspector-card-title">
          {createIcon('ThunderboltOutlined')}
          <span>{t('app.designer.relatedRules', '显隐与必填规则')}</span>
        </span>
        {summary.total > 0 ? (
          <Tag color="orange">{t('app.designer.ruleCountTag', '{count} 条', {count: summary.total})}</Tag>
        ) : null}
      </div>
      {summary.total > 0 ? (
        <div className="sp-form-inspector-rule-list">
          {summary.targeted.slice(0, 3).map((rule) => (
            <div key={rule.ruleId} className="sp-form-inspector-rule-item">
              <Tag color="blue">{t('app.designer.ruleTargetTag', '受控')}</Tag>
              <span>{effectShort[rule.effect]}</span>
            </div>
          ))}
          {summary.referenced.length > 0 ? (
            <Typography.Text type="secondary" className="sp-form-inspector-muted">
              {t('app.designer.ruleReferencedSummary', '另有 {count} 条规则以本字段作为触发条件', {
                count: summary.referenced.length,
              })}
            </Typography.Text>
          ) : null}
        </div>
      ) : (
        <Typography.Text type="secondary" className="sp-form-inspector-muted">
          {t('app.designer.noRelatedRules', '暂未配置条件显隐、禁用或必填联动规则。')}
        </Typography.Text>
      )}
      <div className="sp-form-inspector-card-actions">
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            ...(onAddRule
              ? [
                  {
                    key: 'addRule',
                    sort: 0,
                    size: 'small' as const,
                    icon: 'PlusOutlined',
                    text: t('app.designer.addRuleQuick', '添加显隐/必填规则'),
                    disabled: disabled || !document.fields.length || document.rules.length >= 500,
                  },
                ]
              : []),
            ...(onInspectRules && summary.total > 0
              ? [
                  {
                    key: 'viewRules',
                    sort: 1,
                    size: 'small' as const,
                    type: 'text' as const,
                    icon: 'ArrowRightOutlined',
                    text: t('app.designer.viewRules', '查看规则'),
                  },
                ]
              : []),
          ]}
          onButtonEvents={{
            addRule: () => onAddRule?.(componentId),
            viewRules: () => onInspectRules?.(componentId),
          }}
        />
      </div>
    </div>
  );
}
