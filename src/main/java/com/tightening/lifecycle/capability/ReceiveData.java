package com.tightening.lifecycle.capability;

import com.tightening.constant.DeviceType;
import com.tightening.constant.Stage;
import com.tightening.constant.SubState;
import com.tightening.entity.TighteningData;
import com.tightening.lifecycle.TaskContext;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class ReceiveData implements Capability {

    @Override public String id() { return "ReceiveData"; }
    @Override public Stage stage() { return Stage.OPERATION; }
    @Override public SubState subState() { return SubState.TIGHTENING_RECEIVED; }
    @Override public int priority() { return 0; }

    @Override
    public boolean precondition(TaskContext ctx) {
        if (ctx.getCurrentDeviceType() == DeviceType.SUDONG_X7) return false;
        return true;
    }

    @Override
    public CapabilityResult execute(TaskContext ctx) {
        TighteningData data = ctx.getCurrentOperationData();
        if (data == null) {
            log.warn("ReceiveData FAIL: no current operation data");
            return CapabilityResult.fail("capability.no_tightening_data");
        }
        if (data.getTighteningId() <= 0) {
            log.warn("ReceiveData FAIL: invalid tighteningId={}", data.getTighteningId());
            return CapabilityResult.fail("capability.invalid_tightening_id");
        }
        log.debug("ReceiveData PASS: tighteningId={}", data.getTighteningId());
        return CapabilityResult.pass();
    }
}
