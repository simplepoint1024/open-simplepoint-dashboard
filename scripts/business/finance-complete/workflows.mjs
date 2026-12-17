/**
 * BPMN 2.0 workflow builders for the complete Finance suite.
 * Matches existing tenant RBAC candidateGroups (ROLE_Office_manager, ROLE_Office_finance, ROLE_Office_director)
 * and provides clean BPMNDI diagram coordinates so every flow renders cleanly in the Workflow Designer.
 */

const esc = (s) =>
  String(s)
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;');

function buildBpmn({processKey, name, steps}) {
  const nodes = [{id: 'start', type: 'startEvent', name: '提交申请', x: 100, y: 162, w: 36, h: 36}];
  const edges = [];
  let x = 210;
  let prev = 'start';

  for (const s of steps) {
    nodes.push({
      id: s.id,
      type: 'userTask',
      name: s.name,
      assignee: s.assignee || null,
      group: s.group,
      x,
      y: 140,
      w: 140,
      h: 80,
    });
    edges.push({id: `flow_${prev}_${s.id}`, source: prev, target: s.id});
    prev = s.id;
    x += 210;
  }

  nodes.push({id: 'end', type: 'endEvent', name: '审批办结', x: x + 20, y: 162, w: 36, h: 36});
  edges.push({id: `flow_${prev}_end`, source: prev, target: 'end'});

  const nodeXml = nodes
    .map((n) => {
      const attrs = [
        `id="${n.id}"`,
        `name="${esc(n.name)}"`,
        n.assignee ? `flowable:assignee="${esc(n.assignee)}"` : '',
        n.group ? `flowable:candidateGroups="${esc(n.group)}"` : '',
      ]
        .filter(Boolean)
        .join(' ');
      const incoming = edges
        .filter((e) => e.target === n.id)
        .map((e) => `<bpmn:incoming>${e.id}</bpmn:incoming>`)
        .join('');
      const outgoing = edges
        .filter((e) => e.source === n.id)
        .map((e) => `<bpmn:outgoing>${e.id}</bpmn:outgoing>`)
        .join('');
      return `    <bpmn:${n.type} ${attrs}>${incoming}${outgoing}</bpmn:${n.type}>`;
    })
    .join('\n');

  const edgeXml = edges
    .map((e) => `    <bpmn:sequenceFlow id="${e.id}" sourceRef="${e.source}" targetRef="${e.target}" />`)
    .join('\n');

  const shapeXml = nodes
    .map(
      (n) =>
        `      <bpmndi:BPMNShape id="${n.id}_di" bpmnElement="${n.id}"><dc:Bounds x="${n.x}" y="${n.y}" width="${n.w}" height="${n.h}" /></bpmndi:BPMNShape>`,
    )
    .join('\n');

  const edgeDiXml = edges
    .map((e) => {
      const a = nodes.find((n) => n.id === e.source);
      const b = nodes.find((n) => n.id === e.target);
      return `      <bpmndi:BPMNEdge id="${e.id}_di" bpmnElement="${e.id}"><di:waypoint x="${a.x + a.w}" y="${Math.round(a.y + a.h / 2)}" /><di:waypoint x="${b.x}" y="${Math.round(b.y + b.h / 2)}" /></bpmndi:BPMNEdge>`;
    })
    .join('\n');

  return `<?xml version="1.0" encoding="UTF-8"?>
<bpmn:definitions xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
  xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
  xmlns:bpmndi="http://www.omg.org/spec/BPMN/20100524/DI"
  xmlns:dc="http://www.omg.org/spec/DD/20100524/DC"
  xmlns:di="http://www.omg.org/spec/DD/20100524/DI"
  xmlns:flowable="http://flowable.org/bpmn"
  id="Definitions_${processKey}"
  targetNamespace="https://simplepoint.org/workflow">
  <bpmn:process id="${processKey}" name="${esc(name)}" isExecutable="true">
${nodeXml}
${edgeXml}
  </bpmn:process>
  <bpmndi:BPMNDiagram id="Diagram_${processKey}">
    <bpmndi:BPMNPlane id="Plane_${processKey}" bpmnElement="${processKey}">
${shapeXml}
${edgeDiXml}
    </bpmndi:BPMNPlane>
  </bpmndi:BPMNDiagram>
</bpmn:definitions>`;
}

