/**
 * Complete FormExecutionPlan builders for all new & upgraded Finance workflows.
 * Exercises SUBMITTED pre-reservation, detail-row fan-out CREATE_RECEIPT, detail-row batch writebacks,
 * Saga STEP_FAILED compensations, and atomic targetTransitions.
 */

import {val} from './schemas.mjs';

const trigger = (kind, reference = null) => ({kind, reference});
const constVal = (kind, value) => ({
  source: 'CONSTANT',
  constant: val(kind, value),
  snapshot: null,
  calculation: null,
  receipt: null,
  output: null,
});
const snapVal = (fieldId, detailId = null) => ({
  source: 'SNAPSHOT',
  constant: null,
  snapshot: {detailId, fieldId},
  calculation: null,
  receipt: null,
  output: null,
});
const decidedVal = () => ({
  source: 'DECIDED_AT',
  constant: null,
  snapshot: null,
  calculation: null,
  receipt: null,
  output: null,
});
const calcVal = (expression) => ({
  source: 'CALCULATION',
  constant: null,
  snapshot: null,
  calculation: {languageVersion: '1', expression},
  receipt: null,
  output: null,
});
const assign = (fieldId, value, mode = 'SET') => ({
  target: {detailId: null, fieldId},
  value,
  mode,
});
const eqCond = (fieldId, value, kind = 'STRING') => ({
  operator: 'EQUALS',
  fieldId,
  values: [val(kind, value)],
  children: [],
});
const inCond = (fieldId, values, kind = 'STRING') => ({
  operator: 'IN',
  fieldId,
  values: values.map((v) => val(kind, v)),
  children: [],
});
const notEmptyCond = (fieldId) => ({
  operator: 'IS_NOT_EMPTY',
  fieldId,
  values: [],
  children: [],
});
const emptyCond = (fieldId) => ({
  operator: 'IS_EMPTY',
  fieldId,
  values: [],
  children: [],
});
const related = (relationId, sourceFieldId, target, sourceDetailId = null) => ({
  relationId,
  sourceFieldId,
  targetApplicationId: target.applicationId,
  targetPageId: target.pageId,
  targetFormId: target.formId,
  targetFormVersion: target.formVersion,
  ...(sourceDetailId ? {sourceDetailId} : {}),
});
const wbStep = (key, label, trig, writeback) => ({
  key,
  label,
  trigger: trig,
  action: null,
  writeback: {conflict: 'PROTECT_FIELDS', ...writeback},
  resumeNode: null,
});
const receiptStep = (key, label, trig, receipt, condition = null) => ({
  key,
  label,
  trigger: trig,
  action: {
    action: 'CREATE_RECEIPT',
    condition,
    receipt,
    external: null,
  },
  writeback: null,
  resumeNode: null,
});
const statusSteps = (extraApproved = []) => [
  wbStep('mark_approved', '审批通过回写单据状态', trigger('APPROVED'), {
    condition: null,
    assignments: [assign('approvalStatus', constVal('STRING', 'APPROVED')), ...extraApproved],
    relatedTarget: null,
  }),
  wbStep('mark_rejected', '驳回回写单据状态', trigger('REJECTED'), {
    condition: null,
    assignments: [assign('approvalStatus', constVal('STRING', 'REJECTED'))],
    relatedTarget: null,
  }),
  wbStep('mark_withdrawn', '撤回回写单据状态', trigger('WITHDRAWN'), {
    condition: null,
    assignments: [assign('approvalStatus', constVal('STRING', 'WITHDRAWN'))],
    relatedTarget: null,
  }),
];

export function planSpec(steps) {
  return {
    action: 'NONE',
    condition: null,
    receipt: null,
    external: null,
    plan: {steps},
  };
}

/**
 * Returns execution plan spec for each new workflow-driven finance form.
 */
