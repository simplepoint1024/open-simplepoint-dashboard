import React, {useEffect, useMemo, useState} from 'react';
import {Select} from 'antd';
import type {WidgetProps} from '@rjsf/utils';
import {createIcon, loadOutlinedIconNames, outlinedIconNames} from '@simplepoint/shared/types/icon';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';

const IconPicker: React.FC<WidgetProps> = ({id, value, disabled, readonly, autofocus, onChange, placeholder, rawErrors, options}) => {
  const {t} = useI18n();
  const [allIconNames, setAllIconNames] = useState<string[] | null>(null);
  const [loadingIcons, setLoadingIcons] = useState(false);

  const ensureFullCatalog = () => {
    if (allIconNames || loadingIcons || options?.enumOptions) return;
    setLoadingIcons(true);
    void loadOutlinedIconNames()
      .then((names) => setAllIconNames(names))
      .catch(() => {})
      .finally(() => setLoadingIcons(false));
  };

  useEffect(() => {
    if (typeof value === 'string' && value && !outlinedIconNames.includes(value)) {
      ensureFullCatalog();
    }
  }, [value]);

  const opts = useMemo(() => {
    const names = allIconNames ?? outlinedIconNames;
    const list = options?.enumOptions ?? names.map((name) => ({ value: name, label: name }));
    return list.map((o) => ({
      value: o.value,
      label: (
        <span style={{display: 'inline-flex', alignItems: 'center', gap: 8}}>
          <span style={{width: 16, height: 16, display: 'inline-flex', alignItems: 'center', justifyContent: 'center'}}>
            {typeof o.value === 'string' ? createIcon(o.value) : null}
          </span>
          <span>{o.label}</span>
        </span>
      )
    }));
  }, [options, allIconNames]);

  const status = rawErrors && rawErrors.length > 0 ? 'error' : undefined;

  return (
    <Select
      id={id}
      showSearch
      allowClear
      loading={loadingIcons}
      placeholder={placeholder || t('icon.placeholder.select', '选择图标')}
      value={typeof value === 'string' ? value : undefined}
      disabled={disabled || readonly}
      autoFocus={autofocus}
      onOpenChange={(open) => {
        if (open) ensureFullCatalog();
      }}
      onChange={(v) => onChange(v)}
      optionFilterProp="value"
      options={opts}
      status={status}
      style={{ width: '100%' }}
    />
  );
};

export default IconPicker;
