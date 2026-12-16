import type {IChangeEvent} from '@rjsf/core';
import type {CustomValidator, GenericObjectType, RegistryFieldsType, RJSFSchema, UiSchema} from '@rjsf/utils';
import type {ColumnType} from 'antd/es/table';
import type {TableSchema} from '@simplepoint/shared/hooks/useSchema';
import type {Page} from '@simplepoint/shared/types/request';
import type {ReactNode} from 'react';
import type {TableButtonProps, TableProps} from '../Table';

export type SimpleTableRecord = Record<string, unknown>;
export type SimpleTableFormData = GenericObjectType;
export type SimpleTableSchema = TableSchema;

/** Business pages may own their queries/forms while reusing the platform table view.
 * This mode does not fetch a CRUD schema or create a second pagination/query controller.
 */
export type ControlledSimpleTableProps<T extends object = SimpleTableRecord> = TableProps<T> & {
  mode: 'controlled';
};

export type SimpleTableRefreshTargets = {
  page?: boolean;
  schema?: boolean;
};

export type SimpleTableColumnOverride<T = SimpleTableRecord> = Partial<ColumnType<T>> & {
  order?: number;
};

export type SimpleTableSubmitAction = 'add' | 'edit';

/** Custom layouts share the table's draft, drawer guard, permission gate and write lifecycle. */
export type SimpleTableFormContext<
  TFormData = SimpleTableFormData,
  TEditing = SimpleTableRecord,
> = {
  formData: TFormData;
  editingRecord: TEditing | null;
  disabled: boolean;
  readOnly: boolean;
  submitting: boolean;
  onChange: (value: TFormData, options?: {dirty?: boolean}) => void;
  /** Call after layout-specific validation; the controller accepts at most one active write. */
  onSubmit: (value: TFormData) => Promise<void>;
};

export type SimpleTableErrorAction = SimpleTableSubmitAction | 'delete';
export type SimpleTableErrorMessageResolver = (
  error: unknown,
  action: SimpleTableErrorAction,
) => string | undefined;

export type SimpleTablePageRequest = {
  page: number;
  size: number;
  /** Transport-safe conditions: columns named page/size/sort are merged into $query. */
  filters: Record<string, string>;
  sort?: string | string[];
  signal?: AbortSignal;
};

export type SimpleTableTreeConfig<T = SimpleTableRecord> = {
  hasChildren: (record: T) => boolean;
  loadChildren?: (record: T, signal?: AbortSignal) => Promise<T[]>;
  loadChildrenPage?: (record: T, page: number, signal: AbortSignal) => Promise<import('../TreeTable/childPages').ChildPage<T>>;
};

/** Resource details can share the same schema, actions, editor and operation lifecycle. */
export type SimpleTableContentContext<T = SimpleTableRecord> = Pick<TableProps<T>, 'buttons' | 'onButtonEvents' | 'isButtonDisabled' | 'isButtonVisible'> & {
  data?: Page<T>;
  loading: boolean;
  failed: boolean;
};

export type SimpleTableBeforeSubmitContext<
  TFormData = SimpleTableFormData,
  TEditing = SimpleTableRecord,
> = {
  action: SimpleTableSubmitAction;
  formData: TFormData;
  currentEditing: TEditing | null;
  baseUrl: string;
  /** Read-only asynchronous preparation is cancelable before a real write is dispatched. */
  signal: AbortSignal;
};

export type SimpleTableAfterSubmitContext<
  TFormData = SimpleTableFormData,
  TEditing = SimpleTableRecord,
> = SimpleTableBeforeSubmitContext<TFormData, TEditing> & {
  submittedData: TFormData;
  result: unknown;
};

export interface SimpleTableProps<
  T = SimpleTableRecord,
  TFormData = SimpleTableFormData,
  TEditing = T,
