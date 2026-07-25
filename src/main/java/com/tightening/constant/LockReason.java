package com.tightening.constant;

import lombok.Getter;

import java.util.Set;
import java.util.stream.Collectors;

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

    public static Set<String> toKeySet(Set<LockReason> reasons) {
        return reasons.stream()
            .map(LockReason::getKey)
            .collect(Collectors.toSet());
    }
}
