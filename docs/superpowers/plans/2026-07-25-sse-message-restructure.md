# SSE 消息重构实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 重构 SSE 消息协议：新增 bolt:state / task:state 替代 tightening:data / task:control / workplace:status，删除 WorkplaceStatusService 和 WorkplaceStatus。

**Architecture:** 所有 workplace SSE 消息统一为两种类型——`bolt:state`（螺栓状态 PENDING→TIGHTENING→OK/NG）和 `task:state`（activated / tool_disabled / tool_enabled / completed_ok / completed_ng / faulted）。LockStateMonitor 直接发送 SSE 并内部去重。LifecycleEngine 在管道各节点发送对应事件。

**Tech Stack:** Java 21, Spring Boot, SSE (SseEmitter), JUnit 5 + AssertJ + Mockito

## Global Constraints

- 遵循 CONTEXT.md 术语：LockReason（不是 LockMsg），lockReasons（不是 lockMsgs）
- 删除的类要同步删除测试文件
- 禁止全限定类名，所有类型通过 import 导入
- SSE 消息 key 为 camelCase
- ts 字段用 `LocalDateTime.now().toString()`

---

### Task 1: SseEvents 常量更新

**Files:**
- Modify: `src/main/java/com/tightening/constant/SseEvents.java`

**Interfaces:**
- Produces: `SseEvents.BOLT_STATE = "bolt:state"`, `SseEvents.TASK_STATE = "task:state"`

- [ ] **Step 1: 替换 SseEvents 常量**

```java
package com.tightening.constant;

/** SSE 事件类型常量。 */
public final class SseEvents {
    private SseEvents() {}

    public static final String TASK_STATE = "task:state";
    public static final String BOLT_STATE = "bolt:state";
    public static final String CURVE_DATA = "curve:data";
    public static final String DEVICE_STATUS = "device:status";
}
```

- [ ] **Step 2: 编译验证**

Run: `mvn compile -q`
Expected: 常量引用的编译错误（TaskOrchestrator、LifecycleEngine、LockStateMonitor 等引用了旧常量），后续任务逐步修复。

- [ ] **Step 3: 提交**

```bash
git add src/main/java/com/tightening/constant/SseEvents.java
git commit -m "refactor: replace SSE event constants with bolt:state and task:state"
```

---

### Task 2: LockReason 重命名与新增

**Files:**
- Modify: `src/main/java/com/tightening/constant/LockReason.java`
- Modify: `src/test/java/com/tightening/constant/LockReasonTest.java`
- Modify: `src/main/java/com/tightening/lifecycle/capability/SendArrangerSignal.java`

**Interfaces:**
- Consumes: `LockReason.SCREW_FEEDING`（替代 ARRANGER_POSITIONING，key `"screwFeeding"`），`LockReason.TOOL_NOT_IN_POSITION`（key `"toolNotInPosition"`）
- Produces: `LockReason.values()` 现为 6 个

- [ ] **Step 1: 修改 LockReason 枚举**

```java
package com.tightening.constant;

import lombok.Getter;

@Getter
public enum LockReason {
    PSET_SENDING("pSetSending"),
    SCREW_FEEDING("screwFeeding"),
    SOCKET_SELECTING("socketSelecting"),
    BARCODE_REQUIRED("barcodeRequired"),
    ADMIN_CONFIRM("adminConfirm"),
    TOOL_NOT_IN_POSITION("toolNotInPosition");

    private final String key;

    LockReason(String key) {
        this.key = key;
    }
}
```

- [ ] **Step 2: 更新 LockReasonTest**

```java
package com.tightening.constant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LockReasonTest {

    @Test
    @DisplayName("每个 LockReason 应有非空的 key")
    void shouldHaveNonEmptyKey() {
        for (LockReason reason : LockReason.values()) {
            assertThat(reason.getKey()).isNotBlank();
        }
    }

    @Test
    @DisplayName("应包含 6 个枚举值")
    void shouldHaveSixValues() {
        assertThat(LockReason.values()).hasSize(6);
    }

    @Test
    @DisplayName("SCREW_FEEDING key 应为 screwFeeding")
    void screwFeedingKeyShouldBeCorrect() {
        assertThat(LockReason.SCREW_FEEDING.getKey()).isEqualTo("screwFeeding");
    }

    @Test
    @DisplayName("TOOL_NOT_IN_POSITION key 应为 toolNotInPosition")
    void toolNotInPositionKeyShouldBeCorrect() {
        assertThat(LockReason.TOOL_NOT_IN_POSITION.getKey()).isEqualTo("toolNotInPosition");
    }
}
```

