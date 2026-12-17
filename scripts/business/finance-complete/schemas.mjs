/**
 * Complete P0 + P1 + P2 Finance form definitions and upgrades for SimplePoint.
 * Uses only official platform ApplicationFormDocument contractVersion "1" primitives,
 * including the new RELATION_MATCH and detail-row RELATION_LIMIT capabilities.
 */

export const val = (kind, value) => ({kind, value: String(value)});

export const strField = (fieldId, storageCode, label, opts = {}) => ({
  fieldId,
  storageCode,
  label,
  storageLabel: label,
  type: 'STRING',
  storageMode: 'STORED',
  submitRequired: true,
  storageRequired: false,
  length: 120,
  precision: null,
  scale: null,
  defaultValue: null,
  choices: [],
  writePolicy: 'UNTIL_SUBMITTED',
  ...opts,
});

export const serialField = (fieldId, storageCode, label, expression, reset = 'MONTH') => ({
  fieldId,
  storageCode,
  label,
  storageLabel: label,
  type: 'STRING',
  storageMode: 'STORED',
  submitRequired: false,
  storageRequired: false,
  length: 64,
  precision: null,
  scale: null,
  defaultValue: null,
  choices: [],
  serialNumber: {
    version: 1,
    mode: 'CUSTOM',
    expression,
    reset,
    zone: 'Asia/Shanghai',
    start: 1,
  },
});

export const choiceField = (fieldId, storageCode, label, choices, opts = {}) =>
  strField(fieldId, storageCode, label, {
    length: 48,
    choices: choices.map(([value, lbl]) => ({value, label: lbl})),
    ...opts,
  });

export const decField = (fieldId, storageCode, label, opts = {}) => ({
  fieldId,
  storageCode,
  label,
  storageLabel: label,
  type: 'DECIMAL',
  storageMode: 'STORED',
  submitRequired: true,
  storageRequired: false,
  length: null,
  precision: 16,
  scale: 2,
  defaultValue: null,
  choices: [],
  writePolicy: 'UNTIL_SUBMITTED',
  ...opts,
});

export const intField = (fieldId, storageCode, label, opts = {}) => ({
  fieldId,
  storageCode,
  label,
  storageLabel: label,
  type: 'INT32',
  storageMode: 'STORED',
  submitRequired: true,
  storageRequired: false,
  length: null,
  precision: null,
  scale: null,
  defaultValue: null,
  choices: [],
  writePolicy: 'UNTIL_SUBMITTED',
  ...opts,
});

export const computedDecField = (fieldId, storageCode, label, expression, opts = {}) => ({
  fieldId,
  storageCode,
  label,
  storageLabel: label,
  type: 'DECIMAL',
  storageMode: 'COMPUTED',
  submitRequired: false,
  storageRequired: false,
  length: null,
  precision: 16,
  scale: 2,
  defaultValue: null,
  choices: [],
  calculation: {languageVersion: '1', expression},
  ...opts,
});

export const dateField = (fieldId, storageCode, label, opts = {}) => ({
  fieldId,
  storageCode,
  label,
  storageLabel: label,
  type: 'DATE',
  storageMode: 'STORED',
  submitRequired: true,
  storageRequired: false,
  length: null,
  precision: null,
  scale: null,
  defaultValue: null,
  choices: [],
  writePolicy: 'UNTIL_SUBMITTED',
  ...opts,
});

export const textField = (fieldId, storageCode, label, required = false, opts = {}) => ({
  fieldId,
  storageCode,
  label,
  storageLabel: label,
  type: 'TEXT',
  storageMode: 'STORED',
  submitRequired: required,
  storageRequired: false,
  length: null,
  precision: null,
  scale: null,
  defaultValue: null,
  choices: [],
  writePolicy: 'UNTIL_SUBMITTED',
  ...opts,
});

export const refField = (fieldId, storageCode, label, required = true, opts = {}) => ({
  fieldId,
  storageCode,
  label,
  storageLabel: label,
  type: 'UUID',
  storageMode: 'REFERENCE',
  submitRequired: required,
  storageRequired: false,
  length: null,
  precision: null,
  scale: null,
  defaultValue: null,
  choices: [],
  ...opts,
});

export const transientField = (fieldId, label, type = 'DECIMAL', opts = {}) => ({
  fieldId,
  storageCode: null,
  label,
  storageLabel: null,
  type,
  storageMode: 'TRANSIENT',
  submitRequired: false,
  storageRequired: false,
  length: type === 'STRING' ? 120 : null,
  precision: type === 'DECIMAL' ? 16 : null,
  scale: type === 'DECIMAL' ? 2 : null,
  defaultValue: null,
  choices: [],
  ...opts,
});

export const attachmentField = (fieldId, storageCode, label) => ({
  fieldId,
  storageCode,
  label,
  storageLabel: label,
  type: 'JSON',
  storageMode: 'ATTACHMENT',
  submitRequired: false,
  storageRequired: false,
  length: null,
  precision: null,
  scale: null,
  defaultValue: null,
  choices: [],
});

export const approvalStatusField = (choices = [
  ['PENDING', '待审批'],
  ['APPROVED', '已通过'],
  ['REJECTED', '已驳回'],
  ['WITHDRAWN', '已撤回'],
]) =>
  choiceField('approvalStatus', 'approval_status', '审批状态', choices, {
    submitRequired: false,
    writePolicy: null,
    defaultValue: val('STRING', 'PENDING'),
    access: {readOnly: false, create: 'HIDDEN', edit: 'WRITE'},
  });

export const applicantFields = () => [
  strField('applicantId', 'applicant_id', '申请人', {length: 64, dynamicDefault: 'CURRENT_USER'}),
  strField('departmentId', 'department_id', '所属部门', {length: 64, dynamicDefault: 'CURRENT_DEPT'}),
];

export const comp = (field, override = {}) => {
  let type = 'field.text';
  if (field.serialNumber) type = 'field.serial-number';
  else if (field.dynamicDefault === 'CURRENT_USER' || field.fieldId.endsWith('OwnerId') || field.fieldId === 'applicantId' || field.fieldId === 'borrowerId' || field.fieldId === 'claimantId' || field.fieldId === 'keeperId' || field.fieldId === 'preparerId') type = 'field.user';
  else if (field.dynamicDefault === 'CURRENT_DEPT' || field.fieldId === 'departmentId') type = 'field.organization';
  else if (field.storageMode === 'REFERENCE') type = 'field.reference';
  else if (field.storageMode === 'ATTACHMENT') type = 'field.attachment';
  else if (field.choices?.length) type = 'field.select';
  else if (field.type === 'DECIMAL' || field.type === 'INT32') type = 'field.number';
  else if (field.type === 'DATE') type = 'field.date';
  else if (field.type === 'DATETIME') type = 'field.datetime';
  else if (field.type === 'TEXT') type = 'field.textarea';
  return {
    componentId: `c_${field.fieldId}`,
    componentType: type,
    componentVersion: '1',
    fieldId: field.fieldId,
    columnSpan: ['TEXT', 'JSON'].includes(field.type) ? 24 : 12,
    label: field.label,
    description: null,
    placeholder: null,
    targetSceneId: null,
    readOnly:
      field.storageMode === 'COMPUTED' ||
      field.storageMode === 'TRANSIENT' ||
      field.fieldId === 'approvalStatus',
    properties: {},
    children: [],
    ...override,
  };
};

export const buildDoc = ({
  sceneName,
  fields,
  sections,
  details = [],
  constraints = [],
  rules = [],
  relations = [],
  listFieldOrder = [],
}) => {
  const byId = new Map(fields.map((f) => [f.fieldId, f]));
  const groupNodes = sections.map(([id, label, ids]) => ({
    componentId: `grp_${id}`,
    componentType: 'layout.group',
    componentVersion: '1',
    fieldId: null,
    columnSpan: 24,
    label,
    description: null,
    placeholder: null,
    targetSceneId: null,
    readOnly: false,
    properties: {},
    children: ids.map((fid) => {
      const f = byId.get(fid);
      if (!f) throw new Error(`Unknown fieldId ${fid} in section ${id}`);
      return comp(f);
    }),
  }));
  const detailNodes = details.map((d) => ({
    componentId: `dtl_${d.detailId}`,
    componentType: 'data.detail',
    componentVersion: '1',
    fieldId: null,
    columnSpan: 24,
    label: d.label,
    description: null,
    placeholder: null,
    targetSceneId: null,
    readOnly: false,
    properties: {detailId: val('STRING', d.detailId)},
    children: [],
  }));
  return {
    contractVersion: '1',
    fields,
    indexes: [],
    scenes: [
      {
        sceneId: 'main',
        code: 'main',
        name: sceneName,
        type: 'MAIN',
        width: null,
        root: {
          componentId: 'root',
          componentType: 'layout.form',
          componentVersion: '1',
          fieldId: null,
          columnSpan: 24,
          label: null,
          description: null,
          placeholder: null,
          targetSceneId: null,
          readOnly: false,
          properties: {},
          children: [...groupNodes, ...detailNodes],
        },
      },
    ],
    rules,
    details,
    constraints,
    presentation: {
      listFieldOrder: listFieldOrder.length ? listFieldOrder : fields.slice(0, 6).map((f) => f.fieldId),
      labelWidth: 140,
    },
    relations,
  };
};

export const mkRelation = (
  relationId,
  sourceFieldId,
  target,
  {
    sourceDetailId = null,
    labelFieldId,
    searchFieldIds,
    displayFieldIds,
    candidateFilter = null,
    qualification = null,
    mappings = [],
  },
) => ({
  contractVersion: '1',
  relationId,
  cardinality: 'MANY_TO_ONE',
  sourceField: sourceDetailId ? {detailId: sourceDetailId, fieldId: sourceFieldId} : {fieldId: sourceFieldId},
  target: {
    applicationId: target.applicationId,
    formId: target.formId,
    accessResourceId: target.accessResourceId,
  },
  ...(qualification ? {qualification} : {}),
  referenceView: {
    labelFieldId,
    searchFieldIds,
    displayFieldIds,
    ...(candidateFilter ? {candidateFilter} : {}),
    allowDrillThrough: true,
  },
  ...(mappings.length ? {mappings} : {}),
});

export const periodOpenConstraint = (constraintId, relationId) => ({
  constraintId,
  kind: 'RELATION_MATCH',
  fieldId: null,
  otherFieldId: null,
  detailId: null,
  detailFieldId: null,
  minimum: null,
  maximum: null,
  message: '所属会计期间已结账锁期，禁止提交业务单据',
  operator: 'IN',
  relationId,
  targetFieldId: 'periodStatus',
  expectedValues: ['OPEN'],
});

