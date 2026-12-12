# 独立公式计算引擎与可视化公式编辑器

SimplePoint 的字段计算能力由 **零平台依赖 Java 21 内核（`simplepoint-calculation`）**、**ANTLR4 同源浏览器语法包（`@simplepoint/calculation`）** 与 **零耦合受控可视化编辑器（`@simplepoint/calculation-editor`）** 三层组成，广泛服务于 APP 表单字段计算、主子表汇总与工作日历计薪等场景。

---

## 一、架构与安全隔离边界

```mermaid
flowchart LR
    G["单一文法真源<br/>Calculation.g4 (ANTLR4 4.13.2)"] --> J["Java 解析与求值内核<br/>simplepoint-calculation<br/>(仅依赖 antlr4-runtime)"]
    G -->|"Gradle generateTypeScriptGrammar<br/>+ verifyTypeScriptGrammar CI 防漂移"| TS["浏览器纯语法库<br/>@simplepoint/calculation<br/>(仅解析/打印/引用分析，绝不求值)"]
    TS --> ED["受控可视化编辑器<br/>@simplepoint/calculation-editor<br/>(积木块 + 表达式双模式)"]
    J --> APP["APP 表单设计试算 / DNA 事务求值<br/>(FormulaAggregatePlan + WorkCalendarLookup)"]
```

核心架构不变量：
1. **绝对运行时纯净**：`simplepoint-calculation` 唯一运行时依赖仅为 `org.antlr:antlr4-runtime:4.13.2`（由 Gradle `verifyStandaloneDependencies` 强制校验），无 Spring、JPA、HTTP、租户或反射依赖。
2. **唯一权威求值端**：浏览器端 `@simplepoint/calculation` **永不执行公式求值**，仅负责语法诊断、规范化打印、引用字段提取与不可变 AST 节点替换；所有计算结果必须由服务端 Java `FormulaEngine`（通过 `/calculations/preview` 或 `/records/preview` 及事务提交期）权威产出。
3. **语法跨端强一致**：Java 测试与前端测试共同执行同一份基准用例集 `simplepoint-calculation/src/test/resources/formula-syntax.tsv`，且 `verifyTypeScriptGrammar` 纳入 `./gradlew check` 阻断任何文法漂移。

---

## 二、DSL v1 语法、精度模型与安全边界

### 2.1 词法与优先级规则（`Calculation.g4`）
- **大小写规则**：函数名与 `TRUE`/`FALSE`/`NULL` 大小写不敏感；字段引用 `[fieldId]` 大小写敏感。前导 `=` 可选。
- **转义与字符集**：完整支持 Unicode；字符串使用双引号（内部双引号转义为 `""`）；字段名中 `]` 转义为 `]]`。
- **运算符优先级（由高到低）**：一元 `+`/`-` → 后缀 `%` → `^`（左结合）→ `*`/`/` → `+`/`-` → `&`（字符串拼接）→ 比较 `=`, `<>`, `<`, `<=`, `>`, `>=`；圆括号可覆盖优先级。
- **引用边界**：
  - 主表局部字段：`[fieldId]`
  - 主表聚合子表列：`SUM([detailId.fieldId])`
  - 子表引用主表字段：`[parent.fieldId]`
  - **显式拒绝子表互引**（防止隐式笛卡尔积或行匹配二义性）；不支持单元格区域、宏、正则、SQL 或网络访问。

### 2.2 数值精度与类型转换
- **高精度十进制运算**：核心采用 `BigDecimal` 与 `MathContext(38, RoundingMode.HALF_UP)`（38 位有效数字）；整数次幂（`-1000..1000`）与 `SQRT` 全程 `BigDecimal` 精确运算；三角/对数/指数与小数次幂使用 `StrictMath`。
- **类型强约束**：算术中 `null`/空串按 `0` 处理，布尔按 `1`/`0`；聚合忽略 `null`/空串（空 `SUM` 为 `0`，空 `AVERAGE` 抛 `DIV_ZERO`）；文本长度与切片严格按 **Unicode 码点数** 计数；`SEARCH` 执行大小写不敏感字面匹配（无通配符与正则）。
- **宿主打通适配（`ResultAdapter`）**：`FormulaAggregatePlan` 在每个计算字段产出后回调宿主 `ResultAdapter(scope, fieldId, value)` 校验存储小数位（如 APP 要求超出声明小数位必须显式使用 `ROUND` 而非静默截断）与值域；被 `ResultAdapter` 拒绝的字段错误不可被下游 `IFERROR` 吞掉。

### 2.3 资源与复杂度硬上限

| 维度 | 硬上限 |
| --- | --- |
| 表达式长度 / Token 数 / AST 节点数 / 嵌套深度 | `8,192` 字符 / `2,048` Token / `1,024` 节点 / `64` 层 |
| 单函数参数个数 / 单次结果字符串长度 / 单集合大小 | `256` 参数 / `65,536` UTF-16 单元 / `10,000` 项（仅 1 层） |
| 数值精度与标度 | 精度 `<= 128` 位，`|scale| <= 128` |
| 单次求值计算量预算 | `10,000` 步 / `100,000` 项访问 / `1,048,576` 累计字符 |
| 聚合执行计划（`FormulaAggregatePlan`） | 最多 `256` 个公式、`4,096` 输入字段、`32` 个子表作用域、`10,000` 总子表行、`100,000` 节点×行预算 |

