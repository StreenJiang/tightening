package com.tightening.lifecycle.monitor;

import com.tightening.constant.LockReason;
import com.tightening.constant.SseEvents;
import com.tightening.device.contract.ITool;
import com.tightening.lifecycle.TaskContext;
import com.tightening.service.SseService;
import lombok.extern.slf4j.Slf4j;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.Set;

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

        // 发送硬件 lock/unlock 命令（逐工具）
        boolean stateChanged = false;
        for (ITool tool : ctx.getDeviceRegistry().values()) {
            boolean currentlyLocked = !tool.isUnlocked();
            if (shouldLock == currentlyLocked) continue;

            stateChanged = true;
            if (shouldLock) {
                tool.sendLock();
                log.debug("LockStateMonitor: lock — reasons: {}", ctx.getLockReasons());
            } else {
                tool.sendUnlock();
                log.debug("LockStateMonitor: unlock");
            }
        }

        // SSE：lockReasons 内容变化或硬件状态变化时推送
        if (shouldLock) {
            Set<String> currentReasons = LockReason.toKeySet(ctx.getLockReasons());
            if (stateChanged || !currentReasons.equals(lastSentLockReasons)) {
                emitToolDisabled(currentReasons);
            }
        } else if (stateChanged) {
            emitToolEnabled();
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
}