export const relationStatusConstraint = (constraintId, relationId, targetFieldId, expectedValues, message, detailId = null) => ({
  constraintId,
  kind: 'RELATION_MATCH',
  fieldId: null,
  otherFieldId: null,
  detailId,
  detailFieldId: null,
  minimum: null,
  maximum: null,
  message,
  operator: expectedValues.length === 1 ? 'EQ' : 'IN',
  relationId,
  targetFieldId,
  expectedValues,
});

export const relationLimitConstraint = (
  constraintId,
  {fieldId = null, detailId = null, detailFieldId = null, relationId, targetFieldId, operator = 'LE', message, condition = null},
) => ({
  constraintId,
  kind: 'RELATION_LIMIT',
  fieldId,
  otherFieldId: null,
  detailId,
  detailFieldId,
  minimum: null,
  maximum: null,
  message,
  operator,
  relationId,
  targetFieldId,
  ...(condition ? {condition} : {}),
});

const eqCond = (fieldId, value, kind = 'STRING') => ({
  operator: 'EQUALS',
  fieldId,
  values: [val(kind, value)],
  children: [],
});

/**
 * Returns the 13 new finance form specifications in topological dependency order.
 * Each spec has `buildDocument(targets)` so relation targets resolve to live published IDs.
 */
export function newFinanceFormSpecs() {
  return [
    // 1. 预算科目档案
    {
      code: 'fin_budget_subjects',
      name: '预算科目档案',
      enName: 'Budget Subjects',
      directory: 'budget',
      sort: 0,
      description: '维护企业全面预算科目分类、默认管控模式（刚性/预警/不控）与预警阈值。',
      hasWorkflow: false,
      buildDocument: () => {
        const fields = [
          strField('subjectCode', 'subject_code', '科目编码', {length: 48}),
          strField('subjectName', 'subject_name', '预算科目名称', {length: 120}),
          choiceField('subjectCategory', 'subject_category', '科目大类', [
            ['OPEX', '日常运营费用'],
            ['TRAVEL', '差旅与交通费'],
            ['IT_CLOUD', 'IT 与云资源费'],
            ['MARKETING', '市场推广与招待'],
            ['CAPEX', '资本性支出'],
            ['PROJECT', '专项项目支出'],
          ]),
          choiceField('defaultControlMode', 'default_control_mode', '默认管控模式', [
            ['HARD', '刚性控制（超额禁止提交）'],
            ['WARN', '柔性预警（超额可提交并升级审批）'],
            ['NONE', '仅统计不控'],
          ], {defaultValue: val('STRING', 'HARD')}),
          decField('defaultWarningRatio', 'default_warning_ratio', '默认预警阈值（%）', {
            defaultValue: val('DECIMAL', '80.00'),
          }),
          choiceField('subjectStatus', 'subject_status', '启用状态', [
            ['ACTIVE', '启用'],
            ['DISABLED', '停用'],
          ], {defaultValue: val('STRING', 'ACTIVE')}),
          textField('description', 'description', '核算口径与管控说明', false),
        ];
        return buildDoc({
          sceneName: '预算科目档案',
          fields,
          sections: [
            ['base', '科目基础与管控策略', ['subjectCode', 'subjectName', 'subjectCategory', 'defaultControlMode', 'defaultWarningRatio', 'subjectStatus', 'description']],
          ],
          constraints: [
            {constraintId: 'c_subj_warn_range', kind: 'RANGE', fieldId: 'defaultWarningRatio', minimum: '1', maximum: '100', message: '预警阈值必须在 1% 至 100% 之间'},
          ],
          listFieldOrder: ['subjectCode', 'subjectName', 'subjectCategory', 'defaultControlMode', 'defaultWarningRatio', 'subjectStatus'],
        });
      },
    },

    // 2. 会计期间档案
    {
      code: 'fin_accounting_periods',
      name: '会计期间档案',
      enName: 'Accounting Periods',
      directory: 'gl_tax',
      sort: 0,
      description: '维护月度会计期间及开账/锁期状态；月度结账审批通过后自动锁期，阻断历史期间业务单据提交。',
      hasWorkflow: false,
      buildDocument: () => {
        const fields = [
          strField('periodCode', 'period_code', '会计期间编码', {length: 32}),
          strField('periodName', 'period_name', '会计期间名称', {length: 64}),
          intField('fiscalYear', 'fiscal_year', '会计年度'),
          intField('fiscalMonth', 'fiscal_month', '会计月份'),
          dateField('startDate', 'start_date', '期间开始日期'),
          dateField('endDate', 'end_date', '期间结束日期'),
          choiceField('periodStatus', 'period_status', '期间状态', [
            ['OPEN', '开账中'],
            ['CLOSING', '结账复核中'],
            ['CLOSED', '已结账锁期'],
          ], {defaultValue: val('STRING', 'OPEN'), writePolicy: null}),
          dateField('closedDate', 'closed_date', '锁期结账日期', {submitRequired: false, writePolicy: null}),
          textField('remark', 'remark', '期间备注', false),
        ];
        return buildDoc({
          sceneName: '会计期间档案',
          fields,
          sections: [
            ['period', '会计期间定义与锁期状态', ['periodCode', 'periodName', 'fiscalYear', 'fiscalMonth', 'startDate', 'endDate', 'periodStatus', 'closedDate', 'remark']],
          ],
          constraints: [
            {constraintId: 'c_ap_year', kind: 'RANGE', fieldId: 'fiscalYear', minimum: '2020', maximum: '2099', message: '会计年度须在 2020 至 2099 之间'},
            {constraintId: 'c_ap_month', kind: 'RANGE', fieldId: 'fiscalMonth', minimum: '1', maximum: '12', message: '会计月份须在 1 至 12 之间'},
            {constraintId: 'c_ap_dates', kind: 'AFTER', fieldId: 'endDate', otherFieldId: 'startDate', message: '期间结束日期必须晚于开始日期'},
          ],
          listFieldOrder: ['periodCode', 'periodName', 'fiscalYear', 'fiscalMonth', 'startDate', 'endDate', 'periodStatus', 'closedDate'],
        });
      },
    },

    // 3. 预算执行台账
    {
      code: 'fin_budget_ledgers',
      name: '预算执行台账',
      enName: 'Budget Execution Ledgers',
      directory: 'budget',
      sort: 2,
      description: '按年度/期间、部门与预算科目实时追踪期初预算、调剂额、有效预算、在途预占、累计执行、可用余额及执行率。',
      hasWorkflow: false,
      buildDocument: (t) => {
        const fields = [
          serialField('ledgerNo', 'ledger_no', '预算台账编号', 'BDGL-{date:yyyyMM}{seq:4}'),
          strField('ledgerName', 'ledger_name', '预算台账名称', {length: 140}),
          strField('fiscalYear', 'fiscal_year', '预算年度', {length: 16}),
          dateField('periodStart', 'period_start', '生效开始日期'),
          dateField('periodEnd', 'period_end', '生效结束日期'),
          strField('departmentId', 'department_id', '归属部门', {length: 64, dynamicDefault: 'CURRENT_DEPT'}),
          refField('subjectId', 'subject_id', '预算科目', true),
          refField('projectId', 'project_id', '关联项目（可选）', false),
          choiceField('controlMode', 'control_mode', '管控模式', [
            ['HARD', '刚性控制'],
            ['WARN', '柔性预警'],
            ['NONE', '仅统计不控'],
          ], {defaultValue: val('STRING', 'HARD'), writePolicy: null}),
          decField('warningThreshold', 'warning_threshold', '预警阈值（%）', {
            submitRequired: false,
            defaultValue: val('DECIMAL', '80.00'),
          }),
          decField('initialBudget', 'initial_budget', '期初核定预算（元）', {writePolicy: null}),
          decField('adjustedAmount', 'adjusted_amount', '累计追加/调剂额（元）', {
            submitRequired: false,
            writePolicy: null,
            defaultValue: val('DECIMAL', '0.00'),
          }),
          computedDecField(
            'effectiveBudget',
            'effective_budget',
            '有效预算总额（元）',
            'COALESCE([initialBudget],0)+COALESCE([adjustedAmount],0)',
          ),
          decField('reservedAmount', 'reserved_amount', '审批中预占金额（元）', {
            submitRequired: false,
            writePolicy: null,
            defaultValue: val('DECIMAL', '0.00'),
          }),
          decField('executedAmount', 'executed_amount', '累计已执行金额（元）', {
            submitRequired: false,
            writePolicy: null,
            defaultValue: val('DECIMAL', '0.00'),
          }),
          computedDecField(
            'availableBudget',
            'available_budget',
            '当前可用余额（元）',
            'COALESCE([initialBudget],0)+COALESCE([adjustedAmount],0)-COALESCE([reservedAmount],0)-COALESCE([executedAmount],0)',
          ),
          computedDecField(
            'executionRate',
            'execution_rate',
            '预算执行率（%）',
            'IF(COALESCE([initialBudget],0)+COALESCE([adjustedAmount],0)>0,ROUND((COALESCE([executedAmount],0)*100)/(COALESCE([initialBudget],0)+COALESCE([adjustedAmount],0)),2),0)',
          ),
          choiceField('ledgerStatus', 'ledger_status', '台账状态', [
            ['ACTIVE', '执行中'],
            ['FROZEN', '已冻结'],
            ['CLOSED', '已关闭'],
          ], {defaultValue: val('STRING', 'ACTIVE'), writePolicy: null}),
          strField('sourcePlanId', 'source_plan_id', '来源预算编制单ID', {length: 64, submitRequired: false, writePolicy: null}),
          strField('sourcePlanRowId', 'source_plan_row_id', '来源预算编制行ID', {length: 64, submitRequired: false, writePolicy: null}),
          textField('remark', 'remark', '台账备注', false),
        ];
        return buildDoc({
          sceneName: '预算执行台账',
          fields,
          sections: [
            ['scope', '预算口径与管控策略', ['ledgerNo', 'ledgerName', 'fiscalYear', 'periodStart', 'periodEnd', 'departmentId', 'subjectId', 'projectId', 'controlMode', 'warningThreshold', 'ledgerStatus']],
            ['amounts', '实时预算额度与执行状态', ['initialBudget', 'adjustedAmount', 'effectiveBudget', 'reservedAmount', 'executedAmount', 'availableBudget', 'executionRate']],
            ['trace', '来源追溯与备注', ['sourcePlanId', 'sourcePlanRowId', 'remark']],
          ],
          constraints: [
            {constraintId: 'c_bdgl_dates', kind: 'AFTER', fieldId: 'periodEnd', otherFieldId: 'periodStart', message: '预算结束日期必须晚于开始日期'},
            {constraintId: 'c_bdgl_init_nonneg', kind: 'RANGE', fieldId: 'initialBudget', minimum: '0', maximum: '9999999999', message: '期初核定预算不能为负数'},
            {constraintId: 'c_bdgl_rsv_nonneg', kind: 'RANGE', fieldId: 'reservedAmount', minimum: '0', maximum: '9999999999', message: '预占金额不能为负数'},
            {constraintId: 'c_bdgl_exec_nonneg', kind: 'RANGE', fieldId: 'executedAmount', minimum: '0', maximum: '9999999999', message: '已执行金额不能为负数'},
            {
              constraintId: 'c_bdgl_no_overlap',
              kind: 'NO_OVERLAP',
              scopeFieldIds: ['departmentId', 'subjectId'],
              startFieldId: 'periodStart',
              endFieldId: 'periodEnd',
              excludeFieldId: 'ledgerStatus',
              excludeValues: ['CLOSED'],
              message: '同一部门同一预算科目在重叠期间内已存在有效预算台账',
            },
          ],
          relations: [
            mkRelation('rel_bdgl_subj', 'subjectId', t.fin_budget_subjects, {
              labelFieldId: 'subjectName',
              searchFieldIds: ['subjectCode', 'subjectName'],
              displayFieldIds: ['subjectCode', 'subjectCategory', 'defaultControlMode'],
              candidateFilter: eqCond('subjectStatus', 'ACTIVE'),
            }),
            mkRelation('rel_bdgl_proj', 'projectId', t.fin_projects, {
              labelFieldId: 'projectName',
              searchFieldIds: ['projectCode', 'projectName'],
              displayFieldIds: ['projectCode', 'projectStatus'],
            }),
          ],
          listFieldOrder: ['ledgerNo', 'ledgerName', 'fiscalYear', 'subjectId', 'controlMode', 'effectiveBudget', 'reservedAmount', 'executedAmount', 'availableBudget', 'executionRate', 'ledgerStatus'],
        });
      },
    },

    // 4. 年度/期间预算编制单 (Fan-out CREATE_RECEIPT -> N fin_budget_ledgers!)
    {
      code: 'fin_budget_plans',
      name: '预算编制与下达单',
      enName: 'Budget Plans & Allocations',
      directory: 'budget',
      sort: 1,
      description: '部门按年度/期间编制多科目预算明细；审批通过后按明细行自动扇出生成对应的预算执行台账。',
      hasWorkflow: true,
      workflowKey: 'fin_budget_plan_approval',
      workflowName: '预算编制与下达审批流程',
      buildDocument: (t) => {
        const fields = [
          serialField('planNo', 'plan_no', '预算编制单号', 'BDGP-{date:yyyyMM}{seq:4}'),
          strField('planTitle', 'plan_title', '预算编制主题', {length: 140}),
          strField('fiscalYear', 'fiscal_year', '预算年度', {length: 16}),
          dateField('periodStart', 'period_start', '预算生效开始日期'),
          dateField('periodEnd', 'period_end', '预算生效结束日期'),
          ...applicantFields(),
          refField('projectId', 'project_id', '归属专项项目（可选）', false),
          computedDecField('totalBudgetAmount', 'total_budget_amount', '编制预算总额（元）', 'SUM([planItems.planAmount])'),
          approvalStatusField(),
          attachmentField('attachments', 'attachments', '预算测算表与立项依据'),
          textField('remark', 'remark', '编制说明', false),
        ];
        const planItems = {
          detailId: 'planItems',
          storageCode: 'plan_items',
          label: '分科目预算编制明细',
          fields: [
            refField('subjectId', 'subject_id', '预算科目', true),
            strField('ledgerName', 'ledger_name', '下达台账名称', {length: 140}),
            choiceField('controlMode', 'control_mode', '管控模式', [
              ['HARD', '刚性控制'],
              ['WARN', '柔性预警'],
              ['NONE', '仅统计不控'],
            ], {defaultValue: val('STRING', 'HARD')}),
            decField('warningThreshold', 'warning_threshold', '预警阈值（%）', {
              submitRequired: false,
              defaultValue: val('DECIMAL', '80.00'),
            }),
            decField('planAmount', 'plan_amount', '核定预算金额（元）'),
            textField('basisNote', 'basis_note', '测算依据', false),
          ],
          indexes: [],
        };
        return buildDoc({
          sceneName: '预算编制与下达单',
          fields,
          sections: [
            ['base', '预算编制基本信息', ['planNo', 'planTitle', 'fiscalYear', 'periodStart', 'periodEnd', 'applicantId', 'departmentId', 'projectId', 'totalBudgetAmount', 'approvalStatus']],
            ['note', '附件与说明', ['attachments', 'remark']],
          ],
          details: [planItems],
          constraints: [
            {constraintId: 'c_bdgp_dates', kind: 'AFTER', fieldId: 'periodEnd', otherFieldId: 'periodStart', message: '预算结束日期必须晚于开始日期'},
            {constraintId: 'c_bdgp_items_min', kind: 'DETAIL_COUNT', detailId: 'planItems', minimum: '1', maximum: '40', message: '请至少填写一条预算科目明细'},
            {constraintId: 'c_bdgp_item_amt', kind: 'DETAIL_RANGE', detailId: 'planItems', detailFieldId: 'planAmount', minimum: '0.01', maximum: '9999999999', message: '单行预算金额必须大于 0'},
            relationStatusConstraint('c_bdgp_subj_active', 'rel_bdgp_item_subj', 'subjectStatus', ['ACTIVE'], '明细中所选预算科目已停用', 'planItems'),
          ],
          relations: [
            mkRelation('rel_bdgp_proj', 'projectId', t.fin_projects, {
              labelFieldId: 'projectName',
              searchFieldIds: ['projectCode', 'projectName'],
              displayFieldIds: ['projectCode', 'projectStatus'],
            }),
            mkRelation('rel_bdgp_item_subj', 'subjectId', t.fin_budget_subjects, {
              sourceDetailId: 'planItems',
              labelFieldId: 'subjectName',
              searchFieldIds: ['subjectCode', 'subjectName'],
              displayFieldIds: ['subjectCode', 'subjectCategory', 'defaultControlMode'],
              candidateFilter: eqCond('subjectStatus', 'ACTIVE'),
            }),
          ],
          listFieldOrder: ['planNo', 'planTitle', 'fiscalYear', 'departmentId', 'totalBudgetAmount', 'approvalStatus'],
        });
      },
    },

    // 5. 预算追加与跨科目调剂单
    {
      code: 'fin_budget_transfers',
      name: '预算追加与调剂单',
      enName: 'Budget Increases & Transfers',
      directory: 'budget',
      sort: 3,
      description: '支持单个预算台账追加/调减及跨科目/跨部门双向预算调剂；提交即预占调出方额度，审批通过后原子双向回写，驳回/撤回自动释放预占。',
      hasWorkflow: true,
      workflowKey: 'fin_budget_transfer_approval',
      workflowName: '预算追加与调剂审批流程',
      buildDocument: (t) => {
        const fields = [
          serialField('transferNo', 'transfer_no', '调剂单号', 'BDGT-{date:yyyyMM}{seq:4}'),
          strField('transferTitle', 'transfer_title', '调剂事由', {length: 140}),
          ...applicantFields(),
          refField('accountingPeriodId', 'accounting_period_id', '所属会计期间', true),
          choiceField('adjustType', 'adjust_type', '调整类型', [
            ['INCREASE', '追加预算（仅调入台账增加）'],
            ['DECREASE', '削减预算（仅调出台账减少）'],
            ['TRANSFER', '跨科目/跨部门调剂（一减一增）'],
          ], {defaultValue: val('STRING', 'TRANSFER')}),
          refField('sourceLedgerId', 'source_ledger_id', '调出预算台账（削减/调剂时填）', false),
          transientField('sourceAvailableBudget', '调出方当前可用余额（元）', 'DECIMAL'),
          refField('targetLedgerId', 'target_ledger_id', '调入预算台账（追加/调剂时填）', false),
          transientField('targetAvailableBudget', '调入方当前可用余额（元）', 'DECIMAL'),
          decField('adjustAmount', 'adjust_amount', '本次调整/调剂金额（元）'),
          approvalStatusField(),
          attachmentField('attachments', 'attachments', '调剂测算依据附件'),
          textField('reason', 'reason', '调整原因说明', true),
        ];
        return buildDoc({
          sceneName: '预算追加与调剂单',
          fields,
          sections: [
            ['base', '申请信息与期间', ['transferNo', 'transferTitle', 'applicantId', 'departmentId', 'accountingPeriodId', 'adjustType', 'adjustAmount', 'approvalStatus']],
            ['ledgers', '调出/调入预算台账', ['sourceLedgerId', 'sourceAvailableBudget', 'targetLedgerId', 'targetAvailableBudget']],
            ['reason', '原因与附件', ['reason', 'attachments']],
          ],
          constraints: [
            {constraintId: 'c_bdgt_amt_pos', kind: 'RANGE', fieldId: 'adjustAmount', minimum: '0.01', maximum: '9999999999', message: '调整金额必须大于 0'},
            periodOpenConstraint('c_bdgt_period_open', 'rel_bdgt_period'),
            relationStatusConstraint('c_bdgt_src_active', 'rel_bdgt_src', 'ledgerStatus', ['ACTIVE'], '调出预算台账必须处于执行中状态'),
            relationStatusConstraint('c_bdgt_tgt_active', 'rel_bdgt_tgt', 'ledgerStatus', ['ACTIVE'], '调入预算台账必须处于执行中状态'),
            relationLimitConstraint('c_bdgt_src_limit', {
              fieldId: 'adjustAmount',
              relationId: 'rel_bdgt_src',
              targetFieldId: 'availableBudget',
              operator: 'LE',
              message: '调出/削减金额不能超过调出预算台账当前可用余额',
              condition: {
                operator: 'IN',
                fieldId: 'adjustType',
                values: [val('STRING', 'TRANSFER'), val('STRING', 'DECREASE')],
                children: [],
              },
            }),
            {
              constraintId: 'c_bdgt_diff_ledgers',
              kind: 'COMPARE',
              fieldId: 'sourceLedgerId',
              otherFieldId: 'targetLedgerId',
              operator: 'NE',
              message: '预算调剂的调出方与调入方不能为同一预算台账',
            },
          ],
          relations: [
            mkRelation('rel_bdgt_period', 'accountingPeriodId', t.fin_accounting_periods, {
              labelFieldId: 'periodName',
              searchFieldIds: ['periodCode', 'periodName'],
              displayFieldIds: ['periodCode', 'periodStatus'],
              candidateFilter: eqCond('periodStatus', 'OPEN'),
            }),
            mkRelation('rel_bdgt_src', 'sourceLedgerId', t.fin_budget_ledgers, {
              labelFieldId: 'ledgerName',
              searchFieldIds: ['ledgerNo', 'ledgerName'],
              displayFieldIds: ['ledgerNo', 'effectiveBudget', 'availableBudget', 'ledgerStatus'],
              candidateFilter: eqCond('ledgerStatus', 'ACTIVE'),
              mappings: [
                {mappingId: 'map_bdgt_src_avail', targetFieldId: 'availableBudget', destinationFieldId: 'sourceAvailableBudget', mode: 'LIVE', conversion: 'IDENTITY', nullPolicy: 'CLEAR'},
              ],
            }),
            mkRelation('rel_bdgt_tgt', 'targetLedgerId', t.fin_budget_ledgers, {
              labelFieldId: 'ledgerName',
              searchFieldIds: ['ledgerNo', 'ledgerName'],
              displayFieldIds: ['ledgerNo', 'effectiveBudget', 'availableBudget', 'ledgerStatus'],
              candidateFilter: eqCond('ledgerStatus', 'ACTIVE'),
              mappings: [
                {mappingId: 'map_bdgt_tgt_avail', targetFieldId: 'availableBudget', destinationFieldId: 'targetAvailableBudget', mode: 'LIVE', conversion: 'IDENTITY', nullPolicy: 'CLEAR'},
              ],
            }),
          ],
          listFieldOrder: ['transferNo', 'transferTitle', 'adjustType', 'sourceLedgerId', 'targetLedgerId', 'adjustAmount', 'approvalStatus'],
        });
      },
    },

    // 6. 事前费用申请单
    {
      code: 'fin_expense_preapprovals',
      name: '事前费用申请单',
      enName: 'Expense Pre-Approvals',
      directory: 'budget',
      sort: 4,
      description: '大额差旅、业务招待、市场活动等事前申请；提交即预占预算台账，驳回/撤回即时释放，审批通过后锁定核准额度供后续报销核销。',
      hasWorkflow: true,
      workflowKey: 'fin_expense_preapproval_flow',
      workflowName: '事前费用审批流程',
      buildDocument: (t) => {
        const fields = [
          serialField('preapprovalNo', 'preapproval_no', '事前申请单号', 'PREA-{date:yyyyMM}{seq:4}'),
          strField('subject', 'subject', '申请事由', {length: 140}),
          ...applicantFields(),
          refField('accountingPeriodId', 'accounting_period_id', '所属会计期间', true),
          refField('projectId', 'project_id', '归属项目（可选）', false),
          refField('budgetLedgerId', 'budget_ledger_id', '占用预算台账', true),
          strField('budgetControlMode', 'budget_control_mode', '预算管控模式快照', {
            length: 24,
            submitRequired: false,
            writePolicy: null,
          }),
          transientField('budgetAvailableSnapshot', '台账当前可用余额（元）', 'DECIMAL'),
          decField('estimatedAmount', 'estimated_amount', '申请核准预算金额（元）'),
          decField('consumedAmount', 'consumed_amount', '报销已核销金额（元）', {
            submitRequired: false,
            writePolicy: null,
            defaultValue: val('DECIMAL', '0.00'),
          }),
          computedDecField(
            'remainingQuota',
            'remaining_quota',
            '剩余可核销额度（元）',
            'COALESCE([estimatedAmount],0)-COALESCE([consumedAmount],0)',
          ),
          dateField('expectedSpendDate', 'expected_spend_date', '预计发生日期'),
          approvalStatusField(),
          attachmentField('attachments', 'attachments', '事前方案与报价附件'),
          textField('businessReason', 'business_reason', '业务必要性与费用测算说明', true),
        ];
        return buildDoc({
          sceneName: '事前费用申请单',
          fields,
          sections: [
            ['base', '事前申请与预算归属', ['preapprovalNo', 'subject', 'applicantId', 'departmentId', 'accountingPeriodId', 'projectId', 'budgetLedgerId', 'budgetControlMode', 'budgetAvailableSnapshot']],
            ['quota', '核准额度与核销进度', ['estimatedAmount', 'consumedAmount', 'remainingQuota', 'expectedSpendDate', 'approvalStatus']],
            ['detail', '业务说明与附件', ['businessReason', 'attachments']],
          ],
          constraints: [
            {constraintId: 'c_prea_amt_pos', kind: 'RANGE', fieldId: 'estimatedAmount', minimum: '0.01', maximum: '9999999999', message: '申请金额必须大于 0'},
            {constraintId: 'c_prea_consumed_nonneg', kind: 'RANGE', fieldId: 'consumedAmount', minimum: '0', maximum: '9999999999', message: '已核销金额不能为负数'},
            {constraintId: 'c_prea_consumed_le_est', kind: 'COMPARE', fieldId: 'consumedAmount', otherFieldId: 'estimatedAmount', operator: 'LE', message: '已核销金额不能超过事前核准额度'},
            periodOpenConstraint('c_prea_period_open', 'rel_prea_period'),
            relationStatusConstraint('c_prea_bdg_active', 'rel_prea_bdg', 'ledgerStatus', ['ACTIVE'], '所选预算台账已冻结或关闭，无法发起事前申请'),
            relationLimitConstraint('c_prea_bdg_hard_limit', {
              fieldId: 'estimatedAmount',
              relationId: 'rel_prea_bdg',
              targetFieldId: 'availableBudget',
              operator: 'LE',
              message: '事前费用申请金额超过刚性控制预算台账当前可用余额',
              condition: eqCond('budgetControlMode', 'HARD'),
            }),
          ],
          relations: [
            mkRelation('rel_prea_period', 'accountingPeriodId', t.fin_accounting_periods, {
              labelFieldId: 'periodName',
              searchFieldIds: ['periodCode', 'periodName'],
              displayFieldIds: ['periodCode', 'periodStatus'],
              candidateFilter: eqCond('periodStatus', 'OPEN'),
            }),
            mkRelation('rel_prea_proj', 'projectId', t.fin_projects, {
              labelFieldId: 'projectName',
              searchFieldIds: ['projectCode', 'projectName'],
              displayFieldIds: ['projectCode', 'projectStatus'],
            }),
            mkRelation('rel_prea_bdg', 'budgetLedgerId', t.fin_budget_ledgers, {
              labelFieldId: 'ledgerName',
              searchFieldIds: ['ledgerNo', 'ledgerName'],
              displayFieldIds: ['ledgerNo', 'controlMode', 'availableBudget', 'ledgerStatus'],
              candidateFilter: eqCond('ledgerStatus', 'ACTIVE'),
              mappings: [
                {mappingId: 'map_prea_bdg_mode', targetFieldId: 'controlMode', destinationFieldId: 'budgetControlMode', mode: 'SERVER_SNAPSHOT', conversion: 'IDENTITY', nullPolicy: 'CLEAR'},
                {mappingId: 'map_prea_bdg_avail', targetFieldId: 'availableBudget', destinationFieldId: 'budgetAvailableSnapshot', mode: 'LIVE', conversion: 'IDENTITY', nullPolicy: 'CLEAR'},
              ],
            }),
          ],
          listFieldOrder: ['preapprovalNo', 'subject', 'budgetLedgerId', 'estimatedAmount', 'consumedAmount', 'remainingQuota', 'approvalStatus'],
        });
      },
    },

    // 7. 员工还款单
    {
      code: 'fin_loan_repayments',
      name: '员工还款单',
      enName: 'Employee Loan Repayments',
      directory: 'expenses',
      sort: 3,
      description: '员工退回未核销备用金/借款；审批通过后自动冲减借款待核销余额（清零自动结清）、增加对公账户余额并生成银行回款流水。',
      hasWorkflow: true,
      workflowKey: 'fin_loan_repayment_approval',
      workflowName: '员工还款核销审批流程',
      buildDocument: (t) => {
        const fields = [
          serialField('repaymentNo', 'repayment_no', '还款单号', 'RPY-{date:yyyyMM}{seq:4}'),
          ...applicantFields(),
          refField('accountingPeriodId', 'accounting_period_id', '所属会计期间', true),
          refField('loanId', 'loan_id', '归还关联借款单', true),
          transientField('loanUnsettledBalance', '借款当前待核销余额（元）', 'DECIMAL'),
          refField('bankAccountId', 'bank_account_id', '收款对公账户', true),
          transientField('bankCurrentBalance', '收款账户当前余额（元）', 'DECIMAL'),
          decField('repaymentAmount', 'repayment_amount', '本次还款金额（元）'),
          dateField('repaymentDate', 'repayment_date', '实际打款日期'),
          strField('payerName', 'payer_name', '还款人户名', {length: 80}),
          strField('bankReceiptRef', 'bank_receipt_ref', '银行回单流水号', {length: 80, submitRequired: false}),
          approvalStatusField(),
          attachmentField('attachments', 'attachments', '银行转账回单附件'),
          textField('remark', 'remark', '还款说明', false),
        ];
        return buildDoc({
          sceneName: '员工还款单',
          fields,
          sections: [
            ['base', '还款基础信息与关联借款', ['repaymentNo', 'applicantId', 'departmentId', 'accountingPeriodId', 'loanId', 'loanUnsettledBalance']],
            ['bank', '收款账户与还款金额', ['bankAccountId', 'bankCurrentBalance', 'repaymentAmount', 'repaymentDate', 'payerName', 'bankReceiptRef', 'approvalStatus']],
            ['extra', '凭证与说明', ['attachments', 'remark']],
          ],
          constraints: [
            {constraintId: 'c_rpy_amt_pos', kind: 'RANGE', fieldId: 'repaymentAmount', minimum: '0.01', maximum: '9999999999', message: '还款金额必须大于 0'},
            periodOpenConstraint('c_rpy_period_open', 'rel_rpy_period'),
            relationStatusConstraint('c_rpy_loan_disbursed', 'rel_rpy_loan', 'loanStatus', ['DISBURSED'], '仅允许对已放款待核销的借款单发起还款'),
            relationStatusConstraint('c_rpy_acct_active', 'rel_rpy_acct', 'accountStatus', ['ACTIVE'], '所选对公账户非正常启用状态'),
            relationLimitConstraint('c_rpy_le_loan_unsettled', {
              fieldId: 'repaymentAmount',
              relationId: 'rel_rpy_loan',
              targetFieldId: 'unsettledBalance',
              operator: 'LE',
              message: '本次还款金额不能超过借款单待核销余额',
            }),
          ],
          relations: [
            mkRelation('rel_rpy_period', 'accountingPeriodId', t.fin_accounting_periods, {
              labelFieldId: 'periodName',
              searchFieldIds: ['periodCode', 'periodName'],
              displayFieldIds: ['periodCode', 'periodStatus'],
              candidateFilter: eqCond('periodStatus', 'OPEN'),
            }),
            mkRelation('rel_rpy_loan', 'loanId', t.fin_loan_requests, {
              labelFieldId: 'loanSubject',
              searchFieldIds: ['loanNo', 'loanSubject'],
              displayFieldIds: ['loanNo', 'loanAmount', 'unsettledBalance', 'loanStatus'],
              candidateFilter: eqCond('loanStatus', 'DISBURSED'),
              mappings: [
                {mappingId: 'map_rpy_loan_bal', targetFieldId: 'unsettledBalance', destinationFieldId: 'loanUnsettledBalance', mode: 'LIVE', conversion: 'IDENTITY', nullPolicy: 'CLEAR'},
              ],
            }),
            mkRelation('rel_rpy_acct', 'bankAccountId', t.fin_bank_accounts, {
              labelFieldId: 'accountName',
              searchFieldIds: ['accountCode', 'accountName', 'bankName'],
              displayFieldIds: ['bankName', 'currentBalance', 'accountStatus'],
              candidateFilter: eqCond('accountStatus', 'ACTIVE'),
              mappings: [
                {mappingId: 'map_rpy_acct_bal', targetFieldId: 'currentBalance', destinationFieldId: 'bankCurrentBalance', mode: 'LIVE', conversion: 'IDENTITY', nullPolicy: 'CLEAR'},
              ],
            }),
          ],
          listFieldOrder: ['repaymentNo', 'loanId', 'bankAccountId', 'repaymentAmount', 'repaymentDate', 'approvalStatus'],
        });
      },
    },

    // 8. 内部资金调拨单
    {
      code: 'fin_fund_transfers',
      name: '内部资金调拨单',
      enName: 'Internal Fund Transfers',
      directory: 'expenses',
      sort: 6,
      description: '公司内部对公账户间资金划转；审批通过后原子扣减转出账户并增加转入账户（失败自动回滚补偿），同时自动生成一出一入两条银行流水。',
      hasWorkflow: true,
      workflowKey: 'fin_fund_transfer_approval',
      workflowName: '内部资金调拨审批流程',
      buildDocument: (t) => {
        const fields = [
          serialField('transferNo', 'transfer_no', '资金调拨单号', 'FTR-{date:yyyyMM}{seq:4}'),
          strField('transferPurpose', 'transfer_purpose', '调拨用途说明', {length: 140}),
          ...applicantFields(),
          refField('accountingPeriodId', 'accounting_period_id', '所属会计期间', true),
          refField('fromAccountId', 'from_account_id', '转出对公账户', true),
          transientField('fromAccountBalance', '转出账户当前可用余额（元）', 'DECIMAL'),
          refField('toAccountId', 'to_account_id', '转入对公账户', true),
          transientField('toAccountBalance', '转入账户当前可用余额（元）', 'DECIMAL'),
          decField('transferAmount', 'transfer_amount', '本次调拨金额（元）'),
          dateField('transferDate', 'transfer_date', '计划调拨日期'),
          approvalStatusField(),
          attachmentField('attachments', 'attachments', '资金调拨审批附件'),
          textField('remark', 'remark', '备注说明', false),
        ];
        return buildDoc({
          sceneName: '内部资金调拨单',
          fields,
          sections: [
            ['base', '调拨单基础信息', ['transferNo', 'transferPurpose', 'applicantId', 'departmentId', 'accountingPeriodId', 'transferDate', 'transferAmount', 'approvalStatus']],
            ['accounts', '转出与转入账户', ['fromAccountId', 'fromAccountBalance', 'toAccountId', 'toAccountBalance']],
            ['extra', '附件与备注', ['attachments', 'remark']],
          ],
          constraints: [
            {constraintId: 'c_ftr_amt_pos', kind: 'RANGE', fieldId: 'transferAmount', minimum: '0.01', maximum: '9999999999', message: '调拨金额必须大于 0'},
            {constraintId: 'c_ftr_diff_acct', kind: 'COMPARE', fieldId: 'fromAccountId', otherFieldId: 'toAccountId', operator: 'NE', message: '转出账户与转入账户不能相同'},
            periodOpenConstraint('c_ftr_period_open', 'rel_ftr_period'),
            relationStatusConstraint('c_ftr_from_active', 'rel_ftr_from', 'accountStatus', ['ACTIVE'], '转出对公账户非启用状态'),
            relationStatusConstraint('c_ftr_to_active', 'rel_ftr_to', 'accountStatus', ['ACTIVE'], '转入对公账户非启用状态'),
            relationLimitConstraint('c_ftr_le_from_bal', {
              fieldId: 'transferAmount',
              relationId: 'rel_ftr_from',
              targetFieldId: 'currentBalance',
              operator: 'LE',
              message: '调拨金额不能超过转出账户当前可用余额',
            }),
          ],
          relations: [
            mkRelation('rel_ftr_period', 'accountingPeriodId', t.fin_accounting_periods, {
              labelFieldId: 'periodName',
              searchFieldIds: ['periodCode', 'periodName'],
              displayFieldIds: ['periodCode', 'periodStatus'],
              candidateFilter: eqCond('periodStatus', 'OPEN'),
            }),
            mkRelation('rel_ftr_from', 'fromAccountId', t.fin_bank_accounts, {
              labelFieldId: 'accountName',
              searchFieldIds: ['accountCode', 'accountName', 'bankName'],
              displayFieldIds: ['bankName', 'currentBalance', 'accountStatus'],
              candidateFilter: eqCond('accountStatus', 'ACTIVE'),
              mappings: [
                {mappingId: 'map_ftr_from_bal', targetFieldId: 'currentBalance', destinationFieldId: 'fromAccountBalance', mode: 'LIVE', conversion: 'IDENTITY', nullPolicy: 'CLEAR'},
              ],
            }),
            mkRelation('rel_ftr_to', 'toAccountId', t.fin_bank_accounts, {
              labelFieldId: 'accountName',
              searchFieldIds: ['accountCode', 'accountName', 'bankName'],
              displayFieldIds: ['bankName', 'currentBalance', 'accountStatus'],
              candidateFilter: eqCond('accountStatus', 'ACTIVE'),
              mappings: [
                {mappingId: 'map_ftr_to_bal', targetFieldId: 'currentBalance', destinationFieldId: 'toAccountBalance', mode: 'LIVE', conversion: 'IDENTITY', nullPolicy: 'CLEAR'},
              ],
            }),
          ],
          listFieldOrder: ['transferNo', 'transferPurpose', 'fromAccountId', 'toAccountId', 'transferAmount', 'transferDate', 'approvalStatus'],
        });
      },
    },

    // 9. 供应商月度对账单
    {
      code: 'fin_supplier_statements',
      name: '供应商月度对账单',
      enName: 'Supplier Statements',
      directory: 'p2p',
      sort: 6,
      description: '按月汇总供应商送货验收明细并与供应商确认对账金额；审批通过后自动生成应付账单，进入对公付款闭环。',
      hasWorkflow: true,
      workflowKey: 'fin_supplier_statement_approval',
      workflowName: '供应商月度对账审批流程',
      buildDocument: (t) => {
        const fields = [
          serialField('statementNo', 'statement_no', '对账单号', 'SST-{date:yyyyMM}{seq:4}'),
          strField('statementTitle', 'statement_title', '对账单标题', {length: 140}),
          ...applicantFields(),
          refField('accountingPeriodId', 'accounting_period_id', '对账会计期间', true),
          refField('supplierId', 'supplier_id', '对账供应商', true),
          refField('contractId', 'contract_id', '关联采购合同（可选）', false),
          refField('projectId', 'project_id', '归属项目（可选）', false),
          dateField('dueDate', 'due_date', '约定付款到期日'),
          computedDecField('statementTotal', 'statement_total', '对账确认总额（元）', 'SUM([statementItems.lineAmount])'),
          approvalStatusField(),
          attachmentField('attachments', 'attachments', '双方盖章对账确认函'),
          textField('remark', 'remark', '对账差异与说明', false),
        ];
        const statementItems = {
          detailId: 'statementItems',
          storageCode: 'statement_items',
          label: '对账业务明细',
          fields: [
            strField('docRefNo', 'doc_ref_no', '送货/验收单号', {length: 64}),
            dateField('deliveryDate', 'delivery_date', '验收日期'),
            strField('itemSummary', 'item_summary', '货品或服务内容', {length: 160}),
            decField('lineAmount', 'line_amount', '确认含税金额（元）'),
          ],
          indexes: [],
        };
        return buildDoc({
          sceneName: '供应商月度对账单',
          fields,
          sections: [
            ['base', '对账主体与期间', ['statementNo', 'statementTitle', 'applicantId', 'departmentId', 'accountingPeriodId', 'supplierId', 'contractId', 'projectId', 'dueDate', 'statementTotal', 'approvalStatus']],
            ['extra', '附件与备注', ['attachments', 'remark']],
          ],
          details: [statementItems],
          constraints: [
            periodOpenConstraint('c_sst_period_open', 'rel_sst_period'),
            {constraintId: 'c_sst_items_min', kind: 'DETAIL_COUNT', detailId: 'statementItems', minimum: '1', maximum: '40', message: '请至少填写一条对账明细'},
            {constraintId: 'c_sst_item_amt', kind: 'DETAIL_RANGE', detailId: 'statementItems', detailFieldId: 'lineAmount', minimum: '0.01', maximum: '9999999999', message: '对账明细金额必须大于 0'},
          ],
          relations: [
            mkRelation('rel_sst_period', 'accountingPeriodId', t.fin_accounting_periods, {
              labelFieldId: 'periodName',
              searchFieldIds: ['periodCode', 'periodName'],
              displayFieldIds: ['periodCode', 'periodStatus'],
              candidateFilter: eqCond('periodStatus', 'OPEN'),
            }),
            mkRelation('rel_sst_sup', 'supplierId', t.fin_suppliers, {
              labelFieldId: 'supplierName',
              searchFieldIds: ['supplierCode', 'supplierName'],
              displayFieldIds: ['supplierCode', 'category', 'cooperationStatus'],
            }),
            mkRelation('rel_sst_ctr', 'contractId', t.fin_purchase_contracts, {
              labelFieldId: 'contractName',
              searchFieldIds: ['contractNo', 'contractName'],
              displayFieldIds: ['contractNo', 'contractAmount', 'unpaidAmount'],
            }),
            mkRelation('rel_sst_proj', 'projectId', t.fin_projects, {
              labelFieldId: 'projectName',
              searchFieldIds: ['projectCode', 'projectName'],
              displayFieldIds: ['projectCode', 'projectStatus'],
            }),
          ],
          listFieldOrder: ['statementNo', 'statementTitle', 'supplierId', 'accountingPeriodId', 'statementTotal', 'dueDate', 'approvalStatus'],
        });
      },
    },

    // 10. 固定资产卡片台账
    {
      code: 'fin_fixed_assets',
      name: '固定资产卡片台账',
      enName: 'Fixed Asset Register',
      directory: 'gl_tax',
      sort: 2,
      description: '管理企业固定资产原值、残值率、折旧年限、月折旧额、累计折旧、账面净值及在用/闲置/报废状态。',
      hasWorkflow: false,
      buildDocument: () => {
        const fields = [
          serialField('assetCode', 'asset_code', '资产卡片编号', 'FA-{date:yyyyMM}{seq:4}'),
          strField('assetName', 'asset_name', '资产名称', {length: 140}),
          choiceField('assetCategory', 'asset_category', '资产类别', [
            ['SERVER_IT', '服务器与IT设备'],
            ['OFFICE_EQUIP', '办公与电子设备'],
            ['VEHICLE', '运输车辆'],
            ['MACHINERY', '专业仪器设备'],
            ['DECORATION', '房屋装修与设施'],
          ]),
          strField('departmentId', 'department_id', '使用部门', {length: 64, dynamicDefault: 'CURRENT_DEPT'}),
          strField('keeperId', 'keeper_id', '保管责任人', {length: 64, dynamicDefault: 'CURRENT_USER'}),
          dateField('purchaseDate', 'purchase_date', '购置入账日期'),
          decField('originalValue', 'original_value', '资产原值（元）'),
          decField('residualRate', 'residual_rate', '预计净残值率（%）', {defaultValue: val('DECIMAL', '5.00')}),
          intField('usefulLifeMonths', 'useful_life_months', '折旧年限（月）', {defaultValue: val('INTEGER', '36')}),
          computedDecField('residualValue', 'residual_value', '预计净残值（元）', 'ROUND([originalValue]*COALESCE([residualRate],0)/100,2)'),
          computedDecField(
            'monthlyDepreciation',
            'monthly_depreciation',
            '标准月折旧额（元）',
            'IF([usefulLifeMonths]>0,ROUND(([originalValue]-ROUND([originalValue]*COALESCE([residualRate],0)/100,2))/[usefulLifeMonths],2),0)',
          ),
          decField('accumulatedDepreciation', 'accumulated_depreciation', '累计已提折旧（元）', {
            submitRequired: false,
            writePolicy: null,
            defaultValue: val('DECIMAL', '0.00'),
          }),
          computedDecField(
            'netBookValue',
            'net_book_value',
            '账面净值（元）',
            '[originalValue]-COALESCE([accumulatedDepreciation],0)',
          ),
          choiceField('assetStatus', 'asset_status', '资产状态', [
            ['IN_USE', '在用计提'],
            ['IDLE', '闲置封存'],
            ['SCRAPPED', '已处置报废'],
          ], {defaultValue: val('STRING', 'IN_USE'), writePolicy: null}),
          textField('remark', 'remark', '资产规格与存放地点', false),
        ];
        return buildDoc({
          sceneName: '固定资产卡片台账',
          fields,
          sections: [
            ['base', '资产基础信息', ['assetCode', 'assetName', 'assetCategory', 'departmentId', 'keeperId', 'purchaseDate', 'assetStatus']],
            ['depreciation', '价值与折旧参数', ['originalValue', 'residualRate', 'usefulLifeMonths', 'residualValue', 'monthlyDepreciation', 'accumulatedDepreciation', 'netBookValue']],
            ['extra', '备注', ['remark']],
          ],
          constraints: [
            {constraintId: 'c_fa_orig_pos', kind: 'RANGE', fieldId: 'originalValue', minimum: '1', maximum: '9999999999', message: '资产原值必须大于 0'},
            {constraintId: 'c_fa_res_rate', kind: 'RANGE', fieldId: 'residualRate', minimum: '0', maximum: '50', message: '预计净残值率须在 0% 至 50% 之间'},
            {constraintId: 'c_fa_months', kind: 'RANGE', fieldId: 'usefulLifeMonths', minimum: '1', maximum: '600', message: '折旧年限须在 1 至 600 个月之间'},
            {constraintId: 'c_fa_accum_nonneg', kind: 'RANGE', fieldId: 'accumulatedDepreciation', minimum: '0', maximum: '9999999999', message: '累计折旧不能为负数'},
            {constraintId: 'c_fa_accum_le_orig', kind: 'COMPARE', fieldId: 'accumulatedDepreciation', otherFieldId: 'originalValue', operator: 'LE', message: '累计折旧不能超过资产原值'},
          ],
          listFieldOrder: ['assetCode', 'assetName', 'assetCategory', 'originalValue', 'monthlyDepreciation', 'accumulatedDepreciation', 'netBookValue', 'assetStatus'],
        });
      },
    },

    // 11. 财务记账凭证 (must precede asset_depreciations & tax_filings so they can auto-create vouchers!)
    {
      code: 'fin_gl_vouchers',
      name: '财务记账凭证',
      enName: 'General Ledger Vouchers',
      directory: 'gl_tax',
      sort: 1,
      description: '标准借贷记账凭证；强校验会计期间未锁期且借贷合计严格相等（借方总额=贷方总额>0），复核通过后自动过账。',
      hasWorkflow: true,
      workflowKey: 'fin_gl_voucher_approval',
      workflowName: '记账凭证复核过账流程',
      buildDocument: (t) => {
        const fields = [
          serialField('voucherNo', 'voucher_no', '凭证字号', 'VCH-{date:yyyyMM}{seq:4}'),
          choiceField('voucherWord', 'voucher_word', '凭证字', [
            ['JI', '记'],
            ['SHOU', '收'],
            ['FU', '付'],
            ['ZHUAN', '转'],
          ], {defaultValue: val('STRING', 'JI')}),
          dateField('voucherDate', 'voucher_date', '凭证日期'),
          refField('accountingPeriodId', 'accounting_period_id', '所属会计期间', true),
          strField('preparerId', 'preparer_id', '制单人', {length: 64, dynamicDefault: 'CURRENT_USER'}),
          strField('voucherSummary', 'voucher_summary', '凭证摘要', {length: 160}),
          strField('sourceBizNo', 'source_biz_no', '来源业务单号', {length: 64, submitRequired: false}),
          computedDecField('totalDebit', 'total_debit', '借方金额合计（元）', 'SUM([entries.debitAmount])'),
          computedDecField('totalCredit', 'total_credit', '贷方金额合计（元）', 'SUM([entries.creditAmount])'),
          choiceField('voucherStatus', 'voucher_status', '凭证状态', [
            ['DRAFT', '待复核'],
            ['POSTED', '已过账'],
            ['REJECTED', '已退回'],
          ], {defaultValue: val('STRING', 'DRAFT'), submitRequired: false, writePolicy: null}),
          approvalStatusField(),
          attachmentField('attachments', 'attachments', '原始凭证附件'),
          textField('remark', 'remark', '备注说明', false),
        ];
        const entries = {
          detailId: 'entries',
          storageCode: 'entries',
          label: '会计分录明细（借贷必相等）',
          fields: [
            strField('accountCode', 'account_code', '会计科目编码', {length: 32}),
            strField('accountName', 'account_name', '会计科目名称', {length: 100}),
            strField('entrySummary', 'entry_summary', '分录摘要', {length: 160}),
            decField('debitAmount', 'debit_amount', '借方金额（元）', {defaultValue: val('DECIMAL', '0.00')}),
            decField('creditAmount', 'credit_amount', '贷方金额（元）', {defaultValue: val('DECIMAL', '0.00')}),
          ],
          indexes: [],
        };
        return buildDoc({
          sceneName: '财务记账凭证',
          fields,
          sections: [
            ['header', '凭证头信息与借贷平衡校验', ['voucherNo', 'voucherWord', 'voucherDate', 'accountingPeriodId', 'preparerId', 'voucherSummary', 'sourceBizNo', 'totalDebit', 'totalCredit', 'voucherStatus', 'approvalStatus']],
            ['extra', '附件与备注', ['attachments', 'remark']],
          ],
          details: [entries],
          constraints: [
            periodOpenConstraint('c_vch_period_open', 'rel_vch_period'),
            {constraintId: 'c_vch_entries_min', kind: 'DETAIL_COUNT', detailId: 'entries', minimum: '2', maximum: '40', message: '记账凭证至少包含两条会计分录'},
            {constraintId: 'c_vch_debit_nonneg', kind: 'DETAIL_RANGE', detailId: 'entries', detailFieldId: 'debitAmount', minimum: '0', maximum: '9999999999', message: '借方金额不能为负数'},
            {constraintId: 'c_vch_credit_nonneg', kind: 'DETAIL_RANGE', detailId: 'entries', detailFieldId: 'creditAmount', minimum: '0', maximum: '9999999999', message: '贷方金额不能为负数'},
            {constraintId: 'c_vch_total_pos', kind: 'RANGE', fieldId: 'totalDebit', minimum: '0.01', maximum: '9999999999', message: '凭证借方合计必须大于 0'},
            {constraintId: 'c_vch_balanced', kind: 'COMPARE', fieldId: 'totalDebit', otherFieldId: 'totalCredit', operator: 'EQ', message: '记账凭证借贷不平衡：借方合计必须等于贷方合计'},
          ],
          relations: [
            mkRelation('rel_vch_period', 'accountingPeriodId', t.fin_accounting_periods, {
              labelFieldId: 'periodName',
              searchFieldIds: ['periodCode', 'periodName'],
              displayFieldIds: ['periodCode', 'periodStatus'],
              candidateFilter: eqCond('periodStatus', 'OPEN'),
            }),
          ],
          listFieldOrder: ['voucherNo', 'voucherWord', 'voucherDate', 'accountingPeriodId', 'voucherSummary', 'totalDebit', 'totalCredit', 'voucherStatus'],
        });
      },
    },

    // 12. 固定资产月度折旧单
    {
      code: 'fin_asset_depreciations',
      name: '固定资产月度折旧单',
      enName: 'Monthly Asset Depreciations',
      directory: 'gl_tax',
      sort: 3,
      description: '按月批量计提在用固定资产折旧（严禁对报废资产或超净值计提）；审批通过后批量累加资产累计折旧并自动生成折旧记账凭证草稿。',
      hasWorkflow: true,
      workflowKey: 'fin_asset_depreciation_approval',
      workflowName: '固定资产月度折旧审批流程',
      buildDocument: (t) => {
        const fields = [
          serialField('depreciationNo', 'depreciation_no', '折旧单号', 'DEP-{date:yyyyMM}{seq:4}'),
          strField('depreciationTitle', 'depreciation_title', '折旧计提摘要', {length: 140}),
          ...applicantFields(),
          refField('accountingPeriodId', 'accounting_period_id', '计提会计期间', true),
          dateField('depreciationDate', 'depreciation_date', '计提入账日期'),
          computedDecField('totalDepreciation', 'total_depreciation', '本期折旧总额（元）', 'SUM([depreciationItems.currentDepreciation])'),
          approvalStatusField(),
          textField('remark', 'remark', '折旧计提说明', false),
        ];
        const depreciationItems = {
          detailId: 'depreciationItems',
          storageCode: 'depreciation_items',
          label: '资产月度折旧明细',
          fields: [
            refField('assetId', 'asset_id', '计提固定资产', true),
            decField('currentDepreciation', 'current_depreciation', '本期计提折旧额（元）'),
            strField('expenseAccountCode', 'expense_account_code', '折旧费用科目编码', {length: 32, defaultValue: val('STRING', '6602')}),
            strField('note', 'note', '明细备注', {length: 140, submitRequired: false}),
          ],
          indexes: [],
        };
        return buildDoc({
          sceneName: '固定资产月度折旧单',
          fields,
          sections: [
            ['base', '折旧计提期间与汇总', ['depreciationNo', 'depreciationTitle', 'applicantId', 'departmentId', 'accountingPeriodId', 'depreciationDate', 'totalDepreciation', 'approvalStatus', 'remark']],
          ],
          details: [depreciationItems],
          constraints: [
            periodOpenConstraint('c_dep_period_open', 'rel_dep_period'),
            {constraintId: 'c_dep_items_min', kind: 'DETAIL_COUNT', detailId: 'depreciationItems', minimum: '1', maximum: '40', message: '请至少选择一项在用固定资产计提折旧'},
            {constraintId: 'c_dep_item_pos', kind: 'DETAIL_RANGE', detailId: 'depreciationItems', detailFieldId: 'currentDepreciation', minimum: '0.01', maximum: '9999999999', message: '单行折旧金额必须大于 0'},
            relationStatusConstraint('c_dep_asset_in_use', 'rel_dep_asset', 'assetStatus', ['IN_USE'], '仅允许对在用计提（IN_USE）状态的固定资产计提折旧', 'depreciationItems'),
            relationLimitConstraint('c_dep_le_nbv', {
              detailId: 'depreciationItems',
              detailFieldId: 'currentDepreciation',
              relationId: 'rel_dep_asset',
              targetFieldId: 'netBookValue',
              operator: 'LE',
              message: '本期折旧额累计不能超过固定资产当前账面净值',
            }),
          ],
          relations: [
            mkRelation('rel_dep_period', 'accountingPeriodId', t.fin_accounting_periods, {
              labelFieldId: 'periodName',
              searchFieldIds: ['periodCode', 'periodName'],
              displayFieldIds: ['periodCode', 'periodStatus'],
              candidateFilter: eqCond('periodStatus', 'OPEN'),
            }),
            mkRelation('rel_dep_asset', 'assetId', t.fin_fixed_assets, {
              sourceDetailId: 'depreciationItems',
              labelFieldId: 'assetName',
              searchFieldIds: ['assetCode', 'assetName'],
              displayFieldIds: ['assetCode', 'monthlyDepreciation', 'netBookValue', 'assetStatus'],
              candidateFilter: eqCond('assetStatus', 'IN_USE'),
            }),
          ],
          listFieldOrder: ['depreciationNo', 'depreciationTitle', 'accountingPeriodId', 'depreciationDate', 'totalDepreciation', 'approvalStatus'],
        });
      },
    },

    // 13. 税务申报与缴税台账
    {
      code: 'fin_tax_filings',
      name: '税务申报与缴税台账',
      enName: 'Tax Filings & Payments',
      directory: 'gl_tax',
      sort: 4,
      description: '增值税、企业所得税及附加税申报与缴款闭环；审批通过后自动扣减缴税对公账户余额、生成缴税支出银行流水及涉税记账凭证草稿。',
      hasWorkflow: true,
      workflowKey: 'fin_tax_filing_approval',
      workflowName: '税务申报与缴税审批流程',
      buildDocument: (t) => {
        const fields = [
          serialField('filingNo', 'filing_no', '申报缴税单号', 'TAX-{date:yyyyMM}{seq:4}'),
          strField('filingTitle', 'filing_title', '申报事项名称', {length: 140}),
          ...applicantFields(),
          refField('accountingPeriodId', 'accounting_period_id', '税款所属会计期间', true),
          choiceField('taxType', 'tax_type', '税种', [
            ['VAT', '增值税'],
            ['CIT', '企业所得税'],
            ['SURTAX', '城建及教育费附加'],
            ['IIT', '代扣代缴个人所得税'],
          ], {defaultValue: val('STRING', 'VAT')}),
          decField('taxableRevenue', 'taxable_revenue', '计税收入/基数（元）', {defaultValue: val('DECIMAL', '0.00')}),
          decField('outputTax', 'output_tax', '销项税额/应计税额（元）', {defaultValue: val('DECIMAL', '0.00')}),
          decField('inputTaxCredit', 'input_tax_credit', '认证进项抵扣税额（元）', {defaultValue: val('DECIMAL', '0.00')}),
          computedDecField('payableTax', 'payable_tax', '本期应纳税额（元）', 'MAX(0,COALESCE([outputTax],0)-COALESCE([inputTaxCredit],0))'),
          decField('paidTax', 'paid_tax', '本次实缴税额（元）'),
          refField('bankAccountId', 'bank_account_id', '缴税扣款对公账户', true),
          transientField('bankCurrentBalance', '扣款账户当前余额（元）', 'DECIMAL'),
          dateField('filingDate', 'filing_date', '申报缴款日期'),
          strField('taxAuthority', 'tax_authority', '主管税务机关', {length: 120, defaultValue: val('STRING', '国家税务总局北京市海淀区税务局')}),
          approvalStatusField(),
          attachmentField('attachments', 'attachments', '完税证明与申报表附件'),
          textField('remark', 'remark', '申报备注', false),
        ];
        return buildDoc({
          sceneName: '税务申报与缴税台账',
          fields,
          sections: [
            ['base', '税务申报基本信息', ['filingNo', 'filingTitle', 'applicantId', 'departmentId', 'accountingPeriodId', 'taxType', 'filingDate', 'taxAuthority', 'approvalStatus']],
            ['calc', '税额计算与扣款账户', ['taxableRevenue', 'outputTax', 'inputTaxCredit', 'payableTax', 'paidTax', 'bankAccountId', 'bankCurrentBalance']],
            ['extra', '完税凭证与备注', ['attachments', 'remark']],
          ],
          constraints: [
            periodOpenConstraint('c_tax_period_open', 'rel_tax_period'),
            relationStatusConstraint('c_tax_acct_active', 'rel_tax_acct', 'accountStatus', ['ACTIVE'], '缴税对公账户非启用状态'),
            {constraintId: 'c_tax_paid_pos', kind: 'RANGE', fieldId: 'paidTax', minimum: '0.01', maximum: '9999999999', message: '实缴税额必须大于 0'},
            relationLimitConstraint('c_tax_le_bank_bal', {
              fieldId: 'paidTax',
              relationId: 'rel_tax_acct',
              targetFieldId: 'currentBalance',
              operator: 'LE',
              message: '实缴税额不能超过扣款对公账户当前可用余额',
            }),
          ],
          relations: [
            mkRelation('rel_tax_period', 'accountingPeriodId', t.fin_accounting_periods, {
              labelFieldId: 'periodName',
              searchFieldIds: ['periodCode', 'periodName'],
              displayFieldIds: ['periodCode', 'periodStatus'],
              candidateFilter: eqCond('periodStatus', 'OPEN'),
            }),
            mkRelation('rel_tax_acct', 'bankAccountId', t.fin_bank_accounts, {
              labelFieldId: 'accountName',
              searchFieldIds: ['accountCode', 'accountName', 'bankName'],
              displayFieldIds: ['bankName', 'currentBalance', 'accountStatus'],
              candidateFilter: eqCond('accountStatus', 'ACTIVE'),
              mappings: [
                {mappingId: 'map_tax_acct_bal', targetFieldId: 'currentBalance', destinationFieldId: 'bankCurrentBalance', mode: 'LIVE', conversion: 'IDENTITY', nullPolicy: 'CLEAR'},
              ],
            }),
          ],
          listFieldOrder: ['filingNo', 'filingTitle', 'accountingPeriodId', 'taxType', 'payableTax', 'paidTax', 'filingDate', 'approvalStatus'],
        });
      },
    },
  ];
}

