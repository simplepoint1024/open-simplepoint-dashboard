import {useState} from 'react';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import type {SerialNumberRule} from '../../shared/numbering/serialNumber';
import {sameDesignValue} from '../FormDesigner/draftState';
import TableActions from '../Table/Actions';
import SerialNumberDesigner from './index';
import {useNumberingField} from './context';

type Props = {fieldId: string; detailId?: string; value: SerialNumberRule; maxLength?: number; disabled?: boolean;
  onChange: (rule: SerialNumberRule) => void};

export default function SerialRuleControl({fieldId, detailId, value, maxLength, disabled, onChange}: Props) {
  const {t} = useI18n(), selected = usePageSelected();
  const [open, setOpen] = useState(false);
  const {installed, unknown} = useNumberingField(fieldId, detailId);
  return <>
    {installed && <p>{t('numbering.publishedLock', '此字段已发布，取号规则已锁定。')}</p>}
    {unknown && <p>{t('numbering.reloadRules', '请重载表单以确认已发布的取号规则。')}</p>}
    <TableActions selectedKeys={[]} selectedRows={[]} buttons={[
      {key: 'configure', icon: installed ? 'EyeOutlined' : 'NumberOutlined', sort: 0, disabled: disabled || !selected || unknown,
        text: installed ? t('numbering.view', '查看已发布规则') : t('numbering.designer', '流水号设计器')},
      ...(installed && !sameDesignValue(installed, value) ? [{key: 'restore', icon: 'UndoOutlined', sort: 1,
        disabled: disabled || !selected || unknown, text: t('numbering.restore', '恢复已发布规则')}] : []),
    ]} onButtonEvents={{configure: () => setOpen(true), restore: () => {if (selected && !disabled && !unknown && installed) onChange(installed);}}}/>
    {open && <SerialNumberDesigner value={installed ?? value} maxLength={maxLength} disabled={disabled || unknown}
      readOnly={!!installed} onChange={rule => {if (!installed && !unknown && !disabled && selected) onChange(rule);}} onClose={() => setOpen(false)}/>}
  </>;
}