export function buildFinanceWorkflow(spec, formId, formVersion) {
  const wfTable = {
    fin_budget_plans: {
      steps: [
        {id: 'finance_budget_review', name: '财务预算核算复核', group: 'ROLE_Office_finance'},
        {id: 'director_budget_approve', name: '分管负责人预算批准下达', group: 'ROLE_Office_director'},
      ],
      variables: [{name: 'totalBudgetAmount', label: '编制预算总额', type: 'decimal', scope: 'start', required: true, defaultValue: null}],
      variableMappings: {totalBudgetAmount: 'totalBudgetAmount'},
    },
    fin_budget_transfers: {
      steps: [
        {id: 'finance_transfer_review', name: '财务预算调剂复核', group: 'ROLE_Office_finance'},
        {id: 'director_transfer_approve', name: '分管负责人调剂终审', group: 'ROLE_Office_director'},
      ],
      variables: [{name: 'adjustAmount', label: '调整金额', type: 'decimal', scope: 'start', required: true, defaultValue: null}],
      variableMappings: {adjustAmount: 'adjustAmount'},
    },
    fin_expense_preapprovals: {
      steps: [
        {id: 'manager_preapp_review', name: '部门负责人事前审批', group: 'ROLE_Office_manager'},
        {id: 'finance_preapp_review', name: '财务预算口径复核', group: 'ROLE_Office_finance'},
      ],
      variables: [{name: 'estimatedAmount', label: '申请核准金额', type: 'decimal', scope: 'start', required: true, defaultValue: null}],
      variableMappings: {estimatedAmount: 'estimatedAmount'},
    },
    fin_loan_repayments: {
      steps: [
        {id: 'finance_repay_confirm', name: '出纳收款核对与借款核销', group: 'ROLE_Office_finance'},
      ],
      variables: [{name: 'repaymentAmount', label: '还款金额', type: 'decimal', scope: 'start', required: true, defaultValue: null}],
      variableMappings: {repaymentAmount: 'repaymentAmount'},
    },
    fin_fund_transfers: {
      steps: [
        {id: 'finance_transfer_check', name: '财务资金调拨复核', group: 'ROLE_Office_finance'},
        {id: 'director_transfer_final', name: '分管负责人划款终审', group: 'ROLE_Office_director'},
      ],
      variables: [{name: 'transferAmount', label: '调拨金额', type: 'decimal', scope: 'start', required: true, defaultValue: null}],
      variableMappings: {transferAmount: 'transferAmount'},
    },
    fin_supplier_statements: {
      steps: [
        {id: 'finance_statement_check', name: '财务应付对账核销确认', group: 'ROLE_Office_finance'},
      ],
      variables: [{name: 'statementTotal', label: '对账确认总额', type: 'decimal', scope: 'start', required: true, defaultValue: null}],
      variableMappings: {statementTotal: 'statementTotal'},
    },
    fin_gl_vouchers: {
      steps: [
        {id: 'finance_voucher_post', name: '总账会计复核与过账', group: 'ROLE_Office_finance'},
      ],
      variables: [{name: 'totalDebit', label: '凭证借方合计', type: 'decimal', scope: 'start', required: true, defaultValue: null}],
      variableMappings: {totalDebit: 'totalDebit'},
    },
    fin_asset_depreciations: {
      steps: [
        {id: 'finance_dep_review', name: '财务资产折旧计提复核', group: 'ROLE_Office_finance'},
      ],
      variables: [{name: 'totalDepreciation', label: '本期折旧总额', type: 'decimal', scope: 'start', required: true, defaultValue: null}],
      variableMappings: {totalDepreciation: 'totalDepreciation'},
    },
    fin_tax_filings: {
      steps: [
        {id: 'finance_tax_review', name: '税务会计申报复核', group: 'ROLE_Office_finance'},
        {id: 'director_tax_pay', name: '财务负责人缴款批准', group: 'ROLE_Office_director'},
      ],
      variables: [{name: 'paidTax', label: '实缴税额', type: 'decimal', scope: 'start', required: true, defaultValue: null}],
      variableMappings: {paidTax: 'paidTax'},
    },
  };

  const def = wfTable[spec.code];
  if (!def) throw new Error(`No workflow definition template for ${spec.code}`);

  return {
    key: spec.workflowKey,
    name: spec.workflowName,
    description: spec.description,
    category: '财务管理',
    bpmnXml: buildBpmn({
      processKey: spec.workflowKey,
      name: spec.workflowName,
      steps: def.steps,
    }),
    formContract: {
      schemaVersion: 1,
      variables: def.variables,
      startBinding: {
        provider: 'simplepoint-app',
        formId,
        version: formVersion,
        sceneId: 'main',
        variableMappings: def.variableMappings,
      },
      taskBindings: {},
    },
  };
}
