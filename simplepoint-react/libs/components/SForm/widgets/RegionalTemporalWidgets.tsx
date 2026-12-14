import type {WidgetProps} from '@rjsf/utils';
import {DatePicker} from 'antd';
import dayjs from 'dayjs';
import customParseFormat from 'dayjs/plugin/customParseFormat';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {regionalDateFormat, regionalDateTimeFormat} from '@simplepoint/shared/format/regional';
import {dateFormValue} from '../dateValue';

dayjs.extend(customParseFormat);

/** Locale/region-adaptive calendar date picker; always serializes canonical ISO YYYY-MM-DD. */
export function RegionalDateWidget(props: WidgetProps) {
  const {locale} = useI18n();
  const displayFormat = regionalDateFormat(locale);
  const raw = props.value == null || props.value === '' ? undefined : String(props.value).trim();
  const parsed = raw ? dayjs(raw, 'YYYY-MM-DD', true) : null;
  const fallback = !parsed?.isValid() && raw ? dayjs(raw) : parsed;
  const value = fallback && fallback.isValid() ? fallback : null;

  return (
    <DatePicker
      id={props.id}
      aria-label={props.label}
      value={value}
      format={displayFormat}
      placeholder={props.placeholder || displayFormat}
      disabled={props.disabled || props.readonly}
      status={props.rawErrors?.length ? 'error' : undefined}
      style={{width: '100%'}}
      onChange={next => props.onChange(dateFormValue(props.schema, next ? next.format('YYYY-MM-DD') : undefined))}
      onBlur={() => props.onBlur(props.id, props.value)}
      onFocus={() => props.onFocus(props.id, props.value)}
    />
  );
}

/** Locale/region-adaptive datetime picker; converts offset-bearing instants to viewer zone for display and stores ISO-8601. */
export function RegionalDateTimeWidget(props: WidgetProps) {
  const {locale} = useI18n();
  const displayFormat = regionalDateTimeFormat(locale);
  const raw = props.value == null || props.value === '' ? undefined : String(props.value).trim();
  const parsed = raw ? dayjs(raw) : null;
  const value = parsed && parsed.isValid() ? parsed : null;
  const use12Hours = /A$/i.test(displayFormat);

  return (
    <DatePicker
      id={props.id}
      aria-label={props.label}
      showTime={{use12Hours}}
      value={value}
      format={displayFormat}
      placeholder={props.placeholder || displayFormat}
      disabled={props.disabled || props.readonly}
      status={props.rawErrors?.length ? 'error' : undefined}
      style={{width: '100%'}}
      onChange={next => props.onChange(dateFormValue(props.schema, next ? next.toDate().toISOString() : undefined))}
      onBlur={() => props.onBlur(props.id, props.value)}
      onFocus={() => props.onFocus(props.id, props.value)}
    />
  );
}
