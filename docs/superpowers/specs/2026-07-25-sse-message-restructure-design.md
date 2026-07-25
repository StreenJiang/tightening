# SSE 消息重构设计

**日期**: 2026-07-25
**状态**: 待评审

## 动机

当前 SSE 消息存在以下问题：

1. **switch_bolt 时不发消息** — 螺栓从 PENDING 变为当前螺栓时前端无感知
2. **锁原因消息独立** — `workplace:status` 承载 lockReasons，职责不清晰
3. **拧紧结果独立推送** — `tightening:data` 与螺栓状态分离，前端需自行关联
4. **任务完成无消息** — 全部螺栓完成后没有任务级别的总结通知

核心原则：**前端由后端 SSE 完全驱动**，因为实际流程（生命周期引擎）在后端。

## 消息类型变更

| 旧类型 | 变更 | 新类型 |
|--------|------|--------|
| `workplace:status` | 删除 | `task:state` (tool_disabled / tool_enabled) |
| `tightening:data` | 删除 | 合并到 `bolt:state` |
| `task:control` | 删除 | `task:state` (faulted) |
| `curve:data` | 保留 | — |
| — | 新增 | `bolt:state` |
| — | 新增 | `task:state` |

## 新消息规格

### `bolt:state` — 螺栓状态变化

触发时机：进入 SWITCH_BOLT（PENDING→TIGHTENING）、judgment 完成（TIGHTENING→OK/NG）。

字段：

| 字段 | 类型 | 说明 |
|------|------|------|
| boltIndex | int | 当前螺栓序号（1-based） |
| totalBolts | int | 总螺栓数 |
| fromState | string | 变换前状态：PENDING / TIGHTENING |
| toState | string | 变换后状态：TIGHTENING / JUDGED_OK / JUDGED_NG |
| tighteningData | object? | 拧紧结果，仅 TIGHTENING→OK/NG 时附带（TighteningDataDTO） |
| ts | string | ISO 时间戳 |

示例：

```json
// SWITCH_BOLT: PENDING → TIGHTENING
{ "boltIndex": 2, "totalBolts": 5, "fromState": "PENDING", "toState": "TIGHTENING",
  "ts": "2026-07-25T14:30:00" }

// Judgment 完成: TIGHTENING → JUDGED_OK
{ "boltIndex": 2, "totalBolts": 5, "fromState": "TIGHTENING", "toState": "JUDGED_OK",
  "tighteningData": { "tighteningId": 123, "torque": 45.2, ... },
  "ts": "2026-07-25T14:30:05" }
```

### `task:state` — 任务级状态变化

字段：

| 字段 | 类型 | 说明 |
|------|------|------|
| status | string | 见下表 |
| totalBolts | int? | 总螺栓数 |
| completedBolts | int? | 已完成螺栓数 |
| lockReasons | string[]? | 禁用原因 key 列表，仅 tool_disabled |
| reason | string? | 异常原因，仅 faulted |
| ts | string | ISO 时间戳 |

status 取值：

| status | 触发时机 | 额外字段 |
|--------|----------|----------|
| `activated` | trigger 成功后 | totalBolts |
| `tool_disabled` | lockReasons 非空时 | lockReasons |
| `tool_enabled` | lockReasons 变空时 | — |
| `completed_ok` | 全部螺栓 OK | totalBolts, completedBolts |
| `completed_ng` | 有螺栓 NG（含部分 NG） | totalBolts, completedBolts |
| `faulted` | 管道异常终止 | reason |

示例：

```json
// trigger 成功
{ "status": "activated", "totalBolts": 5, "ts": "2026-07-25T14:30:00" }

// 工具被禁用
{ "status": "tool_disabled", "lockReasons": ["screwFeeding", "socketSelecting"],
  "ts": "2026-07-25T14:30:02" }

// 工具恢复
{ "status": "tool_enabled", "ts": "2026-07-25T14:30:04" }

// 任务完成（全 OK）
{ "status": "completed_ok", "totalBolts": 5, "completedBolts": 5,
  "ts": "2026-07-25T14:30:10" }

// 任务异常
{ "status": "faulted", "reason": "Capability failed: ReceiveData",
  "ts": "2026-07-25T14:30:10" }
```

## LockReason 变更

| 旧枚举名 | 新枚举名 | 旧 key | 新 key |
|----------|----------|--------|--------|
| ARRANGER_POSITIONING | SCREW_FEEDING | `arrangerPositioning` | `screwFeeding` |
| PSET_SENDING | 不变 | `pSetSending` | 不变 |
| SOCKET_SELECTING | 不变 | `socketSelecting` | 不变 |
| BARCODE_REQUIRED | 不变 | `barcodeRequired` | 不变 |
| ADMIN_CONFIRM | 不变 | `adminConfirm` | 不变 |
| — | TOOL_NOT_IN_POSITION | — | `toolNotInPosition` |

