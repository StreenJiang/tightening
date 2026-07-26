# 物料码顺序校验 & 引擎生命周期修复

## 问题 1：物料码顺序校验

### 需求

**保存时：** task 级别物料码规则的 `seq` 必须从 1 开始紧密排列（1,2,3…），不能跳号或重复。

**运行时：**
- task 级别物料码：按 `seq` 顺序依次校验，跳号报"必须按顺序校验"
- bolt 级别物料码：不做顺序要求，anyMatch 即通过
- `validatePartsBarcode` 端点（任务激活前）：只校验 task 级别规则，排除 bolt 级别
- `validateBoltBarcode` 端点（任务激活后）：只校验 bolt 级别规则

**区分依据：**
- **保存时：** 校验对象为 DTO 顶层 `barcodeRules` 中的 MATERIAL_BARCODE 规则（bolt 内嵌的规则在 `sides[].bolts[].partsBarcode`，不参与此校验）
- **运行时：** 规则 ID 是否出现在 `BoltPartsBarcode` 表中。不在 = task 级别，在 = bolt 级别

**附带清理：** `BarCodeMatchingRule.partNumber` 字段无业务用途，删除（entity、DTO、DB 列、Flyway 迁移）。

### 设计

#### 1. 保存时 seq 序列校验

在 `TaskConfigValidator` 新增方法，校验顶层 `barcodeRules` 中的 MATERIAL_BARCODE 规则（从 `dto.getBarcodeRules()` 直接提取，不走 `collectAllBarcodeRules` 避免混入 bolt 内嵌规则）：

```
输入: List<BarCodeRuleDetailItem>（dto.getBarcodeRules() 过滤后）
1. 过滤 MATERIAL_BARCODE 类型 + ruleType == MATERIAL_BARCODE
2. 提取所有 seq，排序
3. 第一个必须为 1，后续每个必须是前一个 + 1
4. 不满足 → BusinessException("barcode.seq_not_sequential")
```

校验时机：`saveTask` 中在 `validator.validateBarcodeRules(result.rules())` 之前，直接用 `dto.getBarcodeRules()` 调用。

#### 2. BarcodeValidationService 拆分

**`validateTaskPartsCode(taskId, partsCode, alreadyMatchedCount)`**

```
1. 查询 task 所有 MATERIAL_BARCODE 规则，按 seq 排序（沿用现有的 orderByAsc(seq)）
2. 排除在 BoltPartsBarcode 中的规则（bolt 级别）→ 得到 task 级别规则
3. expectedSeq = alreadyMatchedCount + 1
4. 找出规则列表中 seq == expectedSeq 的规则
5. BarcodeMatcher.matches(该规则, partsCode) → 通过
6. 如果 partsCode 匹配了 seq > expectedSeq 的规则 → 抛 "barcode.must_validate_in_order"
7. 未匹配任何 task 级别规则 → 抛 "barcode.material_not_matched"
```

**`validateBoltPartsCode(taskId, partsCode)`**

```
1. 查询 task 所有 MATERIAL_BARCODE 规则
2. 只保留在 BoltPartsBarcode 中的规则（bolt 级别）
3. anyMatch → 通过 / 不通过
```

#### 3. Controller 调整

| 端点 | 调用 | 传参 |
|------|------|------|
| `validatePartsBarcode` | `validateTaskPartsCode(taskId, code, ctx.getPartsCodes().size())` | alreadyMatchedCount 来自已扫描数量 |
| `validateBoltBarcode` | `validateBoltPartsCode(taskId, code)` | 无需计数 |

`validatePartsBarcode` 的空值兜底：如果 `getPartsCodes()` 为 null，`alreadyMatchedCount` = 0。

#### 4. PartsBarCodeMatching 调整（TriggerCapability）

当前逻辑：遍历所有 partsCodes，每个必须 anyMatch 任意规则。

改为：只处理 task 级别规则，按 seq 顺序逐一核对：

```
1. 加载 task 级别规则（排除 BoltPartsBarcode 中的），按 seq 排序
2. 规则数量必须 = ctx.getPartsCodes().size()（不能少扫也不能多扫）
3. 按序：ctx.getPartsCodes()[i] 必须匹配 rules[i]
4. 不匹配 → 抛 BusinessException
```

#### 5. BoltPartsBarcodeService 新增查询

在 `BoltPartsBarcodeMapper` 新增方法，MyBatis `@Select` 注解三表 join：

```java
@Select("""
    <script>
    SELECT DISTINCT bpb.bar_code_matching_rule_id
    FROM bolt_parts_barcode bpb
    JOIN product_bolt pb ON bpb.product_bolt_id = pb.id AND pb.deleted = 0
    JOIN product_side ps ON pb.product_side_id = ps.id AND ps.deleted = 0
    WHERE ps.product_task_id = #{taskId}
      AND bpb.deleted = 0
    </script>
    """)
List<Long> findBoltBarcodeRuleIdsByTaskId(@Param("taskId") Long taskId);
```

Service 层包装为 `Set<Long>` 返回给调用方。走索引路径：`product_side.product_task_id` → `product_bolt.product_side_id` → `bolt_parts_barcode.product_bolt_id`。

#### 6. 删除 partNumber 字段

| 位置 | 操作 |
|------|------|
| `BarCodeMatchingRule.java` | 删除 `private String partNumber` |
| `BarCodeRuleDetailItem.java` | 删除 `private String partNumber` |
| DB `bar_code_matching_rule` | Flyway 迁移 DROP COLUMN `part_number` |

#### 7. 新增 i18n key

```properties
barcode.must_validate_in_order=必须按顺序校验物料码
barcode.seq_not_sequential=物料码序号必须从1开始紧密排列
```

### 影响范围

