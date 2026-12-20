import type {LocalizedText} from '../../shared/i18n/localizedText.ts';
export type FormFieldType =
  | 'STRING'
  | 'TEXT'
  | 'BOOLEAN'
  | 'INT32'
  | 'INT64'
  | 'DECIMAL'
  | 'DATE'
  | 'TIME'
  | 'DATETIME'
  | 'UUID'
  | 'JSON';

export type FormValueKind =
  | 'STRING'
  | 'BOOLEAN'
  | 'INTEGER'
  | 'DECIMAL'
  | 'DATE'
  | 'TIME'
  | 'DATETIME'
  | 'UUID'
  | 'JSON'
  | 'NULL';

export type FormValue = {kind: FormValueKind; value?: string | null};
export type FormDynamicDefault = 'CURRENT_USER' | 'CURRENT_DEPT' | 'TODAY' | 'NOW';
export type FormChoiceOption = {value: string; label: string; labelLocalization?: LocalizedText | null};
export type FormFieldWritePolicy = 'EDITABLE' | 'CREATE_ONLY' | 'UNTIL_SUBMITTED';

export type FormFieldValidation = {minLength?: number; maxLength?: number; pattern?: string; patternMessage?: string};
export type FormFieldAccess = {readOnly?: boolean; create?: 'WRITE' | 'HIDDEN'; edit?: 'WRITE' | 'READ' | 'HIDDEN'};
export type FormPresentation = {listFieldOrder: string[]; labelWidth?: number | null};
export type FormPrintPaperSize = 'A4' | 'LETTER';
export type FormPrintOrientation = 'PORTRAIT' | 'LANDSCAPE';
export type FormPrintTemplate = {
  enabled: boolean;
  paperSize: FormPrintPaperSize;
  orientation: FormPrintOrientation;
  headerTitle?: string | null;
  subtitle?: string | null;
  logoObjectId?: string | null;
  showQrCode: boolean;
  watermarkText?: string | null;
  signatureLabels?: string[];
  footerNote?: string | null;
  hiddenFieldIds?: string[];
};
export type FormReferenceValueMode = 'LIVE' | 'SERVER_SNAPSHOT' | 'EDITABLE_DEFAULT';
export type FormRuntimeReference = {relationId: string; allowDrillThrough: boolean;
  contextual?: boolean | null; searchable?: boolean | null;
  mappings?: {mappingId: string; destinationFieldId: string; mode: FormReferenceValueMode; nullPolicy?: 'CLEAR' | 'PRESERVE' | 'REJECT' | null}[];
  mappingWritable?: boolean | null;
  autoSelectSingle?: boolean | null;
  contextInputs?: {source: 'FORM' | 'ROW'; fieldId: string; type: FormFieldType}[]};
export type FormFieldDefinition = {
  reference?: FormRuntimeReference | null;
  referenceValueMode?: FormReferenceValueMode | null;
  /** Server-owned output; expressions and dependency metadata are never exposed to runtime clients. */
  calculated?: boolean | null;
  generatedSerialNumber?: boolean | null;
  access?: FormFieldAccess | null;
  validation?: FormFieldValidation | null;
  fieldId: string;
  label: string; labelLocalization?: LocalizedText | null;
  type: FormFieldType;
  submitRequired: boolean;
  length?: number | null;
  precision?: number | null;
  scale?: number | null;
  defaultValue?: FormValue | null;
  dynamicDefault?: FormDynamicDefault | null;
  choices: FormChoiceOption[];
  writePolicy?: FormFieldWritePolicy | null;
};

export type FormComponentDefinition = {
  componentId: string;
  componentType: string;
  componentVersion: string;
  fieldId?: string | null;
  columnSpan: number;
  label?: string | null;
  labelLocalization?: LocalizedText | null;
  description?: string | null;
  placeholder?: string | null;
  targetSceneId?: string | null;
  readOnly: boolean;
  properties: Record<string, FormValue>;
  children: FormComponentDefinition[];
};

export type FormSceneDefinition = {
  sceneId: string;
  code: string;
  name: string;
  type: 'MAIN' | 'DIALOG' | 'DRAWER';
  width?: number | null;
  root: FormComponentDefinition;
};

export type FormConditionOperator =
  | 'AND'
  | 'OR'
  | 'NOT'
  | 'EQUALS'
  | 'NOT_EQUALS'
  | 'IN'
  | 'NOT_IN'
  | 'GREATER_THAN'
  | 'GREATER_THAN_OR_EQUAL'
  | 'LESS_THAN'
  | 'LESS_THAN_OR_EQUAL'
  | 'IS_EMPTY'
  | 'IS_NOT_EMPTY';

export type FormCondition = {
  operator: FormConditionOperator;
  fieldId?: string | null;
  values: FormValue[];
  children: FormCondition[];
  compareFieldId?: string | null;
};

export type FormRuleDefinition = {
  ruleId: string;
  targetComponentId: string;
  effect: 'SHOW' | 'HIDE' | 'ENABLE' | 'DISABLE' | 'REQUIRE' | 'OPTIONAL';
  condition: FormCondition;
};

export type FormDetailDefinition = {detailId: string; label: string; labelLocalization?: LocalizedText | null; fields: FormFieldDefinition[]; readOnlyFieldIds?: string[]};

export type FormValidationConstraint = {
  constraintId: string;
  kind:
    | 'RANGE'
    | 'AFTER'
    | 'COMPARE'
    | 'DETAIL_COUNT'
    | 'DETAIL_RANGE'
    | 'DETAIL_SUM'
    | 'NO_OVERLAP'
    | 'RELATION_LIMIT'
    | 'RELATION_MATCH';
  fieldId?: string | null; otherFieldId?: string | null; detailId?: string | null; detailFieldId?: string | null;
  minimum?: string | null; maximum?: string | null; message: string;
  operator?: 'LT' | 'LE' | 'GT' | 'GE' | 'EQ' | 'NE' | 'IN' | 'NOT_IN' | null;
  scopeFieldIds?: string[] | null;
  startFieldId?: string | null;
  endFieldId?: string | null;
  excludeFieldId?: string | null;
  excludeValues?: string[] | null;
  expectedValues?: string[] | null;
  relationId?: string | null;
  targetFieldId?: string | null;
  condition?: FormCondition | null;
};

export type ApplicationFormDocument = {
  presentation?: FormPresentation | null;
  printTemplate?: FormPrintTemplate | null;
  constraints?: FormValidationConstraint[];
  contractVersion: string;
  details?: FormDetailDefinition[];
  fields: FormFieldDefinition[];
  scenes: FormSceneDefinition[];
  rules: FormRuleDefinition[];
};

export type ApplicationFormRuntimeView = {
  applicationId: string;
  pageId: string;
  pageName: string;
  formId: string;
  formName: string;
  formVersion: number;
  /** Highest activated version governing form-wide write restrictions; older servers omit it. */
  writePolicyVersion?: number;
  sceneId: string;
  resourceCode: string;
  capabilities: {
    canCreate: boolean;
    canEdit: boolean;
    canDelete: boolean;
    canStartProcess: boolean;
    workflowBound?: boolean;
    canViewProcessHistory?: boolean;
  };
  document: ApplicationFormDocument;
};