> {
  renderContent?: (context: SimpleTableContentContext<T>) => ReactNode;
  cards?: TableProps<T>['cards'];
  rowActions?: TableProps<T>['rowActions'];
  /** Opt in only if the entire route has no state outside this table that must survive eviction. */
  allowTabEviction?: boolean;
  schemaStaleTime?: number;
  /** Observed server schema context; included in cache and operation ownership. */
  schemaParams?: Record<string, string>;
  virtual?: boolean;
  queryContext?: string;
  confirmDiscard?: boolean;
  drawerTitle?: string;
  drawerWidth?: number | string;
  /** Freeze inputs while a custom writer retains an uncertain operation for exact retry. */
  formReadOnly?: boolean;
  /** Keep the editor available until a custom writer resolves an uncertain commit. */
  formCloseDisabled?: boolean;
  formCustomValidate?: CustomValidator;
  onRowDoubleClick?: (record: T, key: React.Key) => void;
  onRowClick?: (record: T, key: React.Key) => void;
  rowSelection?: TableProps<T>['rowSelection'];
  onSelectionChange?: TableProps<T>['onSelectionChange'];
  name: string;
  /** Preserve a resource's established table preference key when migrating its CRUD controller. */
  storageKey?: string;
  baseUrl: string;
  initialFilters?: Record<string, string>;
  customButtonEvents?: Record<string, (selectedRowKeys: React.Key[], selectedRows: T[], props: TableButtonProps) => void>;
  customButtons?: TableButtonProps[];
  isButtonVisible?: TableProps<T>['isButtonVisible'];
  isButtonDisabled?: (
    button: TableButtonProps,
    selectedRowKeys: React.Key[],
    selectedRows: T[],
  ) => boolean;
  drawerOpen?: boolean;
  onDrawerOpenChange?: (open: boolean) => void;
  /** Let a containing configuration panel protect this table's nested editor/confirmation/write. */
  onInteractionLockChange?: (locked: boolean) => void;
  /** Close page-owned overlays when schema/list reads revoke access; transport failures do not trigger this. */
  onReadAccessDenied?: (error: unknown) => void;
  editingRecord?: T | Partial<TEditing> | SimpleTableRecord | null;
  /** Emits the active editing snapshot when the drawer opens/closes; accepts narrow page-owned setters. */
  onEditingRecordChange?(record: IChangeEvent['formData'] | null): void;
  initialValues?: Partial<TFormData> | SimpleTableRecord;
  onSubmit?(
    action: SimpleTableSubmitAction,
    formData: TFormData,
    currentEditing: NoInfer<TEditing>,
    context: SimpleTableBeforeSubmitContext<TFormData, NoInfer<TEditing>>,
  ): Promise<unknown> | unknown;
  beforeSubmit?(context: SimpleTableBeforeSubmitContext<TFormData, NoInfer<TEditing>>): Promise<TFormData | void> | TFormData | void;
  /** Synchronous final projection for the default writer, after captured-record merging and field ACL filtering. */
  defaultSubmitDataTransform?(data: TFormData, context: SimpleTableBeforeSubmitContext<TFormData, NoInfer<TEditing>>): TFormData;
  afterSubmit?(context: SimpleTableAfterSubmitContext<TFormData, NoInfer<TEditing>>): Promise<void> | void;
  formSchemaTransform?(schema: TableSchema, editingRecord: NoInfer<TEditing> | null): TableSchema | RJSFSchema;
  /** Shared presentation metadata for table filters and forms; query field identifiers stay unchanged. */
  schemaTransform?(schema: TableSchema): TableSchema | RJSFSchema;
  /** Loads a complete editing snapshot when list rows deliberately omit child or large values. */
  loadEditingRecord?: (record: T, signal: AbortSignal) => Promise<T>;
  formFields?: RegistryFieldsType;
  renderForm?: (context: SimpleTableFormContext<TFormData, NoInfer<TEditing>>) => ReactNode;
  formUiSchema?: UiSchema | {
    bivarianceHack(formData: NoInfer<TFormData>, schema: TableSchema, current: NoInfer<TEditing> | null): UiSchema;
  }['bivarianceHack'];
  /** Genuine form-engine change hook, e.g. clear a typed selection when its directory discriminator changes. */
  formDataTransform?(next: NoInfer<TFormData>, previous: NoInfer<TFormData>): TFormData;
  columnOverrides?: Record<string, SimpleTableColumnOverride<T>>;
  i18nNamespaces: string[];
  submitRefreshTargets?: SimpleTableRefreshTargets;
  deleteRefreshTargets?: SimpleTableRefreshTargets;
  errorMessageResolver?: SimpleTableErrorMessageResolver;
  loadPage?: (request: SimpleTablePageRequest) => Promise<Page<T>>;
  /** Executes a resource-specific optimistic delete while preserving the shared confirmation UI. */
  deleteRows?: (rows: T[], signal: AbortSignal) => Promise<unknown> | unknown;
  /** Names the irreversible effect in the shared confirmation for permanent deletion. */
  permanentDelete?: boolean;
  tree?: SimpleTableTreeConfig<T>;
}