- [ ] **Step 3: 运行 LockReasonTest 验证失败**

Run: `mvn test -pl . -Dtest=LockReasonTest -q`
Expected: 编译通过，但 `shouldHaveFiveValues` 断言失败（现在 6 个值）。

- [ ] **Step 4: 更新 SendArrangerSignal 中的 LockReason 引用**

`SendArrangerSignal.java` 第 43、57 行的 `LockReason.ARRANGER_POSITIONING` 改为 `LockReason.SCREW_FEEDING`：

```java
// 第 43 行附近
ctx.getLockReasons().add(LockReason.SCREW_FEEDING);

// 第 57 行附近
ctx.getLockReasons().remove(LockReason.SCREW_FEEDING);
```

- [ ] **Step 5: 运行完整测试确认 LockReason 变更正确**

Run: `mvn test -pl . -Dtest=LockReasonTest -q`
Expected: PASS

- [ ] **Step 6: 提交**

```bash
git add src/main/java/com/tightening/constant/LockReason.java \
        src/test/java/com/tightening/constant/LockReasonTest.java \
        src/main/java/com/tightening/lifecycle/capability/SendArrangerSignal.java
git commit -m "refactor: rename ARRANGER_POSITIONING to SCREW_FEEDING, add TOOL_NOT_IN_POSITION"
```

---

### Task 3: 删除 WorkplaceStatus 和 WorkplaceStatusService

**Files:**
- Delete: `src/main/java/com/tightening/constant/WorkplaceStatus.java`
- Delete: `src/test/java/com/tightening/constant/WorkplaceStatusTest.java`
- Delete: `src/main/java/com/tightening/service/WorkplaceStatusService.java`
- Delete: `src/test/java/com/tightening/service/WorkplaceStatusServiceTest.java`

**Interfaces:**
- Consumes: 无（这些文件被后续任务中重写的 LockStateMonitor 和 LifecycleEngine 引用）

- [ ] **Step 1: 删除 4 个文件**

Run:
```bash
rm src/main/java/com/tightening/constant/WorkplaceStatus.java
rm src/test/java/com/tightening/constant/WorkplaceStatusTest.java
rm src/main/java/com/tightening/service/WorkplaceStatusService.java
rm src/test/java/com/tightening/service/WorkplaceStatusServiceTest.java
```

- [ ] **Step 2: 提交**

```bash
git add -u
git commit -m "refactor: remove WorkplaceStatus enum and WorkplaceStatusService"
```

---

### Task 4: LockStateMonitor 重写 — 注入 SseService + 内部去重

**Files:**
- Modify: `src/main/java/com/tightening/lifecycle/monitor/LockStateMonitor.java`
- Modify: `src/test/java/com/tightening/lifecycle/monitor/LockStateMonitorTest.java`

**Interfaces:**
- Consumes: `SseService.emitWorkplace(String type, Object data)`
- Produces: SSE `task:state` 消息 `tool_disabled`（lockReasons 非空且内容变化时）、`tool_enabled`（lockReasons 变空时）

- [ ] **Step 1: 重写 LockStateMonitor 实现**