---

## 三、完整 67 个标准函数参考（`StandardFunctions.java`）

每个内置函数均在 `function-acceptance.tsv` 具备固定时钟验收用例，由 `StandardFunctionsTest` 强制核验无遗漏：

| 分类 | 数量 | 函数清单 | 关键语义说明 |
| --- | ---: | --- | --- |
| **`LOGIC`** | 9 | `IF`, `IFERROR`, `AND`, `OR`, `NOT`, `ISBLANK`, `ISNUMBER`, `ISTEXT`, `COALESCE` | 懒求值参数避免执行未命中分支；`IFERROR` 仅捕获 `TYPE`/`DIV_ZERO`/`NUMBER_RANGE`/`DATE`/`NOT_FOUND`/`FORMAT`，绝不吞掉资源超限与配置错误 |
| **`AGGREGATE`** | 7 | `SUM`, `AVERAGE`, `MIN`, `MAX`, `COUNT`, `COUNTA`, `PRODUCT` | 支持主表对明细列 `[detailId.fieldId]` 汇总，自动跳过空值 |
| **`MATH`** | 17 | `ABS`, `SIGN`, `INT`, `ROUND`, `ROUNDUP`, `ROUNDDOWN`, `TRUNC`, `MOD`, `POWER`, `SQRT`, `PI`, `SIN`, `COS`, `TAN`, `EXP`, `LN`, `LOG10` | `ROUND` 系列支持指定小数位；除零与溢出显式抛 `DIV_ZERO` / `NUMBER_RANGE` |
| **`CONVERT`** | 5 | `VALUE`, `NUMBER`, `BOOLEAN`, `STRING`, `TEXT` | `TEXT` 支持 `0(.0{1,38})?%?` 及 `yyyy-mm-dd`、`yyyy/mm/dd`、`yyyy`、`mm`、`dd` |
| **`TEXT`** | 17 | `LEN`, `LOWER`, `UPPER`, `TRIM`, `CLEAN`, `EXACT`, `CONCAT`, `CONCATENATE`, `TEXTJOIN`, `LEFT`, `RIGHT`, `MID`, `REPT`, `SUBSTITUTE`, `REPLACE`, `FIND`, `SEARCH` | `EXACT` 区分大小写；普通 `=` 比较文本不区分大小写；码点安全切片 |
| **`DATE`** | 12 | `DATE`, `DATEVALUE`, `TODAY`, `NOW`, `YEAR`, `MONTH`, `DAY`, `DAYS`, `WEEKDAY`, `ISWORKDAY`, `NETWORKDAYS`, `WORKDAY` | `TODAY`/`NOW` 共享单次聚合求值时钟快照；`WEEKDAY` 支持返回类型 `1/2/3`；后 3 个函数深度集成平台工作日历 |

### 工作日历函数专项（`WorkCalendar` + `WorkCalendarLookup`）
- **`ISWORKDAY(date[, calendarCode])`**：判断指定日期在工作日历中是否为工作日（布尔值）。
- **`NETWORKDAYS(startDate, endDate[, calendarCode])`**：计算两个日期（含首尾）之间的有效工作日总数；支持反向日期返回负数；若可能为空日期，推荐使用标准防御写法：
  ```excel
  =IF(OR(ISBLANK([start_date]),ISBLANK([end_date])),0,NETWORKDAYS([start_date],[end_date],"CN_LEGAL"))
  ```
- **`WORKDAY(startDate, days[, calendarCode])`**：从起始日期偏移指定工作日数返回目标日期。
- **日历解析与覆盖优先级**：默认采用 `STANDARD`（周一至周五）；显式传入如 `"CN_LEGAL"` 时通过 `WorkCalendarDirectory` 解析（租户同名覆写优先于平台模板，调休上班日覆盖周末与节假日，法定假日覆盖常规工作日）；跨度上限 `36,600` 天、单日历覆盖日期上限 `5,000` 条；未找到指定编码显式抛 `NOT_FOUND`。

---

## 四、传递权限依赖与可视化公式编辑器

- **传递字段权限交集（`FormulaPlan.dependencies()`）**：引擎编译期展开所有条件分支（含空集合场景），返回每个计算字段的完整传递源字段集合；APP 与 DNA 据此在服务端对计算字段自动应用源字段中最严格的读取/隐藏权限策略，杜绝通过公式间接泄露 `HIDDEN` / `MASKED` 字段值。
- **独立可视化编辑器（`@simplepoint/calculation-editor`）**：
  - 零平台依赖受控组件，仅接收 `value`、字段目录、函数目录与 `onChange`。
  - 支持 **可视化积木模式**（拖拽/键盘插入、参数排序、撤销/重做历史）与 **纯文本表达式模式** 双向无缝切换；输入未完成的非法草稿文本时会原样保留并给出精确行列诊断（1-based line / 0-based column），绝不回退丢失用户输入。
