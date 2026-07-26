# Controller 异常处理全面加固

## 背景

当前所有 controller 的 REST 接口统一返回 `ApiResponse {code, errorCode, message, data}`。
`GlobalExceptionHandler` 对 `BusinessException` 和 `DuplicateKeyException` 做了处理，
但部分接口调用链中抛出的 `IllegalStateException`、`IllegalArgumentException`、NPE
等未被转为业务异常，落入 `handleUnknown` 返回通用 `common.error`（"操作失败"），
前端无法区分具体错误。

## 审计范围

6 个 controller，23 个接口。发现 5 个需要修复的问题。

## 问题清单

### P0: trigger 双点/重激活 → "操作失败"

- **文件:** `LifecycleEngine.java:512`
- **现状:** `start()` 检查 `started` 标志，为 true 时抛 `IllegalStateException("Engine already started")`
- **影响:** 用户双点 trigger、或 interrupt 后重新扫码触发时，异常落入 `handleUnknown` → `common.error`
- **根因:** (a) `shutdown()` 未重置 `started` (b) `onFaulted` 回调未清理 `activeEngines` (c) 异常类型不对

### P1: interrupt 后 engine 未被清理

- **文件:** `TaskOrchestrator.java:96-98`
- **现状:** `createEngine()` 中 `onFaulted` 回调仅记录日志，不调用 `cleanup(taskId)`
- **对比:** `onCompleted` 回调正确调用了 `cleanup(taskId)`
- **影响:** 死掉的 engine 留在 `activeEngines`，后续操作失败

### P2: startEngine 竞态条件

- **文件:** `TaskOrchestrator.java:115`
- **现状:** `startEngine()` 中 `engine == null` 时抛 `IllegalStateException("No engine for task")`
- **影响:** 竞态场景下 controller 检查通过但 engine 被并发移除 → `common.error`

### P3: 用户不存在 → NPE

- **文件:** `UserAccountInfoController.java:31`
- **现状:** `getById(id)` 返回 null → `BeanUtils.copyProperties(null, dto)` → NPE
- **影响:** 请求不存在的用户 ID → `common.error`

### P4: 不存在的 task 扫产品码 → 错误返回 MATCHED + 后续 NPE

- **文件:** `TaskLifecycleController.java:34` + `BarcodeValidationService.java:33`
- **现状:** `validateProductCode()` — task 不存在时 rules 为空 → `rules.isEmpty()` → 返回 `matchedOk()`。Controller 拿到 matched 后调用 `taskService.getById(id)` 返回 null → `createEngine(null, ...)` 内部 `task.getId()` NPE
- **影响:** 用不存在的 task ID 扫产品码 → `common.error`，且语义错误（把"task 不存在"当"码匹配成功"）

## 修复方案

### 分层策略

```
Controller → 只抛 BusinessException（或由 GlobalExceptionHandler 兜底）
Service/Lifecycle → 业务异常统一用 BusinessException
GlobalExceptionHandler → 三层兜底：
  1. BusinessException → 直接透传 errorCode + httpStatus
  2. DuplicateKeyException → CONFLICT
  3. Exception → 最终兜底（记日志，返 common.error）
```

### 改动详情

#### 1. LifecycleEngine.java

**`shutdown()` — 加一行，重置 started 标志:**

```java
void shutdown() {
    alive = false;
    this.started = false;   // ← 新增
    stopMonitorTicks();
    if (actorThread != null) actorThread.interrupt();
}
```

**`start()` — IllegalStateException → BusinessException:**

```java
public void start(TaskContext ctx) {
    if (started) {
        throw BusinessException.conflict("task.engine_already_started");  // ← 改
    }
    // ... 其余不变
}
```

无需新增 import（`BusinessException` 已在 L11 导入）。

#### 2. TaskOrchestrator.java

**`startEngine()` — IllegalStateException → BusinessException:**