// ---------- Backward-compatible Upgrades for Existing Finance Forms ----------

function upsertField(doc, field) {
  const idx = doc.fields.findIndex((f) => f.fieldId === field.fieldId);
  if (idx >= 0) doc.fields[idx] = field;
  else doc.fields.push(field);
}

function upsertRelation(doc, rel) {
  doc.relations ??= [];
  const idx = doc.relations.findIndex((r) => r.relationId === rel.relationId);
  if (idx >= 0) doc.relations[idx] = rel;
  else doc.relations.push(rel);
}

function upsertConstraint(doc, cons) {
  doc.constraints ??= [];
  const idx = doc.constraints.findIndex((c) => c.constraintId === cons.constraintId);
  if (idx >= 0) doc.constraints[idx] = cons;
  else doc.constraints.push(cons);
}

function ensureComponentInFirstGroup(doc, field, override = {}) {
  const root = doc.scenes?.[0]?.root;
  if (!root) return;
  const exists = (node) =>
    node.fieldId === field.fieldId || (node.children || []).some(exists);
  if (exists(root)) return;
  const firstGroup = (root.children || []).find((c) => c.componentType === 'layout.group');
  const target = firstGroup || root;
  target.children ??= [];
  target.children.push(comp(field, override));
}

export function upgradeBankTransactionsDoc(existingDoc) {
  const doc = structuredClone(existingDoc);
  const bizType = doc.fields.find((f) => f.fieldId === 'bizType');
  if (bizType) {
    const extra = [
      {value: 'LOAN_REPAYMENT', label: '员工还款入账'},
      {value: 'FUND_TRANSFER', label: '内部资金调拨'},
      {value: 'TAX_PAYMENT', label: '税款缴纳支出'},
    ];
    for (const c of extra) {
      if (!bizType.choices.some((x) => x.value === c.value)) {
        bizType.choices.push(c);
      }
    }
  }
  return doc;
}

