import {Alert, Modal} from 'antd';
import {useContext, useState} from 'react';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {usePageRetention, usePageSelected} from '@simplepoint/shared/page/hooks';
import {customNumberPreset, previewSerialNumber, serialDateFormats, serialExpression, serialFormatInput, serialPresetFormat, validSerialLiteral,
  type SerialFormatInput, type SerialNumberMode, type SerialNumberReset, type SerialNumberRule} from '@simplepoint/shared/numbering/serialNumber';
import SForm from '../SForm/Lazy';
import TableActions from '../Table/Actions';
import {NumberingContext} from './context';

type Props = {value: SerialNumberRule; maxLength?: number; disabled?: boolean; readOnly?: boolean;
  onChange: (rule: SerialNumberRule) => void; onClose: () => void};

export default function SerialNumberDesigner({value, maxLength, disabled, readOnly, onChange, onClose}: Props) {
  const {t} = useI18n(), selected = usePageSelected();
  const {businessZone, timeZones} = useContext(NumberingContext);
  const initial = value.mode === 'CUSTOM' ? value : customNumberPreset('DAY', businessZone);
  const [mode, setMode] = useState<SerialNumberMode>(value.mode);
  const [format, setFormat] = useState<SerialFormatInput>(() => serialFormatInput(initial.expression));
  const [settings, setSettings] = useState<{zone?: string; start?: number; reset?: SerialNumberReset}>(
    () => ({zone: initial.zone, start: initial.start, reset: initial.reset}));
  const [at] = useState(() => new Date());
  usePageRetention(false, true);
  const locked = !selected || disabled || readOnly;
  const expression = serialExpression(format);
  const structured = format.kind === 'parts';
  const zoneAllowed = !!settings.zone && timeZones.includes(settings.zone);
  const validParts = !structured || validSerialLiteral(format.prefix) && (!format.date || validSerialLiteral(format.separator));
  const preview = mode === 'CUSTOM' && (!zoneAllowed || !validParts) ? undefined
    : previewSerialNumber({mode, ...settings, expression}, at, maxLength);
  const resetOptions: {const: SerialNumberReset; title: string; preset: string}[] = [
    {const: 'NEVER', title: t('numbering.continuous', '持续递增'), preset: t('numbering.plainPreset', '纯序号')},
    {const: 'DAY', title: t('numbering.day', '每天'), preset: t('numbering.dayPreset', '日流水')},
    {const: 'MONTH', title: t('numbering.month', '每月'), preset: t('numbering.monthPreset', '月流水')},
    {const: 'YEAR', title: t('numbering.year', '每年'), preset: t('numbering.yearPreset', '年流水')},
  ];
  const asParts = structured ? format : serialFormatInput(expression);
  const context = {labelCol: {flex: '100px'}, wrapperCol: {flex: '1 1 0'}, labelAlign: 'left', colon: false, descriptionLocation: 'body'};
  return <Modal open={selected} title={t('numbering.designer', '流水号设计器')} width={720}
    mask={{closable: false}} onCancel={onClose} footer={<TableActions selectedKeys={[]} selectedRows={[]} buttons={[
      {key: 'cancel', icon: 'CloseOutlined', sort: 0, text: readOnly ? t('close', '关闭') : t('cancel', '取消')},
      ...(!readOnly ? [{key: 'apply', icon: 'CheckOutlined', sort: 1, type: 'primary' as const, text: t('numbering.apply', '应用规则'), disabled: locked || !preview}] : []),
    ]} onButtonEvents={{cancel: onClose, apply: () => {if (!locked && preview) {onChange(preview.rule); onClose();}}}}/>}>
    <SForm hideSubmit idPrefix="serial_number_rule" disabled={locked} formContext={context} formData={{mode}}
      schema={{type: 'object', properties: {mode: {type: 'string', title: t('numbering.mode', '生成方式'), oneOf: [
        {const: 'UUID', title: 'UUID'}, {const: 'SNOWFLAKE', title: t('numbering.snowflake', '雪花 ID')},
        {const: 'CUSTOM', title: t('numbering.custom', '自定义')},
      ]}}}} onChange={({formData}, field) => {if (!locked && field && formData?.mode) setMode(formData.mode);}}/>
    {mode === 'CUSTOM' && <>
      {!readOnly && <TableActions selectedKeys={[]} selectedRows={[]} buttons={resetOptions.map((option, sort) => ({
        key: option.const, icon: option.const === 'NEVER' ? 'NumberOutlined' : 'CalendarOutlined', sort, text: option.preset, disabled: locked,
      }))} onButtonEvents={Object.fromEntries(resetOptions.map(option => [option.const, () => {
        if (locked) return;
        setSettings(previous => ({...previous, reset: option.const}));
        setFormat(serialPresetFormat(option.const));
      }]))}/>}
      <SForm hideSubmit idPrefix="serial_number_format" disabled={locked} formContext={context} formData={format}
        uiSchema={{expression: {'ui:widget': 'textarea', 'ui:options': {rows: 2}}}}
        schema={{type: 'object', properties: structured ? {
          prefix: {type: 'string', title: t('numbering.prefix', '固定前缀'), maxLength: 120},
          date: {type: 'string', title: t('numbering.dateFormat', '日期格式'), oneOf: [
            {const: '', title: t('numbering.noDate', '不含日期')}, ...serialDateFormats.map(value => ({const: value, title: value})),
          ]},
          ...(format.date ? {separator: {type: 'string' as const, title: t('numbering.separator', '日期后的分隔符'), maxLength: 120}} : {}),
          width: {type: 'integer', title: t('numbering.width', '序号最少位数'), enum: Array.from({length: 18}, (_, i) => i + 1)},
        } : {expression: {type: 'string', title: t('numbering.expression', '规则表达式'), maxLength: 240,
          description: t('numbering.expressionHint', '用 {date:yyyyMMdd} 写入日期，用 {seq:4} 将序号补齐到 4 位，其余部分作为固定文本。')}}}}
        onChange={({formData}, field) => {
          if (locked || !field || !formData) return;
          setFormat(structured ? {kind: 'parts', prefix: formData.prefix ?? '', date: formData.date ?? '',
            separator: formData.separator ?? '', width: formData.width ?? 1} : {kind: 'expression', expression: formData.expression ?? ''});
        }}/>
      {!readOnly && <TableActions selectedKeys={[]} selectedRows={[]} buttons={[{key: 'switch', sort: 0, icon: 'EditOutlined',
        disabled: locked || !structured && asParts.kind !== 'parts', text: structured
          ? t('numbering.editExpression', '编辑表达式') : t('numbering.editParts', '按格式配置')}]}
        onButtonEvents={{switch: () => {if (!locked) setFormat(structured ? {kind: 'expression', expression} : asParts);}}}/>}
      <SForm hideSubmit idPrefix="serial_number_settings" disabled={locked} formContext={context} formData={settings}
        schema={{type: 'object', properties: {
          reset: {type: 'string', title: t('numbering.reset', '重置周期'), oneOf: resetOptions.map(option => ({const: option.const, title: option.title}))},
          zone: {type: 'string', title: t('numbering.zone', '时区'), enum: [...timeZones]},
          start: {type: 'integer', title: t('numbering.start', '起始序号'), minimum: 1, maximum: 999_999_999},
        }}} onChange={({formData}, field) => {if (!locked && field && formData) setSettings(formData);}}/>
    </>}
    <Alert style={{marginTop: 12}} type={preview ? 'info' : 'warning'} showIcon
      title={preview ? t('numbering.preview', '生成示例') : t('numbering.invalid', '请检查表达式、重置周期和时区。')}
      description={preview ? <div style={{overflowWrap: 'anywhere'}}>{preview.samples.map(sample => <div key={sample}><code>{sample}</code></div>)}</div>
        : !validParts ? t('numbering.literalHint', '固定文本仅支持文字、数字、空格和符号 _ . / -。')
        : t('numbering.periodHint', '规则须包含一个序号。按年、月或日重置时，日期格式须能标识完整周期。')}/>
  </Modal>;
}