```java
package com.tightening.lifecycle.monitor;

import com.tightening.constant.LockReason;
import com.tightening.constant.SseEvents;
import com.tightening.device.contract.ITool;
import com.tightening.lifecycle.TaskContext;
import com.tightening.service.SseService;
import lombok.extern.slf4j.Slf4j;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
public class LockStateMonitor implements PersistentMonitor {

    private final SseService sseService;
    private volatile Set<String> lastSentLockReasons = Set.of();

    public LockStateMonitor(SseService sseService) {
        this.sseService = sseService;
    }

    @Override
    public long intervalMs() {
        return 50;
    }

    @Override
    public void execute(TaskContext ctx) {
        if (ctx.isBoltUnlockOverride()) {
            return;
        }

        boolean shouldLock = !ctx.getLockReasons().isEmpty();
        Set<String> currentReasons = toKeySet(ctx.getLockReasons());

        for (ITool tool : ctx.getDeviceRegistry().values()) {
            boolean currentlyLocked = !tool.isUnlocked();
            if (shouldLock == currentlyLocked) {
                // 硬件状态已匹配，但 lockReasons 集合内容可能变了需要推 SSE
                if (shouldLock && !currentReasons.equals(lastSentLockReasons)) {
                    emitToolDisabled(currentReasons);
                }
                continue;
            }

            if (shouldLock) {
                tool.sendLock();
                emitToolDisabled(currentReasons);
                log.debug("LockStateMonitor: lock — reasons: {}", ctx.getLockReasons());
            } else {
                tool.sendUnlock();
                emitToolEnabled();
                log.debug("LockStateMonitor: unlock");
            }
        }
    }

    private void emitToolDisabled(Set<String> reasons) {
        lastSentLockReasons = reasons;
        sseService.emitWorkplace(SseEvents.TASK_STATE, Map.of(
            "status", "tool_disabled",
            "lockReasons", reasons,
            "ts", LocalDateTime.now().toString()
        ));
    }

    private void emitToolEnabled() {
        lastSentLockReasons = Set.of();
        sseService.emitWorkplace(SseEvents.TASK_STATE, Map.of(
            "status", "tool_enabled",
            "ts", LocalDateTime.now().toString()
        ));
    }

    private static Set<String> toKeySet(Set<LockReason> reasons) {
        return reasons.stream()
            .map(LockReason::getKey)
            .collect(Collectors.toSet());
    }
}
```

- [ ] **Step 2: 重写 LockStateMonitorTest**

```java
package com.tightening.lifecycle.monitor;

import com.tightening.constant.LockReason;
import com.tightening.constant.SseEvents;
import com.tightening.device.contract.ITool;
import com.tightening.lifecycle.TaskContext;
import com.tightening.service.SseService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@DisplayName("LockStateMonitor")
class LockStateMonitorTest {

    private SseService sseService;
    private LockStateMonitor monitor;
    private ITool tool;

    @BeforeEach
    void setUp() {
        sseService = mock(SseService.class);
        monitor = new LockStateMonitor(sseService);
        tool = mock(ITool.class);
    }

    @Test
    @DisplayName("intervalMs 应为 50ms")
    void shouldReturn50msInterval() {
        assertThat(monitor.intervalMs()).isEqualTo(50);
    }

    @Test
    @DisplayName("lockReasons 非空 + tool 已 unlock → 应发送 lock 并推送 tool_disabled")
    void shouldLockWhenReasonsNotEmptyAndToolUnlocked() {
        var ctx = ctxWithTool(tool);
        ctx.getLockReasons().add(LockReason.PSET_SENDING);
        when(tool.isUnlocked()).thenReturn(true);

        monitor.execute(ctx);

        verify(tool, times(1)).sendLock();
        verify(sseService, times(1)).emitWorkplace(
                eq(SseEvents.TASK_STATE), any());
    }

    @Test
    @DisplayName("lockReasons 为空 + tool 已 lock → 应发送 unlock 并推送 tool_enabled")
    void shouldUnlockWhenReasonsEmptyAndToolLocked() {
        var ctx = ctxWithTool(tool);
        when(tool.isUnlocked()).thenReturn(false);

        monitor.execute(ctx);

        verify(tool, times(1)).sendUnlock();
        verify(sseService, times(1)).emitWorkplace(
                eq(SseEvents.TASK_STATE), any());
    }

    @Test
    @DisplayName("boltUnlockOverride 为 true → 跳过所有逻辑")
    void shouldSkipWhenBoltUnlockOverrideTrue() {
        var ctx = ctxWithTool(tool);
        ctx.setBoltUnlockOverride(true);
        ctx.getLockReasons().add(LockReason.PSET_SENDING);

        monitor.execute(ctx);

        verify(tool, never()).sendLock();
        verify(tool, never()).sendUnlock();
        verify(sseService, never()).emitWorkplace(any(), any());
    }

    @Test
    @DisplayName("状态已匹配 + lockReasons 内容未变 → 不重复发 SSE")
    void shouldNotRedundantSendSse() {
        var ctx = ctxWithTool(tool);
        ctx.getLockReasons().add(LockReason.ADMIN_CONFIRM);
        when(tool.isUnlocked()).thenReturn(false);  // already locked

        monitor.execute(ctx);

        verify(tool, never()).sendLock();
        verify(tool, never()).sendUnlock();
        verify(sseService, never()).emitWorkplace(any(), any());
    }

    @Test
    @DisplayName("lockReasons 内容变化 → 即使工具已 lock 也要重推 tool_disabled")
    void shouldReemitWhenReasonsChanged() {
        var ctx = ctxWithTool(tool);
        ctx.getLockReasons().add(LockReason.SCREW_FEEDING);
        when(tool.isUnlocked()).thenReturn(true);

        // 第一次: 发 lock 命令 + tool_disabled
        monitor.execute(ctx);
        verify(tool, times(1)).sendLock();
        verify(sseService, times(1)).emitWorkplace(eq(SseEvents.TASK_STATE), any());

        // 工具已 lock，新增一个 lock reason
        when(tool.isUnlocked()).thenReturn(false);
        ctx.getLockReasons().add(LockReason.SOCKET_SELECTING);

        // 第二次: 工具已 lock 不重发命令，但 reasons 变了应重推 SSE
        monitor.execute(ctx);
        verify(tool, times(1)).sendLock(); // 仍然是 1 次
        verify(sseService, times(2)).emitWorkplace(eq(SseEvents.TASK_STATE), any());
    }

    private static TaskContext ctxWithTool(ITool tool) {
        return TaskContext.builder()
            .productTaskId(1L)
            .boltConfigs(java.util.List.of())
            .deviceRegistry(Map.of(1L, tool))
            .build();
    }
}
```

