import type {WidgetProps} from '@rjsf/utils';
import UserSelect from '../../UserSelect';
import RoleSelect, {type RoleSelectProps} from '../../RoleSelect';
import TenantSelect from '../../TenantSelect';

type ComponentPropsMap = Record<string, {kind?: string; value?: string | null} | undefined>;

function decodeJsonArray(raw: unknown): string[] {
  if (Array.isArray(raw)) return raw.filter((item): item is string => typeof item === 'string' && item.trim().length > 0);
  if (typeof raw !== 'string' || !raw.trim()) return [];
  try {
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed)
      ? parsed.filter((item): item is string => typeof item === 'string' && item.trim().length > 0)
      : [];
  } catch {
    return [];
  }
}

/** Schema/annotation adapters preserve form validation, focus and single/multiple value contracts. */
export function DomainSelectWidget({kind, id, value, onChange, options, schema, disabled, readonly, required,
  placeholder, rawErrors, onBlur, onFocus}: WidgetProps & {kind: 'user' | 'role' | 'tenant'}) {
  const compProps = (options.componentProperties ?? {}) as ComponentPropsMap;
  const schemaMultiple = Array.isArray(schema.type) ? schema.type.includes('array') : schema.type === 'array';
  const jsonArray = (schema['x-json-value'] === true || options.jsonArray === true)
    && (options.multiple === true || compProps.multiple?.value === 'true');
  const multiple = schemaMultiple || options.multiple === true || jsonArray;
  const parsedMaxCount = Number(compProps.maxCount?.value);
  const maxCount = typeof schema.maxItems === 'number'
    ? schema.maxItems
    : Number.isSafeInteger(parsedMaxCount) && parsedMaxCount > 0
      ? Math.min(parsedMaxCount, 50)
      : kind === 'tenant' ? undefined : 50;
  const common = {id, disabled: disabled || readonly, allowClear: !required, placeholder,
    status: rawErrors?.length ? 'error' as const : undefined, maxTagCount: 'responsive' as const,
    onBlur: () => onBlur?.(id, value), onFocus: () => onFocus?.(id, value)};
  const selection = multiple
    ? {
      ...common,
      multiple: true as const,
      value: jsonArray ? decodeJsonArray(value) : (Array.isArray(value) ? value : []),
      maxCount,
      onChange: (next?: string[]) => {
        if (jsonArray) {
          const cleaned = Array.isArray(next) ? next.filter(Boolean) : [];
          onChange(cleaned.length ? JSON.stringify(cleaned) : undefined);
        } else {
          onChange(next);
        }
      },
    }
    : {...common, multiple: false as const, value: typeof value === 'string' ? value : undefined,
      onChange: (next?: string) => onChange(next)};
  if (kind === 'tenant') return <TenantSelect {...selection} directory={options.directory === 'platform' ? 'platform' : 'current'}/>;
  if (kind === 'role') {
    const rawDir = options.directory ?? compProps.directory?.value;
    const directory: RoleSelectProps['directory'] = rawDir === 'current'
      ? 'current' : rawDir === 'tenant-ids' ? 'tenant-ids' : 'tenant-authorities';
    const excludeAdmin = typeof options.excludeAdmin === 'boolean'
      ? options.excludeAdmin
      : compProps.excludeAdminRoles?.value !== 'false';
    return <RoleSelect {...selection} directory={directory} excludeAdmin={excludeAdmin}/>;
  }
  const userDir = options.directory ?? compProps.directory?.value;
  return <UserSelect {...selection} directory={userDir === 'accounts' ? 'accounts' : 'tenant'} accountOptions={options}/>;
}
export const UserSelectWidget = (props: WidgetProps) => <DomainSelectWidget {...props} kind="user"/>;
export const RoleSelectWidget = (props: WidgetProps) => <DomainSelectWidget {...props} kind="role"/>;
export const TenantSelectWidget = (props: WidgetProps) => <DomainSelectWidget {...props} kind="tenant"/>;