export function buildNewFinanceExecutionPlans(targets) {
  const appId = targets.fin_budget_ledgers.applicationId;
  return {
    // 1. 预算编制与下达单: APPROVED -> Fan-out CREATE_RECEIPT generating N fin_budget_ledgers!
    fin_budget_plans: planSpec([
      receiptStep('fanout_create_budget_ledgers', '按预算科目明细批量扇出生成预算执行台账', trigger('APPROVED'), {
        targetApplicationId: appId,
        targetPageId: targets.fin_budget_ledgers.pageId,
        targetFormId: targets.fin_budget_ledgers.formId,
        targetFormVersion: targets.fin_budget_ledgers.formVersion,
        sourceRecordField: 'sourcePlanId',
        fields: {
          fiscalYear: 'fiscalYear',
          periodStart: 'periodStart',
          periodEnd: 'periodEnd',
          departmentId: 'departmentId',
          projectId: 'projectId',
        },
        sourceDetailId: 'planItems',
        targetDetailId: null,
        sourceRowField: 'sourcePlanRowId',
        detailFields: {
          subjectId: 'subjectId',
          ledgerName: 'ledgerName',
          controlMode: 'controlMode',
          warningThreshold: 'warningThreshold',
          planAmount: 'initialBudget',
          basisNote: 'remark',
        },
        targetState: 'SUBMITTED',
        constants: {
          ledgerStatus: val('STRING', 'ACTIVE'),
          adjustedAmount: val('DECIMAL', '0.00'),
          reservedAmount: val('DECIMAL', '0.00'),
          executedAmount: val('DECIMAL', '0.00'),
        },
      }),
      ...statusSteps(),
    ]),

    // 2. 预算追加与调剂单: SUBMITTED pre-reserve source -> APPROVED release reserve & bidirectional writeback (+ STEP_FAILED Saga compensation) / REJECTED+WITHDRAWN release reserve
    fin_budget_transfers: planSpec([
      wbStep('reserve_source_on_submit', '提交即预占调出预算台账额度', trigger('SUBMITTED'), {
        condition: inCond('adjustType', ['TRANSFER', 'DECREASE']),
        assignments: [assign('reservedAmount', snapVal('adjustAmount'), 'ADD')],
        relatedTarget: related('rel_bdgt_src', 'sourceLedgerId', targets.fin_budget_ledgers),
      }),
      wbStep('deduct_source_on_approve', '审批通过释放预占并扣减调出方预算', trigger('APPROVED'), {
        condition: inCond('adjustType', ['TRANSFER', 'DECREASE']),
        assignments: [
          assign('reservedAmount', snapVal('adjustAmount'), 'SUBTRACT'),
          assign('adjustedAmount', snapVal('adjustAmount'), 'SUBTRACT'),
        ],
        relatedTarget: related('rel_bdgt_src', 'sourceLedgerId', targets.fin_budget_ledgers),
      }),
      wbStep('credit_target_on_transfer', '调出成功后增加调入方预算额度', trigger('STEP_SUCCEEDED', 'deduct_source_on_approve'), {
        condition: eqCond('adjustType', 'TRANSFER'),
        assignments: [assign('adjustedAmount', snapVal('adjustAmount'), 'ADD')],
        relatedTarget: related('rel_bdgt_tgt', 'targetLedgerId', targets.fin_budget_ledgers),
      }),
      wbStep('compensate_source_on_target_fail', '调入方写入失败时自动冲正还原调出方预算', trigger('STEP_FAILED', 'credit_target_on_transfer'), {
        condition: eqCond('adjustType', 'TRANSFER'),
        assignments: [assign('adjustedAmount', snapVal('adjustAmount'), 'ADD')],
        relatedTarget: related('rel_bdgt_src', 'sourceLedgerId', targets.fin_budget_ledgers),
      }),
      wbStep('credit_target_on_increase', '审批通过追加调入预算台账额度', trigger('APPROVED'), {
        condition: eqCond('adjustType', 'INCREASE'),
        assignments: [assign('adjustedAmount', snapVal('adjustAmount'), 'ADD')],
        relatedTarget: related('rel_bdgt_tgt', 'targetLedgerId', targets.fin_budget_ledgers),
      }),
      wbStep('release_source_on_reject', '审批驳回释放调出方在途预占', trigger('REJECTED'), {
        condition: inCond('adjustType', ['TRANSFER', 'DECREASE']),
        assignments: [assign('reservedAmount', snapVal('adjustAmount'), 'SUBTRACT')],
        relatedTarget: related('rel_bdgt_src', 'sourceLedgerId', targets.fin_budget_ledgers),
      }),
      wbStep('release_source_on_withdraw', '撤回申请释放调出方在途预占', trigger('WITHDRAWN'), {
        condition: inCond('adjustType', ['TRANSFER', 'DECREASE']),
        assignments: [assign('reservedAmount', snapVal('adjustAmount'), 'SUBTRACT')],
        relatedTarget: related('rel_bdgt_src', 'sourceLedgerId', targets.fin_budget_ledgers),
      }),
      ...statusSteps(),
    ]),

    // 3. 事前费用申请单: SUBMITTED reserves budget -> APPROVED keeps reservation locked for claim consumption; REJECTED/WITHDRAWN releases reservation
    fin_expense_preapprovals: planSpec([
      wbStep('reserve_budget_on_submit', '提交事前申请即预占预算额度', trigger('SUBMITTED'), {
        condition: null,
        assignments: [assign('reservedAmount', snapVal('estimatedAmount'), 'ADD')],
        relatedTarget: related('rel_prea_bdg', 'budgetLedgerId', targets.fin_budget_ledgers),
      }),
      wbStep('release_budget_on_reject', '事前申请驳回立即释放预占预算', trigger('REJECTED'), {
        condition: null,
        assignments: [assign('reservedAmount', snapVal('estimatedAmount'), 'SUBTRACT')],
        relatedTarget: related('rel_prea_bdg', 'budgetLedgerId', targets.fin_budget_ledgers),
      }),
      wbStep('release_budget_on_withdraw', '事前申请撤回立即释放预占预算', trigger('WITHDRAWN'), {
        condition: null,
        assignments: [assign('reservedAmount', snapVal('estimatedAmount'), 'SUBTRACT')],
        relatedTarget: related('rel_prea_bdg', 'budgetLedgerId', targets.fin_budget_ledgers),
      }),
      ...statusSteps(),
    ]),

    // 4. 员工还款单: APPROVED -> loan.settledAmount += repaymentAmount (+ auto SETTLED transition when unsettledBalance <= 0) + bank.currentBalance += repaymentAmount + inflow bank tx
    fin_loan_repayments: planSpec([
      wbStep('wb_loan_repaid', '回写借款单已核销金额并自动判断是否结清', trigger('APPROVED'), {
        condition: null,
        assignments: [assign('settledAmount', snapVal('repaymentAmount'), 'ADD')],
        relatedTarget: related('rel_rpy_loan', 'loanId', targets.fin_loan_requests),
        transitions: [
          {
            when: {
              operator: 'LESS_THAN_OR_EQUAL',
              fieldId: 'unsettledBalance',
              values: [val('DECIMAL', '0')],
              children: [],
            },
            target: {detailId: null, fieldId: 'loanStatus'},
            value: constVal('STRING', 'SETTLED'),
          },
        ],
      }),
      wbStep('wb_bank_inflow', '增加收款对公账户余额', trigger('STEP_SUCCEEDED', 'wb_loan_repaid'), {
        condition: null,
        assignments: [assign('currentBalance', snapVal('repaymentAmount'), 'ADD')],
        relatedTarget: related('rel_rpy_acct', 'bankAccountId', targets.fin_bank_accounts),
      }),
      receiptStep('create_bank_tx_repay', '自动生成员工还款入账银行流水', trigger('STEP_SUCCEEDED', 'wb_bank_inflow'), {
        targetApplicationId: appId,
        targetPageId: targets.fin_bank_transactions.pageId,
        targetFormId: targets.fin_bank_transactions.formId,
        targetFormVersion: targets.fin_bank_transactions.formVersion,
        sourceRecordField: null,
        fields: {
          repaymentNo: 'bizRefNo',
          bankAccountId: 'bankAccountId',
          payerName: 'counterparty',
          repaymentAmount: 'amount',
          repaymentDate: 'txDate',
          remark: 'remark',
        },
        sourceDetailId: null,
        targetDetailId: null,
        sourceRowField: null,
        detailFields: {},
        targetState: 'SUBMITTED',
        constants: {
          direction: val('STRING', 'INFLOW'),
          bizType: val('STRING', 'LOAN_REPAYMENT'),
          reconciliationStatus: val('STRING', 'UNRECONCILED'),
        },
      }),
      ...statusSteps(),
    ]),

    // 5. 内部资金调拨单: APPROVED -> deduct fromAccount -> credit toAccount (with STEP_FAILED compensation) -> create OUTFLOW & INFLOW bank transactions
    fin_fund_transfers: planSpec([
      wbStep('deduct_from_account', '扣减转出对公账户可用余额', trigger('APPROVED'), {
        condition: null,
        assignments: [assign('currentBalance', snapVal('transferAmount'), 'SUBTRACT')],
        relatedTarget: related('rel_ftr_from', 'fromAccountId', targets.fin_bank_accounts),
      }),
      wbStep('credit_to_account', '增加转入对公账户可用余额', trigger('STEP_SUCCEEDED', 'deduct_from_account'), {
        condition: null,
        assignments: [assign('currentBalance', snapVal('transferAmount'), 'ADD')],
        relatedTarget: related('rel_ftr_to', 'toAccountId', targets.fin_bank_accounts),
      }),
      wbStep('compensate_from_account', '转入账户入账失败时自动退回转出账户余额', trigger('STEP_FAILED', 'credit_to_account'), {
        condition: null,
        assignments: [assign('currentBalance', snapVal('transferAmount'), 'ADD')],
        relatedTarget: related('rel_ftr_from', 'fromAccountId', targets.fin_bank_accounts),
      }),
      receiptStep('create_tx_outflow', '自动生成内部调拨转出银行流水', trigger('STEP_SUCCEEDED', 'credit_to_account'), {
        targetApplicationId: appId,
        targetPageId: targets.fin_bank_transactions.pageId,
        targetFormId: targets.fin_bank_transactions.formId,
        targetFormVersion: targets.fin_bank_transactions.formVersion,
        sourceRecordField: null,
        fields: {
          transferNo: 'bizRefNo',
          fromAccountId: 'bankAccountId',
          transferPurpose: 'counterparty',
          transferAmount: 'amount',
          transferDate: 'txDate',
          remark: 'remark',
        },
        sourceDetailId: null,
        targetDetailId: null,
        sourceRowField: null,
        detailFields: {},
        targetState: 'SUBMITTED',
        constants: {
          direction: val('STRING', 'OUTFLOW'),
          bizType: val('STRING', 'FUND_TRANSFER'),
          reconciliationStatus: val('STRING', 'UNRECONCILED'),
        },
      }),
      receiptStep('create_tx_inflow', '自动生成内部调拨转入银行流水', trigger('STEP_SUCCEEDED', 'credit_to_account'), {
        targetApplicationId: appId,
        targetPageId: targets.fin_bank_transactions.pageId,
        targetFormId: targets.fin_bank_transactions.formId,
        targetFormVersion: targets.fin_bank_transactions.formVersion,
        sourceRecordField: null,
        fields: {
          transferNo: 'bizRefNo',
          toAccountId: 'bankAccountId',
          transferPurpose: 'counterparty',
          transferAmount: 'amount',
          transferDate: 'txDate',
          remark: 'remark',
        },
        sourceDetailId: null,
        targetDetailId: null,
        sourceRowField: null,
        detailFields: {},
        targetState: 'SUBMITTED',
        constants: {
          direction: val('STRING', 'INFLOW'),
          bizType: val('STRING', 'FUND_TRANSFER'),
          reconciliationStatus: val('STRING', 'UNRECONCILED'),
        },
      }),
      ...statusSteps(),
    ]),

    // 6. 供应商月度对账单: APPROVED -> auto-create fin_ap_bills!
    fin_supplier_statements: planSpec([
      receiptStep('create_ap_bill_from_statement', '对账确认后自动生成应付账单', trigger('APPROVED'), {
        targetApplicationId: appId,
        targetPageId: targets.fin_ap_bills.pageId,
        targetFormId: targets.fin_ap_bills.formId,
        targetFormVersion: targets.fin_ap_bills.formVersion,
        sourceRecordField: null,
        fields: {
          statementTitle: 'title',
          supplierId: 'supplierId',
          projectId: 'projectId',
          applicantId: 'ownerId',
          dueDate: 'dueDate',
          statementTotal: 'payableAmount',
          remark: 'remark',
        },
        sourceDetailId: null,
        targetDetailId: null,
        sourceRowField: null,
        detailFields: {},
        targetState: 'SUBMITTED',
        constants: {
          billStatus: val('STRING', 'OPEN'),
          paidAmount: val('DECIMAL', '0.00'),
        },
      }),
      ...statusSteps(),
    ]),

    // 7. 财务记账凭证: APPROVED -> voucherStatus = POSTED; REJECTED -> voucherStatus = REJECTED
    fin_gl_vouchers: planSpec([
      wbStep('mark_voucher_posted', '凭证复核通过自动过账', trigger('APPROVED'), {
        condition: null,
        assignments: [
          assign('voucherStatus', constVal('STRING', 'POSTED')),
          assign('approvalStatus', constVal('STRING', 'APPROVED')),
        ],
        relatedTarget: null,
      }),
      wbStep('mark_voucher_rejected', '凭证复核退回', trigger('REJECTED'), {
        condition: null,
        assignments: [
          assign('voucherStatus', constVal('STRING', 'REJECTED')),
          assign('approvalStatus', constVal('STRING', 'REJECTED')),
        ],
        relatedTarget: null,
      }),
      wbStep('mark_voucher_withdrawn', '凭证撤回', trigger('WITHDRAWN'), {
        condition: null,
        assignments: [assign('approvalStatus', constVal('STRING', 'WITHDRAWN'))],
        relatedTarget: null,
      }),
    ]),

    // 8. 固定资产月度折旧单: APPROVED -> batch writeback accumulatedDepreciation on fin_fixed_assets + auto-create draft GL voucher!
    fin_asset_depreciations: planSpec([
      wbStep('batch_wb_asset_depreciation', '批量累加各在用固定资产累计折旧', trigger('APPROVED'), {
        condition: null,
        assignments: [assign('accumulatedDepreciation', snapVal('currentDepreciation', 'depreciationItems'), 'ADD')],
        relatedTarget: related('rel_dep_asset', 'assetId', targets.fin_fixed_assets, 'depreciationItems'),
      }),
      receiptStep('create_dep_gl_voucher', '自动生成固定资产折旧记账凭证草稿', trigger('STEP_SUCCEEDED', 'batch_wb_asset_depreciation'), {
        targetApplicationId: appId,
        targetPageId: targets.fin_gl_vouchers.pageId,
        targetFormId: targets.fin_gl_vouchers.formId,
        targetFormVersion: targets.fin_gl_vouchers.formVersion,
        sourceRecordField: null,
        fields: {
          depreciationDate: 'voucherDate',
          accountingPeriodId: 'accountingPeriodId',
          applicantId: 'preparerId',
          depreciationTitle: 'voucherSummary',
          depreciationNo: 'sourceBizNo',
          remark: 'remark',
        },
        sourceDetailId: null,
        targetDetailId: null,
        sourceRowField: null,
        detailFields: {},
        targetState: 'DRAFT',
        constants: {
          voucherWord: val('STRING', 'ZHUAN'),
          voucherStatus: val('STRING', 'DRAFT'),
        },
      }),
      ...statusSteps(),
    ]),

    // 9. 税务申报与缴税台账: APPROVED -> deduct bankAccount -> create TAX_PAYMENT outflow bank tx + draft GL voucher!
    fin_tax_filings: planSpec([
      wbStep('deduct_tax_bank_balance', '扣减缴税对公账户可用余额', trigger('APPROVED'), {
        condition: null,
        assignments: [assign('currentBalance', snapVal('paidTax'), 'SUBTRACT')],
        relatedTarget: related('rel_tax_acct', 'bankAccountId', targets.fin_bank_accounts),
      }),
      receiptStep('create_tax_bank_tx', '自动生成税款缴纳支出银行流水', trigger('STEP_SUCCEEDED', 'deduct_tax_bank_balance'), {
        targetApplicationId: appId,
        targetPageId: targets.fin_bank_transactions.pageId,
        targetFormId: targets.fin_bank_transactions.formId,
        targetFormVersion: targets.fin_bank_transactions.formVersion,
        sourceRecordField: null,
        fields: {
          filingNo: 'bizRefNo',
          bankAccountId: 'bankAccountId',
          taxAuthority: 'counterparty',
          paidTax: 'amount',
          filingDate: 'txDate',
          remark: 'remark',
        },
        sourceDetailId: null,
        targetDetailId: null,
        sourceRowField: null,
        detailFields: {},
        targetState: 'SUBMITTED',
        constants: {
          direction: val('STRING', 'OUTFLOW'),
          bizType: val('STRING', 'TAX_PAYMENT'),
          reconciliationStatus: val('STRING', 'UNRECONCILED'),
        },
      }),
      receiptStep('create_tax_gl_voucher', '自动生成缴税记账凭证草稿', trigger('STEP_SUCCEEDED', 'deduct_tax_bank_balance'), {
        targetApplicationId: appId,
        targetPageId: targets.fin_gl_vouchers.pageId,
        targetFormId: targets.fin_gl_vouchers.formId,
        targetFormVersion: targets.fin_gl_vouchers.formVersion,
        sourceRecordField: null,
        fields: {
          filingDate: 'voucherDate',
          accountingPeriodId: 'accountingPeriodId',
          applicantId: 'preparerId',
          filingTitle: 'voucherSummary',
          filingNo: 'sourceBizNo',
          remark: 'remark',
        },
        sourceDetailId: null,
        targetDetailId: null,
        sourceRowField: null,
        detailFields: {},
        targetState: 'DRAFT',
        constants: {
          voucherWord: val('STRING', 'FU'),
          voucherStatus: val('STRING', 'DRAFT'),
        },
      }),
      ...statusSteps(),
    ]),
  };
}