等一等，修正测试 1 中多余的 static import——直接改正确。

- [ ] **Step 3: 运行 LockStateMonitorTest 确认**

Run: `mvn test -pl . -Dtest=LockStateMonitorTest -q`
Expected: PASS

- [ ] **Step 4: 提交**

```bash
git add src/main/java/com/tightening/lifecycle/monitor/LockStateMonitor.java \
        src/test/java/com/tightening/lifecycle/monitor/LockStateMonitorTest.java
git commit -m "refactor: LockStateMonitor uses SseService directly with dedup"
```

**注意**：Task 4 完成后测试中的 `LockStateMonitor(wsService)` 构造已不存在，后续 Task 会自动修正 LifecycleEngineFactory（Task 6）以匹配新构造签名。

---

### Task 5: LifecycleEngine 重写 SSE 发射逻辑

**Files:**
- Modify: `src/main/java/com/tightening/lifecycle/LifecycleEngine.java`

**Interfaces:**
- Consumes: `PipelineEventListener.onEvent(String type, Object data)`
- Produces: SSE `bolt:state`（SWITCH_BOLT: PENDING→TIGHTENING，JUDGING: TIGHTENING→OK/NG）、`task:state`（activated / faulted / completed_*）

- [ ] **Step 1: 重写 handleTriggerRequest — trigger 成功/失败消息**

在 `handleTriggerRequest` 方法中：

```java
void handleTriggerRequest(InboundMessage msg, TaskContext ctx, LifecycleEngine engine) {
    var cmd = (InboundCommand.TriggerRequest) msg;
    log.info("Trigger request: productCode={}, partsCode={}", cmd.productCode(), cmd.partsCode());

    ctx.setProductCode(cmd.productCode());
    ctx.setPartsCode(cmd.partsCode());

    CapabilityResult triggerResult = executeTriggerPipeline(ctx);
    if (triggerResult == CapabilityResult.Fail) {
        log.warn("Trigger pipeline failed");
        if (pipelineEventListener != null) {
            pipelineEventListener.onEvent(SseEvents.TASK_STATE, Map.of(
                "status", "faulted",
                "reason", "Trigger validation failed",
                "ts", LocalDateTime.now().toString()
            ));
        }
        if (onFaulted != null) onFaulted.accept("Trigger validation failed");
        shutdown();
        return;
    }

    if (triggerResult == CapabilityResult.Interrupt) {
        log.info("SkipScrew fast track — entering FINALIZATION");
        startSkipScrewLifecycle(ctx);
        return;
    }

    log.info("Trigger passed, entering lifecycle");
    if (pipelineEventListener != null) {
        pipelineEventListener.onEvent(SseEvents.TASK_STATE, Map.of(
            "status", "activated",
            "totalBolts", ctx.totalBolts(),
            "ts", LocalDateTime.now().toString()
        ));
    }
    if (onTriggered != null) onTriggered.accept(ctx.getProductTaskId());
    startNormalLifecycle(ctx);
}
```