export function upgradePeriodClosingsDoc(existingDoc, targets) {
  const doc = structuredClone(existingDoc);
  const periodRef = refField('accountingPeriodId', 'accounting_period_id', '待结账会计期间', false);
  upsertField(doc, periodRef);
  ensureComponentInFirstGroup(doc, periodRef);
  upsertRelation(
    doc,
    mkRelation('rel_cls_period', 'accountingPeriodId', targets.fin_accounting_periods, {
      labelFieldId: 'periodName',
      searchFieldIds: ['periodCode', 'periodName'],
      displayFieldIds: ['periodCode', 'startDate', 'endDate', 'periodStatus'],
      candidateFilter: eqCond('periodStatus', 'OPEN'),
    }),
  );
  upsertConstraint(doc, periodOpenConstraint('c_cls_period_open', 'rel_cls_period'));
  return doc;
}

export function upgradeExpenseClaimsDoc(existingDoc, targets) {
  const doc = structuredClone(existingDoc);
  const periodRef = refField('accountingPeriodId', 'accounting_period_id', '所属会计期间', false);
  const preappRef = refField('preapprovalId', 'preapproval_id', '核销事前费用申请单（可选）', false);
  const preappRem = transientField('preapprovalRemainingQuota', '事前申请剩余可核销额度（元）', 'DECIMAL');
  upsertField(doc, periodRef);
  upsertField(doc, preappRef);
  upsertField(doc, preappRem);
  ensureComponentInFirstGroup(doc, periodRef);
  ensureComponentInFirstGroup(doc, preappRef);
  ensureComponentInFirstGroup(doc, preappRem);

  const items = doc.details.find((d) => d.detailId === 'expenseItems');
  if (!items) throw new Error('fin_expense_claims missing expenseItems detail');
  const detailBudgetRef = refField('budgetLedgerId', 'budget_ledger_id', '归属预算台账', false);
  const detailMode = strField('budgetControlMode', 'budget_control_mode', '预算管控模式', {
    length: 24,
    submitRequired: false,
    writePolicy: null,
  });
  for (const df of [detailBudgetRef, detailMode]) {
    const idx = items.fields.findIndex((f) => f.fieldId === df.fieldId);
    if (idx >= 0) items.fields[idx] = df;
    else items.fields.push(df);
  }

  upsertRelation(
    doc,
    mkRelation('rel_exp_period', 'accountingPeriodId', targets.fin_accounting_periods, {
      labelFieldId: 'periodName',
      searchFieldIds: ['periodCode', 'periodName'],
      displayFieldIds: ['periodCode', 'periodStatus'],
      candidateFilter: eqCond('periodStatus', 'OPEN'),
    }),
  );
  upsertRelation(
    doc,
    mkRelation('rel_exp_preapp', 'preapprovalId', targets.fin_expense_preapprovals, {
      labelFieldId: 'subject',
      searchFieldIds: ['preapprovalNo', 'subject'],
      displayFieldIds: ['preapprovalNo', 'estimatedAmount', 'remainingQuota', 'approvalStatus'],
      candidateFilter: eqCond('approvalStatus', 'APPROVED'),
      mappings: [
        {mappingId: 'map_exp_preapp_rem', targetFieldId: 'remainingQuota', destinationFieldId: 'preapprovalRemainingQuota', mode: 'LIVE', conversion: 'IDENTITY', nullPolicy: 'CLEAR'},
      ],
    }),
  );
  upsertRelation(
    doc,
    mkRelation('rel_exp_item_bdg', 'budgetLedgerId', targets.fin_budget_ledgers, {
      sourceDetailId: 'expenseItems',
      labelFieldId: 'ledgerName',
      searchFieldIds: ['ledgerNo', 'ledgerName'],
      displayFieldIds: ['ledgerNo', 'controlMode', 'availableBudget', 'ledgerStatus'],
      candidateFilter: eqCond('ledgerStatus', 'ACTIVE'),
      mappings: [
        {mappingId: 'map_exp_item_bdg_mode', targetFieldId: 'controlMode', destinationFieldId: 'budgetControlMode', mode: 'SERVER_SNAPSHOT', conversion: 'IDENTITY', nullPolicy: 'CLEAR'},
      ],
    }),
  );

  upsertConstraint(doc, periodOpenConstraint('c_exp_period_open', 'rel_exp_period'));
  upsertConstraint(
    doc,
    relationStatusConstraint('c_exp_preapp_approved', 'rel_exp_preapp', 'approvalStatus', ['APPROVED'], '所选事前费用申请单尚未审批通过'),
  );
  upsertConstraint(
    doc,
    relationLimitConstraint('c_exp_le_preapp_rem', {
      fieldId: 'totalAmount',
      relationId: 'rel_exp_preapp',
      targetFieldId: 'remainingQuota',
      operator: 'LE',
      message: '报销总金额超过关联事前申请单的剩余可核销额度',
    }),
  );
  upsertConstraint(
    doc,
    relationStatusConstraint('c_exp_item_bdg_active', 'rel_exp_item_bdg', 'ledgerStatus', ['ACTIVE'], '费用明细中所选预算台账已冻结或关闭', 'expenseItems'),
  );
  upsertConstraint(
    doc,
    relationLimitConstraint('c_exp_item_bdg_hard_limit', {
      detailId: 'expenseItems',
      detailFieldId: 'lineAmount',
      relationId: 'rel_exp_item_bdg',
      targetFieldId: 'availableBudget',
      operator: 'LE',
      message: '同一刚性预算台账下多行报销累计金额超出当前可用余额',
      condition: {
        operator: 'AND',
        fieldId: null,
        values: [],
        children: [
          {operator: 'IS_EMPTY', fieldId: 'preapprovalId', values: [], children: []},
          eqCond('budgetControlMode', 'HARD'),
        ],
      },
    }),
  );
  return doc;
}