| 文件 | 改动 |
|------|------|
| `TaskConfigValidator` | 新增 `validateSeqSequence(List<BarCodeMatchingRule>)` |
| `ProductTaskService.saveTask` | 调用新校验方法 |
| `BarcodeValidationService` | 拆分 `validateTaskPartsCode` / `validateBoltPartsCode`，注入 `BoltPartsBarcodeService` |
| `BoltPartsBarcodeMapper` | 新增 `findBoltBarcodeRuleIdsByTaskId` |
| `BoltPartsBarcodeService` | 新增 `findBoltBarcodeRuleIds(Long taskId)` 包装 Mapper 调用 |
| `TaskLifecycleController` | `validatePartsBarcode` 传 alreadyMatchedCount；`validateBoltBarcode` 调用 bolt 方法 |
| `PartsBarCodeMatching` | 按序校验 + 排除 bolt 规则，注入 `BoltPartsBarcodeService` |
| `LifecycleEngineFactory.createEngine` | `PartsBarCodeMatching` 构造传参新增 |
| `BarCodeMatchingRule` | 删除 `partNumber` 字段 |
| `BarCodeRuleDetailItem` | 删除 `partNumber` 字段 |
| Flyway 迁移 | 新增 V1.0.24 DROP COLUMN `part_number` |
| `messages.properties` / `messages_en.properties` | 新增 2 个 key |

---

## 问题 2：引擎生命周期修复

### 根因

`handleTriggerRequest` 中 `cmd.partsCodes()` 与 `ctx.getPartsCodes()` 的 `Objects.equals` 比较是脆弱的耦合点。前端 trigger 请求回传的 partsCodes 与 context 中通过 `validatePartsBarcode` 逐条添加的列表可能不一致 → `BusinessException` → `handleActorCrash` → `Faulted` → `handleFaulted` → `faultPipeline` → `onFaulted` → **`cleanup(taskId)`**。引擎从 `activeEngines` 中被静默移除，前端看到任务"已激活"但实际已死。

### 设计

#### 1. TriggerRequest 精简为无参信号

`InboundCommand.TriggerRequest` 去掉 `productCode` 和 `partsCodes` 字段：

```java
// Before
record TriggerRequest(@Nullable String productCode, @Nullable List<String> partsCodes)
    implements InboundCommand {}

// After
record TriggerRequest() implements InboundCommand {}
```

`handleTriggerRequest` 中移除两句 `Objects.equals` 比较（line 135-141）。二次校验由 `executeTriggerPipeline`（`ProductBarCodeCheck` + `PartsBarCodeMatching`）基于 context 已有数据完成。

#### 2. startEngine 精简签名

```java
// Before
public void startEngine(Long taskId, String productCode, List<String> partsCodes)

// After
public void startEngine(Long taskId)
```

内部 `postMessage` 改为 `new InboundCommand.TriggerRequest()`（无参）。

#### 3. Controller trigger 端点

```java
@PostMapping("/{id}/trigger")
public ResponseEntity<ApiResponse<String>> trigger(@PathVariable Long id) {
    if (orchestrator.getActiveEngine(id).isEmpty()) {
        throw BusinessException.of("task.engine_not_created");
    }
    orchestrator.startEngine(id);
    return ResponseEntity.ok().body(ApiResponse.ok("trigger request accepted"));
}
```

`TriggerRequestDto` 删除（不再使用）。

#### 4. 故障后保留引擎引用

`onFaulted` 回调**不再调用 `cleanup(taskId)`**，仅记录日志。引擎保留在 `activeEngines` 中，status/interrupt 端点可查询到故障状态：

```java
// Before
engine.onFaulted(reason -> {
    cleanup(taskId);
    log.warn("Task {} trigger faulted: {}", taskId, reason);
});

// After
engine.onFaulted(reason -> {
    log.warn("Task {} faulted: {}", taskId, reason);
});
```

引擎清理的唯一入口是 `resetEngine(taskId)`（下次 `validateProductBarcode` 重扫时触发）。

#### 5. status 端点感知故障

`getTaskStatus` 已有 `engine.isAlive()` 检查 —— 故障后 `alive = false`，status 原本返回 `"finished"`。需要增加对故障状态的识别。**注意：** 判断条件必须用 `SubState.FAULTED` 而非 `Stage.FINALIZATION`——正常完成的管道终点也在 `FINALIZATION` 阶段（`FINALIZATION/EXPORTING`），用 `Stage` 会把正常完成误判为故障：

```java
String status;
if (engine.isAlive()) {
    status = "running";
} else if (ctx != null && ctx.getCurrentSubState() == SubState.FAULTED) {
    status = "faulted";
} else {
    status = "finished";
}
```

### 影响范围

| 文件 | 改动 |
|------|------|
| `InboundCommand.TriggerRequest` | 去掉所有字段，变为无参 record |
| `LifecycleEngine.handleTriggerRequest` | 移除 productCode/partsCodes 比较（line 135-141） |
| `TaskOrchestrator.startEngine` | 签名改为 `(Long taskId)`，内部不再传参 |
| `TaskOrchestrator.startEngine` | 签名改为 `(Long taskId)`，内部不再传参 |
| `TaskOrchestrator.trigger` | 适配 `startEngine` 新签名（仅测试调用） |
| `TaskOrchestrator.createEngine` | `onFaulted` 回调移除 `cleanup(taskId)` 调用 |
| `TaskLifecycleController.trigger` | 签名去参，移除 `@RequestBody` |
| `TaskLifecycleController.getTaskStatus` | 增加 `faulted` 状态识别 |
| `TriggerRequestDto` | 删除（不再使用） |
| `LifecycleEngineTest` | `new TriggerRequest(null, null)` → `new TriggerRequest()` |
| `LifecycleEngineFactoryTest` | 同上 |