- [ ] **Step 2: 重写 firePipelineEvents — 螺栓状态消息**

```java
private void firePipelineEvents(Stage stage, SubState subState) {
    if (pipelineEventListener == null || context == null) return;

    // bolt:state — SWITCH_BOLT 完成后: PENDING → TIGHTENING
    if (stage == Stage.OPERATION && subState == SubState.SWITCH_BOLT) {
        int idx = context.getCurrentBoltIndex();
        if (idx >= 0 && idx < context.totalBolts()) {
            pipelineEventListener.onEvent(SseEvents.BOLT_STATE, Map.of(
                "boltIndex", idx + 1,
                "totalBolts", context.totalBolts(),
                "fromState", "PENDING",
                "toState", "TIGHTENING",
                "ts", LocalDateTime.now().toString()
            ));
        }
    }

    // bolt:state — JUDGING 完成后: TIGHTENING → OK/NG（附拧紧结果）
    if (stage == Stage.OPERATION && subState == SubState.JUDGING
            && context.getJudgeResult() != null
            && context.getCurrentOperationData() != null) {
        boolean ok = context.getJudgeResult().isOk();
        int idx = context.getCurrentBoltIndex();
        TighteningDataDTO dto = Converter.entity2Dto(
                context.getCurrentOperationData(), TighteningDataDTO::new);
        pipelineEventListener.onEvent(SseEvents.BOLT_STATE, Map.of(
            "boltIndex", idx + 1,
            "totalBolts", context.totalBolts(),
            "fromState", "TIGHTENING",
            "toState", ok ? "JUDGED_OK" : "JUDGED_NG",
            "tighteningData", dto,
            "ts", LocalDateTime.now().toString()
        ));
    }
}
```

- [ ] **Step 3: 重写 faultPipeline**

```java
private void faultPipeline(String reason) {
    if (pipelineEventListener != null) {
        pipelineEventListener.onEvent(SseEvents.TASK_STATE, Map.of(
            "status", "faulted",
            "reason", reason,
            "ts", LocalDateTime.now().toString()
        ));
    }
    if (onFaulted != null) onFaulted.accept(reason);
}
```

- [ ] **Step 4: 在 advancePipeline 终端检测点发送 completed_***

在 `advancePipeline()` 的终端检测分支中，`onCompleted` 之前插入：

```java
// 终点检测：不变则终止
if (next.nextStage() == stage && next.nextSubState() == subState) {
    log.info("Pipeline reached terminal state: {}/{}", stage, subState);
    if (pipelineEventListener != null && context.getBoltStates() != null) {
        boolean allOk = Arrays.stream(context.getBoltStates())
                .allMatch(s -> s == BoltState.JUDGED_OK);
        int completed = (int) Arrays.stream(context.getBoltStates())
                .filter(s -> s == BoltState.JUDGED_OK || s == BoltState.JUDGED_NG)
                .count();
        pipelineEventListener.onEvent(SseEvents.TASK_STATE, Map.of(
            "status", allOk ? "completed_ok" : "completed_ng",
            "totalBolts", context.totalBolts(),
            "completedBolts", completed,
            "ts", LocalDateTime.now().toString()
        ));
    }
    if (onCompleted != null && context.getTaskRecord() != null) {
        onCompleted.accept(context.getTaskRecord().getId());
    }
    shutdown();
    return;
}
```

- [ ] **Step 5: 删除 shutdown 中的 wsService.reset()**

在 `shutdown()` 方法中删除 `wsService.reset();` 这一行。

- [ ] **Step 6: 删除 LifecycleEngine 中 wsService 字段及其相关引用**

- 删除构造函数参数 `WorkplaceStatusService wsService`
- 删除 `private final WorkplaceStatusService wsService;` 字段
- 删除 import `com.tightening.service.WorkplaceStatusService` 和 `com.tightening.constant.WorkplaceStatus`
- 新增 import `com.tightening.constant.BoltState`、`com.tightening.dto.TighteningDataDTO`、`com.tightening.util.Converter`（如果尚未有）

- [ ] **Step 7: 提交**

```bash
git add src/main/java/com/tightening/lifecycle/LifecycleEngine.java
git commit -m "refactor: LifecycleEngine emits bolt:state and task:state SSE events"
```

---

### Task 6: LifecycleEngineFactory 适配

