# 全面预算与财务全闭环端到端实测验证报告（FIN202612-QUZM）

- **执行时间**：2026-12-17T01:55:48.706Z ~ 2026-12-17T01:59:52.753Z
- **目标租户**：`27063092-5412-49b6-96e2-f6fa89bf82ac`
- **财务应用**：`5dc4b9c6-1a95-4bca-8b1a-0442dae85b2a`
- **通过场景数**：14 / 14
- **服务端负向硬拦截验证**：12 项全部拦截生效

## 一、端到端留痕业务闭环场景

| 编号 | 验证场景 | 结果 | 关键留痕记录 |
| --- | --- | --- | --- |
| S01 | 基础档案初始化（预算科目、会计期间、固定资产卡片） | PASS | `{"subjects":["608228c5-174d-5051-a61e-66897b03ab41","dc7d3e47-dd7b-57bc-a714-2f24d7c7c1cb","d6714c1c-5a15-588d-9564-85be7eb98c90","8d58edde-d232-53e3-8170-f997f3384544"],"periods":{"nov":"e8407718-414b-5035-8d9d-eaef4c08ad42","dec":"f5f56212-3174-5a68-ae77-2c4bec920951"},"assets":{"gpu":"476762dc-d668-54ec-885f-0ac2170e90a1","scope":"1e31a91a-c265-5b08-bdc1-cd1a35cf7271","scrapped":"b3b31419-a6a8-59af-94a6-2e71b95e1c2c"}}` |
| S02 | 预算编制审批通过后明细扇出自动生成4条预算执行台账 | PASS | `{"planSubmissionId":"db15a03218ceb60b301e1ea496855fdfeb68cc83db279c2e1d18ee2d392299c5","planRecordId":"50ddea79-c89a-5014-8c84-3cdeedb714bb","generatedLedgerIds":["2ab35689-1a6f-563b-9236-de77f9d2010f","ebfa9d27-bd1e-5860-a34b-693c19647133","dd14aea3-808f-56ab-8df4-bceeedcee900","4fe457d4-9630-5d8f-8760-beba2e09de68"]}` |
| S03 | 预算跨科目调剂与追加（SUBMITTED预占 + 双向回写 + 余额守恒） | PASS | `{"transferSubmissionId":"7495aa9d7fc9114c3895a02c5bfde0d2b1d008bec0beae2b8b95017be1ff6c36","increaseSubmissionId":"574c39b693edd242eb0d340b9122dcf299cc53ac085a535a6395688e6542aa50","cloudEffective":"100000","travelEffective":"70000"}` |
| S04 | 事前费用申请（SUBMITTED预占 + 驳回即时释放 + 审批锁定额度） | PASS | `{"rejectedSubmissionId":"33cebec82a67893f3c6183f3f55dc342faa6df7e695d7eaa47862116a0d59d6b","approvedSubmissionId":"2b442b997080e54436b07ff248aede142f37ca7bc241034a8f37e014158ae98b","approvedPreapprovalRecordId":"ec58e183-17ba-5c4c-9c37-0bb2ce872349"}` |
| S05 | 费用报销全场景闭环（拆单硬拦 + 冻结拦截 + 撤回释放 + 事前核销 + 柔性预警放行） | PASS | `{"withdrawSubmissionId":"aab24488479bd2bcb1eaf36d60fb22ee9259727ea455f7cac61f0e9f3ed0b733","preapprovalClaimSubmissionId":"c0bb5f0af5a544c721120a21fa40031e0cfcdf654012882261f32c0f831f4c6e","softWarnClaimSubmissionId":"7354eba34c4790a3af3510453fce8506c08f5c0326a9ddb9d5ca526e776539f7"}` |
| S06 | 采购申请与对公付款预算全闭环（SUBMITTED预占 -> APPROVED释放并计入执行） | PASS | `{"purchaseSubmissionId":"89969b12c6a1165d6e403fd89eabb8fd4aeb82e106decfb1470670b1c4b6bf3a","paymentSubmissionId":"36ae5b0600c524eb8e1d999259076fbb782bee32d2a707a3e94d3769aa6a9004"}` |
| S07 | 员工还款核销闭环（超额拦截 + 借款自动结清 + 对公账户入账 + 银行流水） | PASS | `{"loanId":"f95ea3ab-3fe6-5829-8615-dfcee1752453","repaymentSubmissionId":"13711766b1a37dbe1fae653bd0871804634310f8cfe6f9cf2d8455923ba0fb72"}` |
| S08 | 内部资金调拨闭环（同户拦截 + 超额拦截 + 双账户原子划转 + 一出一入流水） | PASS | `{"fundTransferSubmissionId":"798d1c3ae281e206252df76f1efd63b702b2d6d84014977b339190239b18b3f5","amount":50000}` |
| S09 | 供应商月度对账单自动转应付账单 | PASS | `{"statementSubmissionId":"81a2ffa885a6ab968941d595a4493c44613b5089c6b3b10bcf9fc5d33d1db8de","createdApBillId":"48f92e8d-8fbd-516c-b256-f4a972b7367d","payableAmount":"25000"}` |
| S10 | 固定资产月度折旧（报废拦截 + 超净值拦截 + 批量回写累计折旧 + 自动生成凭证草稿） | PASS | `{"depreciationSubmissionId":"c9027394f93479b774a081592d98f1362fb91038b3a01eac20cf08d23e1e7eb3","asset1NetBookValue":"116833.33","asset2NetBookValue":"59050","generatedVoucherDraftId":"dcb46c00-f22c-5d08-a2f0-acdecb2aea33"}` |
| S11 | 总账记账凭证闭环（借贷不平硬拦 + 平衡凭证复核自动过账） | PASS | `{"voucherSubmissionId":"de74dde9b976fa8cc011e21007811c8e25c19c9a6834567f63eaf62b32069d27","voucherRecordId":"152161bd-a34d-53d0-b686-f64410a0c897"}` |
| S12 | 税务申报与缴税闭环（扣减对公账户 + 生成缴税银行流水 + 生成缴税凭证草稿） | PASS | `{"taxSubmissionId":"1a8a31f129bcb3ca06355a544ec901d427423cb255594ad0ef03d7405a922b82","paidTax":12500,"generatedTaxVoucherDraftId":"2add7428-a315-529e-9adf-2bac601ef063"}` |
| S13 | 月度结账真锁期验证（结账审批自动锁期 + 阻断已锁期报销与凭证提交） | PASS | `{"closingSubmissionId":"0fabd87ba60bfe0a35ea5d81b6c7b9e9a90fc52182cc594a2d608ea931b78e83","lockedPeriodId":"e8407718-414b-5035-8d9d-eaef4c08ad42"}` |
| S14 | 全面预算与财务闭环分析驾驶舱实时聚合核验 | PASS | `{"dashboardId":"91d53806-80db-47c6-b147-7b08c7c057da","widgetCount":15}` |

