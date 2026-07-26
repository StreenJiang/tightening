# Controller 异常处理全面加固 — 实现计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 修复 5 个异常处理漏洞，确保所有 controller 接口对可预期的错误返回具体 errorCode 而非通用 common.error。

**Architecture:** 手术式修改 6 个文件——源头修复（将非 BusinessException 转为 BusinessException）+ 补齐 onFaulted 清理 + controller 层加 null check。不改动 GlobalExceptionHandler。

**Tech Stack:** Java 21, Spring Boot 3.5.10, 无需新增依赖

## Global Constraints

- 手术式修改：只改问题相关代码，不碰相邻逻辑
- 匹配现有代码风格（Lombok、`@Slf4j`、日志级别约定）
- 所有类型通过 import 导入，方法体内不用全限定类名
- i18n key 同步更新 messages.properties（中文）和 messages_en.properties（英文）
- 修改后 mvn compile 通过

---

### Task 1: LifecycleEngine — BusinessException + started 重置

**Files:**
- Modify: `src/main/java/com/tightening/lifecycle/LifecycleEngine.java:510-513` (start 方法)
- Modify: `src/main/java/com/tightening/lifecycle/LifecycleEngine.java:556-560` (shutdown 方法)

**Interfaces:**
- Consumes: `BusinessException`（已在 L11 导入）
- Produces: `start()` 抛 `BusinessException.conflict("task.engine_already_started")` 替代 `IllegalStateException`；`shutdown()` 额外重置 `this.started = false`

- [ ] **Step 1: 修改 `start()` — IllegalStateException → BusinessException**

`src/main/java/com/tightening/lifecycle/LifecycleEngine.java:511-513`：

```java
public void start(TaskContext ctx) {
    if (started) {
        throw new BusinessException(HttpStatus.CONFLICT, "task.engine_already_started");
    }
```

`BusinessException` 已在 L11 导入，无需新增 import。

- [ ] **Step 2: 修改 `shutdown()` — 加 started 重置**

`src/main/java/com/tightening/lifecycle/LifecycleEngine.java:556-560`：

```java
void shutdown() {
    alive = false;
    this.started = false;
    stopMonitorTicks();
    if (actorThread != null) actorThread.interrupt();
}
```

- [ ] **Step 3: 编译验证**

```bash
mvn compile -q
```

预期：编译通过。

---

### Task 2: TaskOrchestrator — onFaulted cleanup + startEngine BusinessException

**Files:**
- Modify: `src/main/java/com/tightening/lifecycle/TaskOrchestrator.java:96-98` (onFaulted 回调)
- Modify: `src/main/java/com/tightening/lifecycle/TaskOrchestrator.java:112-117` (startEngine 方法)
- Modify: `src/main/java/com/tightening/lifecycle/TaskOrchestrator.java:1-17` (新增 import)

**Interfaces:**
- Consumes: `BusinessException`（需新增 import）
- Produces: `startEngine()` 抛 `BusinessException.of("task.engine_not_created")`；`onFaulted` 回调追加 `cleanup(taskId)`

- [ ] **Step 1: 新增 import**

`src/main/java/com/tightening/lifecycle/TaskOrchestrator.java` 头部 import 区新增：

```java
import com.tightening.i18n.BusinessException;
```

- [ ] **Step 2: onFaulted 回调加 cleanup**

`src/main/java/com/tightening/lifecycle/TaskOrchestrator.java:96-98`：

```java
engine.onFaulted(reason -> {
    log.warn("Task {} faulted: {}", taskId, reason);
    cleanup(taskId);
});
```

- [ ] **Step 3: startEngine — IllegalStateException → BusinessException**

`src/main/java/com/tightening/lifecycle/TaskOrchestrator.java:112-117`：

```java
public void startEngine(Long taskId) {
    LifecycleEngine engine = activeEngines.get(taskId);
    if (engine == null) {
        throw BusinessException.of("task.engine_not_created");
    }
    engine.start(engine.getContext());
    engine.postMessage(new InboundCommand.TriggerRequest());
    log.info("Task {} trigger posted", taskId);
}
```

- [ ] **Step 4: 编译验证**

```bash
mvn compile -q
```

预期：编译通过。

---

### Task 3: TaskLifecycleController — validateProductBarcode 提前校验 task 存在性

**Files:**
- Modify: `src/main/java/com/tightening/controller/TaskLifecycleController.java:30-50` (validateProductBarcode 方法)

**Interfaces:**
- Consumes: `taskService.getById(Long)` 返回 `ProductTask` 或 null
- Produces: task 不存在时抛 `BusinessException.notFound("task.not_found")`

- [ ] **Step 1: 提前 task 校验 + 复用变量**

`src/main/java/com/tightening/controller/TaskLifecycleController.java:30-50`：