**Files:**
- Modify: `src/main/java/com/tightening/lifecycle/LifecycleEngineFactory.java`

**Interfaces:**
- Consumes: `SseService`（传给 LockStateMonitor 构造器）

- [ ] **Step 1: 修改 LifecycleEngineFactory**

- 新增字段 `private final SseService sseService;`（构造注入）
- `LockStateMonitor` 构造改为 `new LockStateMonitor(sseService)`
- `LifecycleEngine` 构造调用删除 `workplaceStatusService` 参数
- 删除 `import com.tightening.service.WorkplaceStatusService;`

修改后的 `createEngine` 方法：

```java
public LifecycleEngine createEngine(
        ProductTask task,
        List<ProductBolt> bolts,
        Map<Long, ITool> deviceMap,
        @Nullable String productCode,
        @Nullable String partsCode) {

    // ... TaskContext 构建不变 ...

    List<Capability> capabilities = List.of(
        // ... 不变 ...
    );

    List<PersistentMonitor> monitors = List.of(
        new LockStateMonitor(sseService)
    );

    List<TriggerCapability> triggerCaps = List.of(
        // ... 不变 ...
    );

    LifecycleEngine engine = new LifecycleEngine(pipeline, taskRecordService, capabilities, monitors,
            triggerCaps);
    engine.initContext(ctx);
    // ... onFaulted / onCompleted 回调不变 ...
    return engine;
}
```

- [ ] **Step 2: 提交**

```bash
git add src/main/java/com/tightening/lifecycle/LifecycleEngineFactory.java
git commit -m "refactor: LifecycleEngineFactory injects SseService for LockStateMonitor"
```

---

### Task 7: TaskOrchestrator 适配

**Files:**
- Modify: `src/main/java/com/tightening/lifecycle/TaskOrchestrator.java`

**说明**：`TaskOrchestrator` 不再引用 `SseEvents.TIGHTENING_DATA`、`TASK_CONTROL` 等已删除常量。检查 grep 确认。

- [ ] **Step 1: 验证无残留引用**

Run:
```bash
grep -n "SseEvents\." src/main/java/com/tightening/lifecycle/TaskOrchestrator.java
```

当前结果预期只有 `SseEvents.CURVE_DATA`（第 68 行），无需修改。如有旧常量引用，改为新常量。

- [ ] **Step 2: 提交（如有修改）或跳过**

---

### Task 8: 更新测试文件

**Files:**
- Modify: `src/test/java/com/tightening/lifecycle/LifecycleEngineTest.java`
- Modify: `src/test/java/com/tightening/lifecycle/LifecycleEngineFactoryTest.java`
- Modify: `src/test/java/com/tightening/lifecycle/TaskOrchestratorTest.java`

- [ ] **Step 1: 更新 LifecycleEngineTest — 删除 WorkplaceStatusService mock**

`LifecycleEngineTest` 的 `setUp` 方法中删除 `@Mock WorkplaceStatusService workplaceStatusService;` 和对应的 import。

所有 `new LifecycleEngine(..., workplaceStatusService)` 调用改为不传此参数：

```java
// 旧
engine = new LifecycleEngine(pd, taskRecordService, List.of(), List.of(), List.of(), workplaceStatusService);
// 新
engine = new LifecycleEngine(pd, taskRecordService, List.of(), List.of(), List.of());
```

- [ ] **Step 2: 更新 LifecycleEngineTest — 新增 SSE 相关测试**

新增测试：

