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

import static org.assertj.core.api.Assertions.assertThat;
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

        // 第一次: tool unlocked, 触发 lock + SSE
        when(tool.isUnlocked()).thenReturn(true);
        monitor.execute(ctx);
        verify(tool, times(1)).sendLock();
        verify(sseService, times(1)).emitWorkplace(any(), any());

        // 第二次: 工具已 lock + 相同 reasons → 不重复发
        when(tool.isUnlocked()).thenReturn(false);
        monitor.execute(ctx);

        verify(tool, times(1)).sendLock(); // 仍是 1 次
        verify(sseService, times(1)).emitWorkplace(any(), any()); // 仍是 1 次
    }

    @Test
    @DisplayName("lockReasons 内容变化 → 即使工具已 lock 也要重推 tool_disabled")
    void shouldReemitWhenReasonsChanged() {
        var ctx = ctxWithTool(tool);
        ctx.getLockReasons().add(LockReason.SCREW_FEEDING);
        when(tool.isUnlocked()).thenReturn(true);

        monitor.execute(ctx);
        verify(tool, times(1)).sendLock();
        verify(sseService, times(1)).emitWorkplace(eq(SseEvents.TASK_STATE), any());

        when(tool.isUnlocked()).thenReturn(false);
        ctx.getLockReasons().add(LockReason.SOCKET_SELECTING);

        monitor.execute(ctx);
        verify(tool, times(1)).sendLock();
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