```java
public void startEngine(Long taskId) {
    LifecycleEngine engine = activeEngines.get(taskId);
    if (engine == null) {
        throw BusinessException.of("task.engine_not_created");  // ← 改，复用已有 i18n key
    }
    // ... 其余不变
}
```

新增 import: `com.tightening.i18n.BusinessException`。

**`createEngine()` — onFaulted 回调加 cleanup:**

```java
engine.onFaulted(reason -> {
    log.warn("Task {} faulted: {}", taskId, reason);
    cleanup(taskId);  // ← 新增
});
```

#### 3. UserAccountInfoController.java

**`getUserById()` — 加 null check:**

```java
@GetMapping("/{id}")
public ResponseEntity<ApiResponse<UserAccountInfoDTO>> getUserById(@PathVariable Long id) {
    UserAccountInfoDTO dto = userAccountInfoService.getUserById(id);
    if (dto == null) {                                            // ← 新增
        throw BusinessException.notFound("user.not_found");       // ← 新增
    }                                                              // ← 新增
    return ResponseEntity.ok(ApiResponse.ok(dto));
}
```

新增 import: `com.tightening.i18n.BusinessException`。

#### 4. TaskLifecycleController.java

**`validateProductBarcode()` — 提前校验 task 存在性:**

```java
@PostMapping("/{id}/validate-product-barcode")
public ResponseEntity<ApiResponse<BarcodeValidationResult>> validateProductBarcode(
        @PathVariable Long id,
        @RequestBody ValidateProductBarcodeRequest req) {
    ProductTask task = taskService.getById(id);               // ← 新增，移到 barcode 校验之前
    if (task == null) throw BusinessException.notFound("task.not_found");  // ← 新增
    var result = barcodeService.validateProductCode(id, req.productCode());
    if (result.matched()) {
        orchestrator.resetEngine(id);
        // 复用上面取到的 task，不需要再 getById
        List<ProductBolt> bolts = boltService.listByTaskId(id);
        if (orchestrator.createEngine(task, bolts, req.productCode(), null) == null) {
            throw BusinessException.conflict("task.already_active");
        }
        return ResponseEntity.ok(ApiResponse.ok(BarcodeValidationResult.matched()));
    }
    // ... 其余不变
}
```

`task.not_found` 是已有 i18n key（中文"任务不存在"），无需新增。无需新增 import（`BusinessException` 已导入）。

#### 5. i18n 新增 key

**messages.properties（中文）:**
```
task.engine_already_started=引擎已启动，请勿重复操作
user.not_found=用户不存在
```

**messages_en.properties（英文）:**
```
task.engine_already_started=Engine already started, do not repeat the operation
user.not_found=User not found
```

## 改动文件汇总

| 文件 | 改动类型 |
|---|---|
| `LifecycleEngine.java` | 修改：`start()` 异常类型 + `shutdown()` 重置标志 |
| `TaskOrchestrator.java` | 修改：`startEngine()` 异常类型 + `onFaulted` 加 cleanup + 新增 import |
| `TaskLifecycleController.java` | 修改：`validateProductBarcode()` 提前校验 task 存在性 |
| `UserAccountInfoController.java` | 修改：`getUserById()` 加 null check + 新增 import |
| `messages.properties` | 新增：2 个 i18n key |
| `messages_en.properties` | 新增：2 个 i18n key |

## 验收标准

1. trigger 双点 → 返回 `{code:409, errorCode:"task.engine_already_started", message:"引擎已启动，请勿重复操作"}`
2. interrupt → 重新扫码 + trigger → 正常工作（不再报 "already started"）
3. `GET /api/users/99999`（不存在的用户）→ 返回 `{code:404, errorCode:"user.not_found", message:"用户不存在"}`
4. `POST /api/tasks/99999/validate-product-barcode`（不存在的 task）→ 返回 `{code:404, errorCode:"task.not_found", message:"任务不存在"}`
5. `GET /api/tasks/1/status`（无活跃引擎）→ 返回 idle 状态（不变）
6. 现有功能不受影响（saveTask 正常创建/更新，条码校验正常）