## 二、服务端负向防穿透拦截验证

| 拦截项 | HTTP 状态 | 错误码 | 服务端提示 |
| --- | --- | --- | --- |
| 预算调剂超额调出拦截 | 400 | `RECORD_INVALID` | 调出/削减金额不能超过调出预算台账当前可用余额 |
| 预算同台账自调剂拦截 | 400 | `RECORD_INVALID` | 预算调剂的调出方与调入方不能为同一预算台账 |
| 多行拆单汇总超刚性预算硬拦 | 400 | `RECORD_INVALID` | 同一刚性预算台账下多行报销累计金额超出当前可用余额 |
| 明细引用冻结预算台账拦截 | 400 | `RECORD_INVALID` | 费用明细中所选预算台账已冻结或关闭 |
| 员工还款超借款余额拦截 | 400 | `RECORD_INVALID` | 本次还款金额不能超过借款单待核销余额 |
| 内部调拨同账户拦截 | 400 | `RECORD_INVALID` | 转出账户与转入账户不能相同 |
| 内部调拨超余额拦截 | 400 | `RECORD_INVALID` | 调拨金额不能超过转出账户当前可用余额 |
| 报废固定资产禁止计提折旧拦截 | 400 | `RECORD_INVALID` | 仅允许对在用计提（IN_USE）状态的固定资产计提折旧 |
| 超固定资产账面净值折旧拦截 | 400 | `RECORD_INVALID` | 本期折旧额累计不能超过固定资产当前账面净值 |
| 记账凭证借贷不平硬拦 | 400 | `RECORD_INVALID` | Calculated aggregate violates its published validation rules |
| 已锁期会计期间阻断费用报销提交 | 400 | `RECORD_INVALID` | 所属会计期间已结账锁期，禁止提交业务单据 |
| 已锁期会计期间阻断记账凭证提交 | 400 | `RECORD_INVALID` | 所属会计期间已结账锁期，禁止提交业务单据 |

## 三、全面预算与财务闭环分析驾驶舱实时指标

| 卡片ID | 标题 | 指标值 | 分组数 |
| --- | --- | --- | --- |
| `sec_budget_kpi` | 全面预算核心指标 | - | 0 |
| `kpi_budget_effective` | 有效预算总额 | 1710000 | 0 |
| `kpi_budget_reserved` | 在途预占预算 | 32000 | 0 |
| `kpi_budget_executed` | 累计已执行预算 | 151500 | 0 |
| `kpi_budget_available` | 当前可用预算余额 | 1526500 | 0 |
| `sec_budget_breakdown` | 预算结构与管控洞察 | - | 0 |
| `bd_budget_by_ledger` | 各预算台账已执行金额分布 | 151500 | 0 |
| `bd_budget_by_control_mode` | 预算额度按管控模式分布 | 1850000 | 0 |
| `sec_treasury_gl_asset` | 资金、资产、总账与税务闭环 | - | 0 |
| `kpi_bank_cash` | 对公账户可用资金总额 | 38636300 | 0 |
| `kpi_asset_nbv` | 在用固定资产账面净值 | 1791766.66 | 0 |
| `kpi_posted_vouchers` | 已过账记账凭证借方总额 | 4116.67 | 0 |
| `kpi_tax_paid` | 已审批实缴税款总额 | 12500 | 0 |
| `bd_tax_by_type` | 实缴税额按税种占比 | 12500 | 0 |
| `bd_asset_by_category` | 固定资产账面净值按类别分布 | 1796766.66 | 0 |
