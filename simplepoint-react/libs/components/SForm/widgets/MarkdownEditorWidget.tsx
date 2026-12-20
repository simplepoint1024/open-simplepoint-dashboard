import type {WidgetProps} from '@rjsf/utils';
import MarkdownEditor, {type MarkdownEditorMode} from '../../MarkdownEditor';

export default function MarkdownEditorWidget(props: WidgetProps) {
  const {id, value, disabled, readonly, placeholder, options, onChange} = props;
  const minHeight = typeof options?.minHeight === 'number' ? options.minHeight : 360;
  const maxHeight = typeof options?.maxHeight === 'number' ? options.maxHeight : 560;
  const defaultMode =
    options?.defaultMode === 'source' || options?.defaultMode === 'preview' || options?.defaultMode === 'split'
      ? (options.defaultMode as MarkdownEditorMode)
      : 'split';

  return (
    <MarkdownEditor
      id={id}
      value={typeof value === 'string' ? value : ''}
      onChange={next => onChange(next === '' ? (options?.emptyValue ?? '') : next)}
      defaultMode={defaultMode}
      minHeight={minHeight}
      maxHeight={maxHeight}
      placeholder={placeholder}
      disabled={Boolean(disabled)}
      readOnly={Boolean(readonly)}
    />
  );
}