**注意**：`ARRANGER_POSITIONING` → `SCREW_FEEDING` 的 key 变更（`arrangerPositioning` → `screwFeeding`）是 **breaking change**，前端需同步更新。

## 删除 `WorkplaceStatusService` 和 `WorkplaceStatus`

- `WorkplaceStatusService` — 整体删除（lockReasons 推送由 `task:state` 替代，状态追踪由 `LockStateMonitor` 内部处理）
- `WorkplaceStatus` 枚举 — 一并删除（无剩余消费者）
- `LockStateMonitor` 改为直接调用 `sseService.emitWorkplace("task:state", ...)` 发送 `tool_disabled` / `tool_enabled`

## 发射点变更

### `LifecycleEngine`

| 位置 | 旧 | 新 |
|------|----|----|
| `handleTriggerRequest` — trigger 通过后 | `wsService.transitionTo(ACTIVATED, ...)` | `pipelineEventListener.onEvent("task:state", {status:"activated", totalBolts, ts})` |
| `handleTriggerRequest` — trigger 验证失败 | 无 | `pipelineEventListener.onEvent("task:state", {status:"faulted", reason:"Trigger validation failed", ts})` |
| `firePipelineEvents` — SWITCH_BOLT 完成后 | 无 | `pipelineEventListener.onEvent("bolt:state", {boltIndex, totalBolts, fromState:PENDING, toState:TIGHTENING, ts})` |
| `firePipelineEvents` — JUDGING 完成后 | `pipelineEventListener.onEvent("tightening:data", dto)` | `bolt:state` TIGHTENING→OK/NG（附 tighteningData，此时 judgeResult + currentOperationData 齐全） |
| `advancePipeline` — 管道终端检测 | 无 | 根据 boltStates 判定全 OK 或有 NG，发 `task:state` completed_ok / completed_ng |
| `faultPipeline` | `pipelineEventListener.onEvent("task:control", ...)` | `pipelineEventListener.onEvent("task:state", {status:"faulted", reason, ts})` |
| `shutdown` | `wsService.reset()` | **删除** |

### `LockStateMonitor`

| 位置 | 旧 | 新 |
|------|----|----|
| `execute` — shouldLock=true | `wsService.transitionTo(OPERATION_DISABLE, reasons)` | `sseService.emitWorkplace("task:state", {status:"tool_disabled", lockReasons, ts})` |
| `execute` — shouldLock=false | `wsService.transitionTo(OPERATION_ENABLE, Set.of())` | `sseService.emitWorkplace("task:state", {status:"tool_enabled", ts})` |

### `SseEvents` 常量

```java
// 删除
public static final String TASK_CONTROL = "task:control";
public static final String TIGHTENING_DATA = "tightening:data";
public static final String WORKPLACE_STATUS = "workplace:status";

// 新增
public static final String BOLT_STATE = "bolt:state";
public static final String TASK_STATE = "task:state";

// 保留
public static final String CURVE_DATA = "curve:data";
public static final String DEVICE_STATUS = "device:status";
```

## 影响范围

| 文件 | 变更类型 |
|------|----------|
| `constant/SseEvents.java` | 修改常量 |
| `constant/LockReason.java` | ARRANGER_POSITIONING → SCREW_FEEDING，新增 TOOL_NOT_IN_POSITION |
| `constant/WorkplaceStatus.java` | **删除** |
| `service/SseService.java` | 无变更（emitWorkplace 接口不变） |
| `service/WorkplaceStatusService.java` | **删除** |
| `lifecycle/LifecycleEngine.java` | 重写 firePipelineEvents、faultPipeline、handleTriggerRequest、shutdown |
| `lifecycle/monitor/LockStateMonitor.java` | 注入 SseService 替代 WorkplaceStatusService，直接发 SSE |
| `lifecycle/LifecycleEngineFactory.java` | LockStateMonitor 构造参数变更 |
| `lifecycle/capability/SendArrangerSignal.java` | LockReason 引用更新 |
| `lifecycle/capability/AdvanceBolt.java` | 无直接变更（状态已在 firePipelineEvents 推送） |
| `controller/TaskLifecycleController.java` | 无直接变更（trigger 返回不变，状态通过 SSE 推） |
| `CONTEXT.md` | 同步更新术语（LockMsg→LockReason，删除 WorkplaceStatus） |
| 测试文件 | 同步更新 |