```java
@PostMapping("/{id}/validate-product-barcode")
public ResponseEntity<ApiResponse<BarcodeValidationResult>> validateProductBarcode(
        @PathVariable Long id,
        @RequestBody ValidateProductBarcodeRequest req) {
    ProductTask task = taskService.getById(id);
    if (task == null) throw BusinessException.notFound("task.not_found");
    var result = barcodeService.validateProductCode(id, req.productCode());
    if (result.matched()) {
        // 产品码重扫时废弃旧 engine，创建新的
        orchestrator.resetEngine(id);
        List<ProductBolt> bolts = boltService.listByTaskId(id);
        if (orchestrator.createEngine(task, bolts, req.productCode(), null) == null) {
            throw BusinessException.conflict("task.already_active");
        }
        return ResponseEntity.ok(ApiResponse.ok(BarcodeValidationResult.matched()));
    }
    if (result.suggestedTaskId() != null) {
        return ResponseEntity.ok(ApiResponse.ok(
                BarcodeValidationResult.wrongTask(result.suggestedTaskId())));
    }
    return ResponseEntity.ok(ApiResponse.ok(BarcodeValidationResult.notMatched()));
}
```

关键变更：
- 第 1-2 行：`taskService.getById(id)` + null check 移到 barcode 校验之前
- `orchestrator.createEngine(task, ...)` 复用上面取到的 `task`，删除内联的 `taskService.getById(id)` 调用
- `task.not_found` 是已有 i18n key，无需新增
- `BusinessException` 已在 L8 导入，无需新增 import

- [ ] **Step 2: 编译验证**

```bash
mvn compile -q
```

预期：编译通过。

---

### Task 4: UserAccountInfoController — getUserById null check

**Files:**
- Modify: `src/main/java/com/tightening/controller/UserAccountInfoController.java:1-13` (新增 import)
- Modify: `src/main/java/com/tightening/controller/UserAccountInfoController.java:29-32` (getUserById 方法)

**Interfaces:**
- Consumes: `userAccountInfoService.getUserById(Long)` 返回 `UserAccountInfoDTO` 或 null
- Produces: 用户不存在时抛 `BusinessException.notFound("user.not_found")`

- [ ] **Step 1: 新增 import**

`src/main/java/com/tightening/controller/UserAccountInfoController.java` 头部 import 区新增：

```java
import com.tightening.i18n.BusinessException;
```

- [ ] **Step 2: getUserById 加 null check**

`src/main/java/com/tightening/controller/UserAccountInfoController.java:29-32`：

```java
@GetMapping("/{id}")
public ResponseEntity<ApiResponse<UserAccountInfoDTO>> getUserById(@PathVariable Long id) {
    UserAccountInfoDTO dto = userAccountInfoService.getUserById(id);
    if (dto == null) throw BusinessException.notFound("user.not_found");
    return ResponseEntity.ok(ApiResponse.ok(dto));
}
```

- [ ] **Step 3: 编译验证**

```bash
mvn compile -q
```

预期：编译通过。

---

### Task 5: i18n — 新增 2 个 message key

**Files:**
- Modify: `src/main/resources/i18n/messages.properties` — 在 `# 任务` 段新增 1 个 key + 在文件末尾新增 `# 用户` 段
- Modify: `src/main/resources/i18n/messages_en.properties` — 同上

**Interfaces:**
- Produces: `task.engine_already_started` 和 `user.not_found` 两个 i18n key 在中英文文件中可用

- [ ] **Step 1: messages.properties 新增 key**

`src/main/resources/i18n/messages.properties`，在 `task.trigger_validation_failed` 之后插入：

```
task.engine_already_started=引擎已启动，请勿重复操作
```

在文件末尾追加：

```
# 用户
user.not_found=用户不存在
```

- [ ] **Step 2: messages_en.properties 新增 key**

`src/main/resources/i18n/messages_en.properties`，在 `task.trigger_validation_failed` 之后插入：

```
task.engine_already_started=Engine already started, do not repeat the operation
```

在文件末尾追加：

```
# User
user.not_found=User not found
```

- [ ] **Step 3: 编译验证**

```bash
mvn compile -q
```

预期：编译通过（i18n 文件不参与编译，但确认无格式错误）。

---

### Task 6: 全量编译 + 验收

**Files:**
- 无修改，验证前面 5 个 task 的改动集成正确

- [ ] **Step 1: 全量编译**

```bash
mvn compile
```

预期：BUILD SUCCESS。

- [ ] **Step 2: 运行现有测试**

```bash
mvn test
```

预期：所有已有测试通过，无回归。

- [ ] **Step 3: 验收检查**

对照 spec 验收标准逐条确认：

| # | 验收条件 | 验证方式 |
|---|---|---|
| 1 | trigger 双点 → `task.engine_already_started` | 启动服务，POST trigger 两次，第二次返回 409 + 该 errorCode |
| 2 | interrupt → 重扫 → trigger 正常工作 | POST interrupt → 等 fault → POST validate-product-barcode → POST trigger → 成功 |
| 3 | `GET /api/users/99999` → `user.not_found` | curl 不存在用户，返回 404 + 该 errorCode |
| 4 | `POST /api/tasks/99999/validate-product-barcode` → `task.not_found` | curl 不存在 task，返回 404 + 该 errorCode |
| 5 | `GET /api/tasks/1/status` 无引擎 → idle | curl 无活跃引擎的 task，返回 status=idle |
| 6 | 现有功能不受影响 | saveTask 正常，条码校验正常 |
