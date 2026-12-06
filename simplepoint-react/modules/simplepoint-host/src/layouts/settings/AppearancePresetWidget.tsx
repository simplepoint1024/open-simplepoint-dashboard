import {useId, type CSSProperties} from 'react';
import type {WidgetProps} from '@rjsf/utils';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {previewPalette} from '@/appearance/palette';
import {useAppearance} from '@/appearance/useAppearance';

/** Theme swatches preview the actual preset roles; native radios retain arrow-key selection. */
export default function AppearancePresetWidget({id, schema, options, value, onChange, disabled, readonly}: WidgetProps) {
  const group = useId();
  const selected = usePageSelected();
  const {resolvedMode} = useAppearance();
  return <fieldset id={id} className="appearance-presets" disabled={disabled || readonly || !selected}>
    <legend>{schema.title}</legend>
    <div className="appearance-preset-grid">
      {options.enumOptions?.map(({value: preset, label}) => {
        const colors = previewPalette(preset, resolvedMode);
        const style = {
          '--preview-surface': colors.surface, '--preview-workspace': colors.workspace, '--preview-primary': colors.primary,
          '--preview-selection': colors.selected, '--preview-outline': colors.outlineVariant, '--preview-text': colors.onSurface,
        } as CSSProperties;
        return <label key={preset} className="appearance-choice" data-preset={preset} style={style}>
          <span className="appearance-sample" aria-hidden="true">
            <span className="appearance-sample-bar"><i/></span>
            <span className="appearance-sample-nav"><i/><i/><i/></span>
            <span className="appearance-sample-page">
              <span className="appearance-sample-head"><i/><b/></span>
              <span className="appearance-sample-row"/><span className="appearance-sample-row"/><span className="appearance-sample-row"/>
            </span>
          </span>
          <span className="appearance-choice-label">
            <input type="radio" name={group} value={preset} checked={preset === value} onChange={() => onChange(preset)}/>
            {label}
          </span>
        </label>;
      })}
    </div>
  </fieldset>;
}
