# 激活失败语义拆分 & i18n 统一

## 动机

1. **activation_failed vs faulted 拆分**：当前所有 Capability 失败一律标为 `faulted`，包括扫码验证不通过（产品码/物料码不匹配）——这些是正常的业务校验拒绝，不是引擎异常。前端无法区分"用户扫错码请重试"和"引擎崩溃需人工介入"。
2. **i18n 缺失**：部分 Capability 返回硬编码中文 failReason，绕过 `Messages.get()` 国际化机制，英文环境下看到乱码。

## 状态语义

以 SSE `activated` 事件发出时刻为分界线（`LifecycleEngine.java:364-372`，即 VALIDATION 阶段全部通过）：

| 终态 | 触发时机 | SSE status | 语义 |
|---|---|---|---|
| **activation_failed** | activated **之前**的 Capability 失败 | `activation_failed` | 前置条件不满足，用户修正输入后可重试 |
| **faulted** | activated **之后**的 Capability 失败、uncaught exception、interrupt | `faulted` | 任务已激活但运行中异常，需人工介入 |

### 触发 activation_failed 的场景

- `handleTriggerRequest`：`executeTriggerPipeline()` 返回 fail → 此时 actor 刚启动，一定在 activated 之前
- `handleStageFailure`：管道 Capability 失败时，仅 `Stage.VALIDATION` → activation_failed（Pipeline 顺序为 VALIDATION → ACTIVATION → OPERATION → FINALIZATION，"activated" 在 VALIDATION 完成时发出，所以 ACTIVATION 失败属于 faulted）

### 触发 faulted 的场景（不变）

- `handleStageFailure`：ACTIVATION / OPERATION / FINALIZATION 阶段的 Capability 失败
- `handleActorCrash` / uncaught exception
- `advancePipeline` 中 `capability.interrupted`
- `handleFaulted` 收到 `EngineInternal.Faulted` 消息

### activation_failed 不设 SubState

`handleStageFailure` 在 VALIDATION 失败时直接调 `activationFailedAndShutdown`，不设 `SubState.FAULTED`。不新增 SubState enum 值——activation_failed 后引擎立即 shutdown，SubState 无消费者。

### activation_failed 不产生 TaskRecord

VALIDATION 阶段在 `CreateTaskRecord`（ACTIVATION/ACTIVATING）之前，activation_failed 发生时不存在 TaskRecord，不写 DB。与 faulted（有 TaskRecord → `markFaulted` + `saveCheckpoint`）不同。

## i18n 统一

### 原则

**Capability 只返回 error code key（字符串），i18n 解析统一在 `LifecycleEngine` 层通过 `resolveMsg()` 完成。**

Capability 实现类不感知 `Messages`、`BusinessException`，不关心当前 locale。

**`BusinessException` = REST 层专用。** Pipeline 内部全部用 `CapabilityResult` 返回值传递错误，不再通过抛异常做控制流。

### 当前三种模式的收敛

| 现状 | 改为 |
|---|---|
| `BusinessException.of("key")` throw | `CapabilityResult.fail("key")` return |
| `CapabilityResult.fail("硬编码中文")` | `CapabilityResult.fail("capability.xxx")` return |
| `CapabilityResult.fail()` 无参 | 保持不变（兜底走 `capability.failed` key） |

### `CapabilityResult` 字段重命名

- `failReason` 字段 → `errorCode`
- `fail(String)` 工厂方法参数 → `errorCode`
- `failReason()` getter **删除**（改为 `errorCode()`），避免旧语义混淆

### `executeTriggerPipeline` 不再重新抛出 BusinessException

```java
// 旧：catch BusinessException 后重新抛出 → handleActorCrash 处理
} catch (BusinessException e) {
    throw e;
}

// 新：转为 fail result，统一走 fail 路径
} catch (BusinessException e) {
    return CapabilityResult.fail(e.getErrorCode());
}
```

trigger 失败走 `handleTriggerRequest` → `activationFailedAndShutdown`，不再绕过正常流程经 `handleActorCrash` → `handleFaulted`。

### `handleStageFailure` i18n 解析

```java
// 旧
String reason = failReason != null
        ? failReason          // 直接当用户消息，硬编码中文在此泄露
        : resolveMsg("capability.failed", failedCap.id());

// 新：errorCode 始终是 key
String reason = errorCode != null
        ? resolveMsg(errorCode)         // 以 Capability 提供的 key 为准
        : resolveMsg("capability.failed", failedCap.id());
```

## 具体改动

### LifecycleEngine.java