export function upgradePaymentRequestsDoc(existingDoc, targets) {
  const doc = structuredClone(existingDoc);
  const periodRef = refField('accountingPeriodId', 'accounting_period_id', '所属会计期间', false);
  const budgetRef = refField('budgetLedgerId', 'budget_ledger_id', '归属预算台账（可选）', false);
  const budgetMode = strField('budgetControlMode', 'budget_control_mode', '预算管控模式', {
    length: 24,
    submitRequired: false,
    writePolicy: null,
  });
  const budgetAvail = transientField('budgetAvailableSnapshot', '预算台账可用余额（元）', 'DECIMAL');
  for (const f of [periodRef, budgetRef, budgetMode, budgetAvail]) {
    upsertField(doc, f);
    ensureComponentInFirstGroup(doc, f);
  }
  upsertRelation(
    doc,
    mkRelation('rel_pay_period', 'accountingPeriodId', targets.fin_accounting_periods, {
      labelFieldId: 'periodName',
      searchFieldIds: ['periodCode', 'periodName'],
      displayFieldIds: ['periodCode', 'periodStatus'],
      candidateFilter: eqCond('periodStatus', 'OPEN'),
    }),
  );
  upsertRelation(
    doc,
    mkRelation('rel_pay_bdg', 'budgetLedgerId', targets.fin_budget_ledgers, {
      labelFieldId: 'ledgerName',
      searchFieldIds: ['ledgerNo', 'ledgerName'],
      displayFieldIds: ['ledgerNo', 'controlMode', 'availableBudget', 'ledgerStatus'],
      candidateFilter: eqCond('ledgerStatus', 'ACTIVE'),
      mappings: [
        {mappingId: 'map_pay_bdg_mode', targetFieldId: 'controlMode', destinationFieldId: 'budgetControlMode', mode: 'SERVER_SNAPSHOT', conversion: 'IDENTITY', nullPolicy: 'CLEAR'},
        {mappingId: 'map_pay_bdg_avail', targetFieldId: 'availableBudget', destinationFieldId: 'budgetAvailableSnapshot', mode: 'LIVE', conversion: 'IDENTITY', nullPolicy: 'CLEAR'},
      ],
    }),
  );
  upsertConstraint(doc, periodOpenConstraint('c_pay_period_open', 'rel_pay_period'));
  upsertConstraint(
    doc,
    relationStatusConstraint('c_pay_bdg_active', 'rel_pay_bdg', 'ledgerStatus', ['ACTIVE'], '所选预算台账已冻结或关闭'),
  );
  upsertConstraint(
    doc,
    relationLimitConstraint('c_pay_bdg_hard_limit', {
      fieldId: 'paymentTotal',
      relationId: 'rel_pay_bdg',
      targetFieldId: 'availableBudget',
      operator: 'LE',
      message: '付款总额超过刚性控制预算台账当前可用余额',
      condition: eqCond('budgetControlMode', 'HARD'),
    }),
  );
  return doc;
}