```java
@Test
@DisplayName("TriggerRequest 成功 → 应发送 task:state activated")
void shouldEmitActivatedOnTriggerSuccess() throws Exception {
    CountDownLatch latch = new CountDownLatch(1);
    Object[] capturedData = new Object[1];
    engine.onPipelineEvent((type, data) -> {
        if (SseEvents.TASK_STATE.equals(type)) { capturedData[0] = data; latch.countDown(); }
    });

    TaskContext ctx = minimalContext();
    engine.start(ctx);
    engine.postMessage(new InboundCommand.TriggerRequest(null, null));

    assertThat(latch.await(3, TimeUnit.SECONDS)).isTrue();
}

@Test
@DisplayName("SWITCH_BOLT 后应发送 bolt:state PENDING→TIGHTENING")
void shouldEmitBoltStateOnSwitchBolt() throws Exception {
    // Capability 挂在 SWITCH_BOLT 上，执行完后 firePipelineEvents 发 bolt:state
    CountDownLatch latch = new CountDownLatch(1);
    Capability cap = mock(Capability.class);
    when(cap.id()).thenReturn("test");
    when(cap.stage()).thenReturn(Stage.OPERATION);
    when(cap.subState()).thenReturn(SubState.SWITCH_BOLT);
    when(cap.priority()).thenReturn(0);
    when(cap.precondition(any())).thenReturn(true);
    when(cap.execute(any())).thenReturn(CapabilityResult.Pass);

    PipelineDefinition customPd = PipelineDefinition.createDefault();
    customPd.registerCapability(cap).sortByPriority();
    engine = new LifecycleEngine(customPd, taskRecordService, List.of(cap), List.of(), List.of());

    var bolt = new ProductBolt().setSerialNum(1);
    TaskContext ctx = TaskContext.builder()
        .productTaskId(1L).taskData(new ProductTask())
        .boltConfigs(List.of(bolt)).deviceRegistry(Map.of())
        .build();
    engine.onPipelineEvent((type, data) -> {
        if (SseEvents.BOLT_STATE.equals(type)) latch.countDown();
    });

    engine.start(ctx);
    engine.postMessage(new InboundCommand.TriggerRequest(null, null));

    assertThat(latch.await(3, TimeUnit.SECONDS)).isTrue();
}
```

- [ ] **Step 3: 更新 LifecycleEngineFactoryTest — 删除 workplaceStatusService mock**

删除 `@Mock private WorkplaceStatusService workplaceStatusService;` 和对应 import。

`factory` 构造调用增加 `sseService` 参数，删除 `workplaceStatusService` 参数。在类中增加：

```java
@Mock private SseService sseService;
```

新增 import `com.tightening.service.SseService`。

- [ ] **Step 4: 更新 TaskOrchestratorTest — wsService → sseService

删除 `@Mock private WorkplaceStatusService workplaceStatusService;` 和对应 import。
增加 `@Mock private SseService sseService;` 和对应 import。

`setUp` 中 factory 构造改为：

```java
factory = new LifecycleEngineFactory(
    taskRecordService, tighteningDataService, exportTaskService, settings,
    Map.of(DeviceType.ATLAS_PF4000, judgmentStrategy), barCodeMatchingRuleService,
    partsBarcodeService, sseService, deviceRegistry);
```

- [ ] **Step 5: 运行全部 lifecycle 测试**

Run: `mvn test -pl . -Dtest="LifecycleEngineTest,LifecycleEngineFactoryTest,LockStateMonitorTest,AdvanceBoltTest,TaskOrchestratorTest" -q`
Expected: 全部 PASS

- [ ] **Step 6: 提交**

```bash
git add src/test/java/com/tightening/lifecycle/LifecycleEngineTest.java \
        src/test/java/com/tightening/lifecycle/LifecycleEngineFactoryTest.java \
        src/test/java/com/tightening/lifecycle/TaskOrchestratorTest.java
git commit -m "test: update lifecycle tests for SSE message restructure"
```

---

### Task 9: CONTEXT.md 术语同步

**Files:**
- Modify: `CONTEXT.md`

- [ ] **Step 1: CONTEXT.md 已在前序工作中更新（grill-with-docs 阶段）**

确认以下变更已生效：
- `LockMsg` → `LockReason`，`lockMsgs` → `lockReasons`
- "典型锁消息" → "典型锁原因"
- `arrangerPositioning` → `screwFeeding`
- WorkplaceStatus 状态机描述已删除
- Lock/Unlock 术语描述中不再引用 WorkplaceStatus
- LockStateMonitor 描述更新为直接发送 SSE `task:state`

- [ ] **Step 2: 提交**

```bash
git add CONTEXT.md
git commit -m "docs: sync CONTEXT.md terminology with SSE restructure"
```

---

### Task 10: 全量编译与测试

- [ ] **Step 1: 全量编译**

Run: `mvn compile -q`
Expected: BUILD SUCCESS

- [ ] **Step 2: 运行全部测试**

Run: `mvn test -q`
Expected: 全部 PASS

- [ ] **Step 3: 处理任何失败用例**

如有编译错误或测试失败，修复后重新运行。

- [ ] **Step 4: 提交**

```bash
git add -u
git commit -m "chore: final cleanup for SSE message restructure"
```