- 新增 `activationFailedAndShutdown(String reason)` 方法：SSE emit `activation_failed`，调 `onActivationFailed` 回调
- `faultPipeline` → `emitFaultedEvent`（更精确命名，方法内只做 SSE emit），`faultAndShutdown` 保留组合逻辑
- `handleTriggerRequest`：`faultAndShutdown` → `activationFailedAndShutdown`
- `handleStageFailure`：增加阶段判断分支
  ```java
  if (failedCap.stage() == Stage.VALIDATION) {
      // 无 TaskRecord，不设 SubState，不写 DB
      activationFailedAndShutdown(reason);
  } else {
      context.setCurrentStage(Stage.FINALIZATION);
      context.setCurrentSubState(SubState.FAULTED);
      // markFaulted + saveCheckpoint 不变
      faultAndShutdown(reason);
  }
  ```
- `executeTriggerPipeline`：`catch (BusinessException e)` → `return CapabilityResult.fail(e.getErrorCode())`
- 新增 `onActivationFailed` 回调字段和 setter（签名 `Consumer<String>`，与 `onFaulted` 一致）
- `resolveMsg(Throwable)` 保留——仅用于 `handleActorCrash` 真异常场景

### TaskOrchestrator.java

- 提取 `cleanup(taskId)` 为私有方法（已有，复用）
- `createEngine` 中新增 `engine.onActivationFailed(reason -> { sseService.emitWorkplace(TASK_STATE, ...); cleanup(taskId); })`
- `onFaulted` 回调中的 SSE emit + cleanup 保持不变

### CapabilityResult.java

- `failReason` 字段 → `errorCode`
- `failReason()` getter → `errorCode()`
- `fail(String)` 参数 → `errorCode`
- `toString()` 和 `equals`/`hashCode` 同步更新字段名

### Capability 实现类改动

| 文件 | 改动 |
|---|---|
| `WorkstationConfigCheck.java` | `"未配置螺栓"` → `"capability.no_bolts"`；`"设备未就绪…"` → `"capability.device_not_ready"`；`"任务数据缺失"` → `"capability.task_data_missing"` |
| `PrepareBolts.java` | `"未配置螺栓"` → `"capability.no_bolts"` |
| `ReceiveData.java` | `"拧紧数据为空"` → `"capability.no_tightening_data"`；`"拧紧ID无效"` → `"capability.invalid_tightening_id"` |
| `ProductBarCodeCheck.java` | `throw BusinessException.of("barcode.xxx")` → `return CapabilityResult.fail("barcode.xxx")` |
| `PartsBarCodeMatching.java` | 同上 |

### 测试文件改动

| 文件 | 改动 |
|---|---|
| `CapabilityResultTest.java` | `failReason()` → `errorCode()` |
| `WorkstationConfigCheckTest.java` | 硬编码断言 → i18n key（`"capability.device_not_ready"` 等） |
| `LifecycleEngineTest.java`（如有） | 新增 activation_failed 路径测试 |
| `TaskOrchestratorTest.java`（如有） | 新增 `onActivationFailed` 回调测试 |

### messages.properties / messages_en.properties

新增 key：

```
# 能力单元运行时（完善）
capability.no_bolts=未配置螺栓
capability.device_not_ready=设备未就绪，无法启动任务
capability.task_data_missing=任务数据缺失
capability.no_tightening_data=拧紧数据为空
capability.invalid_tightening_id=拧紧ID无效
```

英文对应。

### SSE 事件

`SseEvents.TASK_STATE` 新增 status 值：`activation_failed`

```json
{"status": "activation_failed", "reason": "产品追溯码不匹配", "ts": "..."}
```

### CONTEXT.md

新增术语：

```
**Activation Failed（激活失败）**:
任务激活前（VALIDATION 阶段）因前置条件不满足而终止的终态。区别于 Faulted（激活后运行中异常）。不产生 TaskRecord，不需要人工介入——用户修正输入后即可重试。
_Avoid_: 激活错误、启动失败
```

## 不在范围

- `SendArrangerSignal`、`SendSetterSelector`、`SendPSet`、`ExecuteJudgment` 的 `CapabilityResult.fail()` 无参调用——发生在 OPERATION 阶段，保持 faulted 路径，仅兜底 `capability.failed` key，已走 i18n
- 已激活之后的 bolt-level 判定（OK/NG）——不属于终态，不变
- SSE 事件格式的其他字段——不变
- SubState enum ——不新增值

## 测试要点

1. 产品码不匹配 → SSE `activation_failed`，非 `faulted`
2. 物料码不匹配 → SSE `activation_failed`
3. 未配置螺栓（WorkstationConfigCheck）→ SSE `activation_failed`，context SubState 非 FAULTED
4. 设备未就绪 → SSE `activation_failed`
5. 激活后 PrepareBolts 失败 → SSE `faulted`（ACTIVATION 阶段，在 activated 之后）
6. 激活后工具锁定失败 → SSE `faulted`
7. 切换英文 locale → 所有 failReason 显示英文
8. `activation_failed` 后 `cleanup` 正常执行（activeEngines 移除），不产生 TaskRecord
9. `faulted` 后 cleanup + markFaulted + saveCheckpoint 正常执行（不受影响）
10. `CapabilityResult.errorCode()` 替代 `failReason()` 后所有测试通过