export function upgradePurchaseRequestsDoc(existingDoc, targets) {
  const doc = structuredClone(existingDoc);
  const budgetRef = refField('budgetLedgerId', 'budget_ledger_id', '占用预算台账（可选）', false);
  const budgetMode = strField('budgetControlMode', 'budget_control_mode', '预算管控模式', {
    length: 24,
    submitRequired: false,
    writePolicy: null,
  });
  const budgetAvail = transientField('budgetAvailableSnapshot', '预算台账可用余额（元）', 'DECIMAL');
  for (const f of [budgetRef, budgetMode, budgetAvail]) {
    upsertField(doc, f);
    ensureComponentInFirstGroup(doc, f);
  }
  upsertRelation(
    doc,
    mkRelation('rel_po_bdg', 'budgetLedgerId', targets.fin_budget_ledgers, {
      labelFieldId: 'ledgerName',
      searchFieldIds: ['ledgerNo', 'ledgerName'],
      displayFieldIds: ['ledgerNo', 'controlMode', 'availableBudget', 'ledgerStatus'],
      candidateFilter: eqCond('ledgerStatus', 'ACTIVE'),
      mappings: [
        {mappingId: 'map_po_bdg_mode', targetFieldId: 'controlMode', destinationFieldId: 'budgetControlMode', mode: 'SERVER_SNAPSHOT', conversion: 'IDENTITY', nullPolicy: 'CLEAR'},
        {mappingId: 'map_po_bdg_avail', targetFieldId: 'availableBudget', destinationFieldId: 'budgetAvailableSnapshot', mode: 'LIVE', conversion: 'IDENTITY', nullPolicy: 'CLEAR'},
      ],
    }),
  );
  upsertConstraint(
    doc,
    relationStatusConstraint('c_po_bdg_active', 'rel_po_bdg', 'ledgerStatus', ['ACTIVE'], '所选预算台账已冻结或关闭'),
  );
  upsertConstraint(
    doc,
    relationLimitConstraint('c_po_bdg_hard_limit', {
      fieldId: 'purchaseTotal',
      relationId: 'rel_po_bdg',
      targetFieldId: 'availableBudget',
      operator: 'LE',
      message: '采购总金额超过刚性控制预算台账当前可用余额',
      condition: eqCond('budgetControlMode', 'HARD'),
    }),
  );
  return doc;
}

export function upgradeCustomerReceiptsDoc(existingDoc, targets) {
  const doc = structuredClone(existingDoc);
  const periodRef = refField('accountingPeriodId', 'accounting_period_id', '入账会计期间', false);
  upsertField(doc, periodRef);
  ensureComponentInFirstGroup(doc, periodRef);
  upsertRelation(
    doc,
    mkRelation('rel_rcpt_period', 'accountingPeriodId', targets.fin_accounting_periods, {
      labelFieldId: 'periodName',
      searchFieldIds: ['periodCode', 'periodName'],
      displayFieldIds: ['periodCode', 'periodStatus'],
      candidateFilter: eqCond('periodStatus', 'OPEN'),
    }),
  );
  upsertConstraint(doc, periodOpenConstraint('c_rcpt_period_open', 'rel_rcpt_period'));
  return doc;
}
