# Tightening API 使用指南

本文档记录前端调用后端 API 时需要知道的**隐式约定和领域知识**。这些内容从代码中难以直接推断，且容易导致 AI 辅助开发时出错。

API 路由表、请求/响应字段结构直接从 Controller 和 DTO 文件中读取，本文档不重复记录。

---

## 1. 统一响应包装 — `ApiResponse<T>`

所有 API 响应体（除 SSE）都经过 `ApiResponse<T>` 包装，结构如下：

```json
{
  "code": 200,
  "errorCode": null,
  "message": "ok",
  "data": { ... }
}
```

| 场景 | code | errorCode | message | data |
|---|---|---|---|---|
| 成功 | 200 | null | "ok" | 业务数据 |
| 失败 | 4xx/5xx | `"task.name.duplicate"` | 本地化错误描述 | null |

**关键约定：**

- **业务失败也返回 HTTP 200**。前端必须读取 `code` 字段判断成败，不能依赖 HTTP 状态码
- 成功时 `data` 为业务数据（可能为 null），`errorCode` 为 null
- 失败时 `data` 为 null，`errorCode` 为语言无关的错误标识（见下方 [10. errorCode 与 i18n](#10-errorcode-与-i18n)），`message` 为服务端按请求 locale 返回的本地化文案
- 所有业务异常通过 `BusinessException` 统一抛出，由 `GlobalExceptionHandler` 转为标准 `ApiResponse.fail()`

---

## 2. 分页约定

列表接口（`GET /api/tasks`）使用分页参数：

| 参数 | 默认值 | 说明 |
|---|---|---|
| `page` | 1 | **从 1 开始**，不是 0 |
| `size` | 100 | 每页条数 |
| `name` | 无 | 可选，按名称模糊搜索 |

响应中 `PageResult<T>` 结构：

```json
{
  "code": 200,
  "message": "ok",
  "data": {
    "records": [ ... ],
    "total": 50,
    "size": 10,
    "current": 1
  }
}
```

| 字段 | 说明 |
|---|---|
| `records` | 当前页数据列表 |
| `total` | 总记录数 |
| `size` | 每页条数 |
| `current` | **当前页码（从 1 开始）** |

---

## 3. SSE 事件流 — 单连接模式

`GET /api/events` 是 Server-Sent Events 端点，用于接收实时推送。

**关键约定：**

- **单连接模式**：后端同一时间只维护一个 SSE 连接。新连接建立时，旧连接会被静默关闭。前端不需要也不能开多个 SSE 连接
- **不需要传 taskId 参数**：事件流是全局的，不是按 task 过滤
- **30 秒心跳**：后端每 30 秒发送一次 keepalive comment（`:` 开头），前端可忽略或用做连接存活检测
- **关闭时立即 complete**：应用 shutdown 时所有活跃 SSE emitter 立即 complete，不会阻塞停止过程

**事件类型：**

| Event Name | 用途 | 说明 |
|---|---|---|
| `task:state` | 任务/工位状态变化 | 锁定/解锁、锁原因、引擎生命周期状态 |
| `bolt:state` | 螺栓状态变化 | 单颗螺栓的拧紧进度和结果 |
| `curve:data` | 曲线数据到达 | 扭矩/角度采样序列 |
| `device:status` | 设备连接状态变化 | 设备上线/下线/降级 |

`task:state` payload 中 `lockReasons` 是一个 `Map<String, String>`，key 为锁原因标识，value 为本地化显示名。

**LockReason 完整映射：**

| key | 含义 |
|---|---|
| `pSetSending` | 正在向工具发送程序号 |
| `arrangerPositioning` | 自动送钉装置定位中 |
| `socketSelecting` | 自动套筒选择中 |
| `barcodeRequired` | 需要扫码验证物料 |
| `adminConfirm` | 需要管理员手动确认 |

---

## 4. Task 调用时序

任务执行流程按以下顺序调用：

```
1. POST /api/tasks/{id}/validate-product-barcode   → 验证产品追溯码，匹配成功时自动 createEngine
2. POST /api/tasks/{id}/validate-parts-barcode      → 验证任务级物料码（可多次调用逐条追加）
3. POST /api/tasks/{id}/validate-bolt-barcode       → 验证螺栓级物料码（可选，运行时按需调用）
4. POST /api/tasks/{id}/trigger                      → 触发引擎启动，进入 pipeline 执行
5. GET  /api/events                                     → 通过 SSE 监控执行状态
```

**其他端点：**

| 端点 | 用途 |
|---|---|
| `POST /api/tasks/{id}/interrupt` | 中断运行中的任务 |
| `GET /api/tasks/{id}/status` | 查询当前任务状态（idle/running/finished/faulted） |

**注意事项：**

- 步骤 1 创建 Engine（不启动），重扫产品码时覆盖旧 Engine
- 步骤 2-3 要求 Engine 已存在，否则返回 `barcode.validate_product_first` / `task.engine_not_created`
- 步骤 2 可多次调用以追加多个物料码
- 步骤 3 为运行时校验——引擎运行到需要螺栓物料码的阶段时，前端扫码调用此端点，通过后引擎继续推进
- `trigger` 启动 Actor 线程并投递 TriggerRequest，已 active 的 task 再次 trigger 返回 `task.already_active`
- `trigger` pipeline 校验失败返回具体 `errorCode`（如 `barcode.product_not_matched`），需在 trigger 前做足前端校验
- trigger 成功后通过 SSE `task:state` 事件跟踪工位状态变化

---

## 5. BarcodeValidationResult 状态机

### 产品追溯码验证（validate-product-barcode）

| result | 含义 | 有用字段 |
|---|---|---|
| `MATCHED` | 匹配成功，Engine 已自动创建 | - |
| `WRONG_TASK` | 条码属于另一个任务 | `suggestedTaskId` — 建议跳转的任务 ID |

不匹配任何规则时返回 HTTP 200 + `errorCode: "barcode.product_not_matched"`（`ApiResponse.fail` 格式，data 为 null）。

### 任务级物料码验证（validate-parts-barcode）

| result | 含义 | 有用字段 |
|---|---|---|
| `PASS` | 验证通过，已追加到 context | - |

验证失败时返回 HTTP 200 + 对应 `errorCode`（如 `barcode.material_not_matched`）。

要求 Engine 已存在（先调 validate-product-barcode），否则返回 `barcode.validate_product_first`。

### 螺栓级物料码验证（validate-bolt-barcode）

| result | 含义 | 有用字段 |
|---|---|---|
| `PASS` | 验证通过，已写入当前螺栓 | - |

验证失败时返回 HTTP 200 + 对应 `errorCode`。要求 Engine 已存在且引擎处于运行中。

---

## 6. `check-name` 返回值语义

`GET /api/tasks/check-name?name=xxx` 检查任务名称是否重复。

**容易误解：**

- `data: true` → 名称**已存在**，不可使用
- `data: false` → 名称**可用**

---

## 7. 自动填充字段

以下字段由后端自动处理，**前端不需要传，也不应该依赖前端传**：

| 字段 | 行为 |
|---|---|
| `id` | 新增任务时不传，后端自动生成；更新时必须传 |
| `createTime` | 创建时自动填充当前时间 |
| `modifyTime` | 创建和更新时自动填充当前时间 |
| `deleted` | 软删除标记，MyBatis-Plus 自动过滤已删除记录，前端不需要感知 |

---

## 8. DeferredResult vs ResponseEntity

设备控制 API（enable/disable/parameter-set）使用 `DeferredResult` 异步返回，task CRUD 使用同步 `ResponseEntity`。

**对前端透明**：HTTP 层面无差异，前端不需要区别对待。等待时间较长时（设备硬件响应），接口会更晚返回，但响应格式一致。

---

## 9. 非生产级 API — 不要参考

以下 Controller 是测试用/未完成品，其 API 模式**不能**作为参考：

| Controller | 路径 | 状态 |
|---|---|---|
| `LoginController` | `POST /api/login` | 硬编码测试数据，无实际认证逻辑 |
| `DeviceController` | `/api/devices/*` | 测试用未完成品，响应格式不同于其他 API |

---

## 10. errorCode 与 i18n

### 概述

后端采用 errorCode 驱动的国际化方案：所有业务异常通过 `BusinessException` 抛出，由 `GlobalExceptionHandler`（`com.tightening.i18n` 包）统一拦截转为 `ApiResponse.fail()` 响应。

### ApiResponse 中的 errorCode

失败响应的 `errorCode` 字段为语言无关的点分标识字符串：

```json
{
  "code": 400,
  "errorCode": "task.name.duplicate",
  "message": "Task 名称已存在",
  "data": null
}
```

格式为 `模块.实体.问题描述`（如 `task.name.duplicate`、`device.cmd.timeout`、`barcode.product_not_matched`）。可带参数：`barcode.segment_not_enough:2,5`。

### 前端处理建议

- **展示**：直接使用 `message` 字段——服务端已按请求 locale 返回本地化文案
- **特殊逻辑**：如需对特定错误做分支处理（如条码不匹配时高亮对应输入框），通过 `errorCode` 精确匹配，**不要**用 `message` 字符串匹配
- **上报/日志**：记录 `errorCode` 而非 `message`，便于跨语言检索

### HTTP 状态码约定

| HttpStatus | 工厂方法 | 典型场景 |
|---|---|---|
| 400 | `BusinessException.of()` | 业务校验失败（条码不匹配、格式错误等） |
| 404 | `BusinessException.notFound()` | 实体不存在（task/device 未找到） |
| 409 | `BusinessException.conflict()` | 状态冲突（重复激活、名称重复等） |

### 持久化字段中的 errorCode

`TaskRecord.faultMessage` 和 `export_task.error_message` 等持久化字段存储纯 errorCode 字符串（格式 `errorCode` 或 `errorCode:arg1,arg2`），不含本地化文案。前端展示时需自行翻译或调用 API 获取本地化消息。
