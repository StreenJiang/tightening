package com.tightening.lifecycle.capability;

import com.tightening.constant.Stage;
import com.tightening.constant.SubState;
import com.tightening.lifecycle.TaskContext;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class WorkstationConfigCheck implements Capability {

    @Override public String id() { return "WorkstationConfigCheck"; }
    @Override public Stage stage() { return Stage.VALIDATION; }
    @Override public SubState subState() { return SubState.VALIDATING; }
    @Override public int priority() { return 0; }

    @Override
    public CapabilityResult execute(TaskContext ctx) {
        if (ctx.getBoltConfigs() == null || ctx.getBoltConfigs().isEmpty()) {
            log.warn("WorkstationConfigCheck FAIL: no bolt configs");
            return CapabilityResult.fail("capability.no_bolts");
        }
        if (ctx.getDeviceRegistry() == null || ctx.getDeviceRegistry().isEmpty()) {
            log.warn("WorkstationConfigCheck FAIL: no devices in registry");
            return CapabilityResult.fail("capability.device_not_ready");
        }
        if (ctx.getTaskData() == null) {
            log.warn("WorkstationConfigCheck FAIL: no task data");
            return CapabilityResult.fail("capability.task_data_missing");
        }
        log.info("WorkstationConfigCheck PASS: {} bolts, {} devices",
                ctx.totalBolts(), ctx.getDeviceRegistry().size());
        return CapabilityResult.pass();
    }
}
