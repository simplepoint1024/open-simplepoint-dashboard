import type {WidgetProps} from '@rjsf/utils';
import {Input, Select, Space} from 'antd';
import {useEffect, useMemo, useState} from 'react';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {
  REGIONAL_PROFILES,
  composeE164,
  getProfileByRegion,
  parsePhoneNumber,
  resolveRegionForLocale,
} from '@simplepoint/shared/format/regional';
import type {FormValue} from '../../FormRuntime/contracts';
import {usePopupOwner} from './usePopupOwner';

function parseAllowedRegions(raw?: string | null): string[] {
  if (!raw) return [];
  return raw
    .split(',')
    .map(item => item.trim().toUpperCase())
    .filter(Boolean);
}

/**
 * Region/locale-adaptive international phone input widget.
 * Automatically follows the active platform locale unless pinned to a specific defaultRegion,
 * and serializes canonical E.164 values (e.g. +8613800138000).
 */
export default function PhoneInputWidget(props: WidgetProps) {
  const {locale} = useI18n();
  const [selectOpen, setSelectOpen] = useState(false);
  const popupOwnerRef = usePopupOwner(selectOpen, () => setSelectOpen(false));
  const componentProps = (props.options?.componentProperties ?? {}) as Record<string, FormValue>;
  const defaultRegionProp = componentProps.defaultRegion?.value ?? (props.options?.defaultRegion as string | undefined) ?? 'AUTO';
  const allowedList = useMemo(
    () => parseAllowedRegions(componentProps.allowedRegions?.value ?? (props.options?.allowedRegions as string | undefined)),
    [componentProps.allowedRegions?.value, props.options?.allowedRegions],
  );
  const allowInternational = componentProps.allowInternational?.value !== 'false' && props.options?.allowInternational !== false;

  const availableProfiles = useMemo(() => {
    const base = allowedList.length > 0
      ? REGIONAL_PROFILES.filter(item => allowedList.includes(item.region))
      : REGIONAL_PROFILES;
    return base.length > 0 ? base : REGIONAL_PROFILES;
  }, [allowedList]);

  const resolvedDefaultRegion = useMemo(() => {
    const candidate = resolveRegionForLocale(locale, defaultRegionProp);
    return availableProfiles.some(item => item.region === candidate)
      ? candidate
      : availableProfiles[0].region;
  }, [availableProfiles, defaultRegionProp, locale]);

  const parsed = useMemo(
    () => parsePhoneNumber(props.value, locale, resolvedDefaultRegion),
    [props.value, locale, resolvedDefaultRegion],
  );

  const [selectedRegion, setSelectedRegion] = useState<string>(parsed.region);

  // When value is empty or has no explicit dial code, automatically follow locale/region changes.
  useEffect(() => {
    if (!props.value || !parsed.hasExplicitDialCode) {
      setSelectedRegion(resolvedDefaultRegion);
    } else if (availableProfiles.some(item => item.region === parsed.region)) {
      setSelectedRegion(parsed.region);
    }
  }, [availableProfiles, parsed.hasExplicitDialCode, parsed.region, props.value, resolvedDefaultRegion]);

  const activeProfile = getProfileByRegion(selectedRegion);
  const isZh = locale.toLowerCase().startsWith('zh');
  const isDisabled = Boolean(props.disabled || props.readonly);

  const regionOptions = useMemo(
    () => availableProfiles.map(item => ({
      value: item.region,
      label: `${item.region} ${item.dialCode}`,
      searchText: `${item.region} ${item.dialCode} ${item.labelZh} ${item.labelEn}`.toLowerCase(),
      displayName: `${isZh ? item.labelZh : item.labelEn} (${item.dialCode})`,
    })),
    [availableProfiles, isZh],
  );

  const handleRegionChange = (nextRegion: string) => {
    setSelectedRegion(nextRegion);
    if (parsed.nationalNumber) {
      props.onChange(composeE164(nextRegion, parsed.nationalNumber));
    }
  };

  const handleNumberChange = (rawInput: string) => {
    const trimmed = rawInput.trim();
    if (!trimmed) {
      props.onChange(undefined);
      return;
    }
    if (trimmed.startsWith('+') || trimmed.startsWith('00')) {
      const nextParsed = parsePhoneNumber(trimmed, locale, selectedRegion);
      if (availableProfiles.some(item => item.region === nextParsed.region)) {
        setSelectedRegion(nextParsed.region);
      }
      props.onChange(nextParsed.e164 || trimmed);
      return;
    }
    props.onChange(composeE164(selectedRegion, trimmed));
  };

  return (
    <div ref={popupOwnerRef} style={{width: '100%'}}>
    <Space.Compact style={{width: '100%'}}>
      <Select
        aria-label={`${props.label || 'Phone'} region`}
        value={selectedRegion}
        open={selectOpen}
        onOpenChange={setSelectOpen}
        disabled={isDisabled || !allowInternational || availableProfiles.length <= 1}
        showSearch
        optionLabelProp="label"
        getPopupContainer={() => popupOwnerRef.current ?? document.body}
        popupMatchSelectWidth={240}
        style={{width: 112, flexShrink: 0}}
        options={regionOptions.map(opt => ({
          value: opt.value,
          label: opt.label,
          title: opt.displayName,
          searchText: opt.searchText,
          children: opt.displayName,
        }))}
        optionRender={option => (
          <div style={{display: 'flex', justifyContent: 'space-between', gap: 8}}>
            <span>{option.data.title}</span>
          </div>
        )}
        filterOption={(input, option) =>
          String(option?.searchText ?? '').includes(input.trim().toLowerCase())
        }
        onChange={handleRegionChange}
      />
      <Input
        id={props.id}
        aria-label={props.label}
        value={parsed.nationalNumber}
        disabled={isDisabled}
        status={props.rawErrors?.length ? 'error' : undefined}
        placeholder={props.placeholder || activeProfile.example}
        maxLength={24}
        onChange={event => handleNumberChange(event.target.value)}
        onBlur={() => props.onBlur(props.id, props.value)}
        onFocus={() => props.onFocus(props.id, props.value)}
      />
    </Space.Compact>
    </div>
  );
}
