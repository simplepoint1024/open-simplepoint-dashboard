import type {WidgetProps} from '@rjsf/utils';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';

/** Serial numbers are display values and never enter the form's editable payload. */
export default function SerialNumberValue({value, options}: WidgetProps) {
  return <SerialNumberText value={value} awaiting={!!options.awaiting}/>;
}

export function SerialNumberText({value, awaiting}: {value: unknown; awaiting: boolean}) {
  const {t} = useI18n();
  return <span style={{overflowWrap: 'anywhere'}}>{value == null || value === ''
    ? awaiting ? t('numbering.generatedOnSave', '首次保存时生成') : '—'
    : String(value)}</span>;
}