/**
 * Augments existing execution plans for upgraded finance forms while preserving EVERY existing step!
 */
export function buildUpgradedExecutionPlan(code, existingSpec, targets) {
  const existingSteps = structuredClone(existingSpec?.plan?.steps || []);
  const latestVersionByFormId = new Map(
    Object.values(targets)
      .filter((t) => t?.formId && t?.formVersion)
      .map((t) => [t.formId, t.formVersion]),
  );
  for (const step of existingSteps) {
    if (step?.action?.receipt?.targetFormId && latestVersionByFormId.has(step.action.receipt.targetFormId)) {
      step.action.receipt.targetFormVersion = latestVersionByFormId.get(step.action.receipt.targetFormId);
    }
    if (step?.action?.targetFormId && latestVersionByFormId.has(step.action.targetFormId)) {
      step.action.targetFormVersion = latestVersionByFormId.get(step.action.targetFormId);
    }
    if (
      step?.writeback?.relatedTarget?.targetFormId &&
      latestVersionByFormId.has(step.writeback.relatedTarget.targetFormId)
    ) {
      step.writeback.relatedTarget.targetFormVersion = latestVersionByFormId.get(
        step.writeback.relatedTarget.targetFormId,
      );
    }
  }
  const upsert = (step) => {
    const idx = existingSteps.findIndex((s) => s.key === step.key);
    if (idx >= 0) existingSteps[idx] = step;
    else existingSteps.push(step);
  };

  if (code === 'fin_period_closings') {
    upsert(
      wbStep('lock_accounting_period', '结账通过自动锁定对应会计期间', trigger('APPROVED'), {
        condition: notEmptyCond('accountingPeriodId'),
        assignments: [
          assign('periodStatus', constVal('STRING', 'CLOSED')),
          assign('closedDate', decidedVal()),
        ],
        relatedTarget: related('rel_cls_period', 'accountingPeriodId', targets.fin_accounting_periods),
      }),
    );
  } else if (code === 'fin_expense_claims') {
    // Multi-line detail budget pre-reserve on SUBMITTED (skipped when already reserved by linked preapproval),
    // release + execute on APPROVED (consumes either claim reservation or linked preapproval reservation),
    // release on REJECTED/WITHDRAWN (only when claim itself reserved budget), plus preapproval consumption.
    upsert(
      wbStep('reserve_budget_items_on_submit', '提交非事前报销即按明细行预占预算台账', trigger('SUBMITTED'), {
        condition: emptyCond('preapprovalId'),
        assignments: [assign('reservedAmount', snapVal('lineAmount', 'expenseItems'), 'ADD')],
        relatedTarget: related('rel_exp_item_bdg', 'budgetLedgerId', targets.fin_budget_ledgers, 'expenseItems'),
      }),
    );
    upsert(
      wbStep('execute_budget_items_on_approve', '报销通过释放预占并计入预算已执行', trigger('APPROVED'), {
        condition: null,
        assignments: [
          assign('reservedAmount', snapVal('lineAmount', 'expenseItems'), 'SUBTRACT'),
          assign('executedAmount', snapVal('lineAmount', 'expenseItems'), 'ADD'),
        ],
        relatedTarget: related('rel_exp_item_bdg', 'budgetLedgerId', targets.fin_budget_ledgers, 'expenseItems'),
      }),
    );
    upsert(
      wbStep('release_budget_items_on_reject', '报销驳回释放明细行预算预占', trigger('REJECTED'), {
        condition: emptyCond('preapprovalId'),
        assignments: [assign('reservedAmount', snapVal('lineAmount', 'expenseItems'), 'SUBTRACT')],
        relatedTarget: related('rel_exp_item_bdg', 'budgetLedgerId', targets.fin_budget_ledgers, 'expenseItems'),
      }),
    );
    upsert(
      wbStep('release_budget_items_on_withdraw', '报销撤回释放明细行预算预占', trigger('WITHDRAWN'), {
        condition: emptyCond('preapprovalId'),
        assignments: [assign('reservedAmount', snapVal('lineAmount', 'expenseItems'), 'SUBTRACT')],
        relatedTarget: related('rel_exp_item_bdg', 'budgetLedgerId', targets.fin_budget_ledgers, 'expenseItems'),
      }),
    );
    upsert(
      wbStep('consume_preapproval_on_approve', '报销通过核销关联事前申请单额度', trigger('APPROVED'), {
        condition: notEmptyCond('preapprovalId'),
        assignments: [assign('consumedAmount', snapVal('totalAmount'), 'ADD')],
        relatedTarget: related('rel_exp_preapp', 'preapprovalId', targets.fin_expense_preapprovals),
      }),
    );
  } else if (code === 'fin_payment_requests') {
    const payBookAmt = calcVal('COALESCE([paymentTotal], 0) - COALESCE([invoiceDeductibleTax], 0)');
    upsert(
      wbStep('reserve_budget_pay_on_submit', '提交付款即按入账口径预占预算台账', trigger('SUBMITTED'), {
        condition: notEmptyCond('budgetLedgerId'),
        assignments: [assign('reservedAmount', payBookAmt, 'ADD')],
        relatedTarget: related('rel_pay_bdg', 'budgetLedgerId', targets.fin_budget_ledgers),
      }),
    );
    upsert(
      wbStep('execute_budget_pay_on_approve', '付款通过释放预占并按入账口径计入预算已执行', trigger('APPROVED'), {
        condition: notEmptyCond('budgetLedgerId'),
        assignments: [
          assign('reservedAmount', payBookAmt, 'SUBTRACT'),
          assign('executedAmount', payBookAmt, 'ADD'),
        ],
        relatedTarget: related('rel_pay_bdg', 'budgetLedgerId', targets.fin_budget_ledgers),
      }),
    );
    upsert(
      wbStep('release_budget_pay_on_reject', '付款驳回释放预算预占', trigger('REJECTED'), {
        condition: notEmptyCond('budgetLedgerId'),
        assignments: [assign('reservedAmount', payBookAmt, 'SUBTRACT')],
        relatedTarget: related('rel_pay_bdg', 'budgetLedgerId', targets.fin_budget_ledgers),
      }),
    );
    upsert(
      wbStep('release_budget_pay_on_withdraw', '付款撤回释放预算预占', trigger('WITHDRAWN'), {
        condition: notEmptyCond('budgetLedgerId'),
        assignments: [assign('reservedAmount', payBookAmt, 'SUBTRACT')],
        relatedTarget: related('rel_pay_bdg', 'budgetLedgerId', targets.fin_budget_ledgers),
      }),
    );
  } else if (code === 'fin_purchase_requests') {
    upsert(
      wbStep('reserve_budget_po_on_submit', '提交采购即预占预算台账', trigger('SUBMITTED'), {
        condition: notEmptyCond('budgetLedgerId'),
        assignments: [assign('reservedAmount', snapVal('purchaseTotal'), 'ADD')],
        relatedTarget: related('rel_po_bdg', 'budgetLedgerId', targets.fin_budget_ledgers),
      }),
    );
    upsert(
      wbStep('execute_budget_po_on_approve', '采购通过释放预占并计入预算已执行', trigger('APPROVED'), {
        condition: notEmptyCond('budgetLedgerId'),
        assignments: [
          assign('reservedAmount', snapVal('purchaseTotal'), 'SUBTRACT'),
          assign('executedAmount', snapVal('purchaseTotal'), 'ADD'),
        ],
        relatedTarget: related('rel_po_bdg', 'budgetLedgerId', targets.fin_budget_ledgers),
      }),
    );
    upsert(
      wbStep('release_budget_po_on_reject', '采购驳回释放预算预占', trigger('REJECTED'), {
        condition: notEmptyCond('budgetLedgerId'),
        assignments: [assign('reservedAmount', snapVal('purchaseTotal'), 'SUBTRACT')],
        relatedTarget: related('rel_po_bdg', 'budgetLedgerId', targets.fin_budget_ledgers),
      }),
    );
    upsert(
      wbStep('release_budget_po_on_withdraw', '采购撤回释放预算预占', trigger('WITHDRAWN'), {
        condition: notEmptyCond('budgetLedgerId'),
        assignments: [assign('reservedAmount', snapVal('purchaseTotal'), 'SUBTRACT')],
        relatedTarget: related('rel_po_bdg', 'budgetLedgerId', targets.fin_budget_ledgers),
      }),
    );
  }

  return planSpec(existingSteps);
}
