package com.tightening.dto;

import org.springframework.lang.Nullable;

public record BarcodeValidationResult(
    String result,
    @Nullable Long suggestedTaskId
) {
    public static BarcodeValidationResult matched() {
        return new BarcodeValidationResult("MATCHED", null);
    }

    public static BarcodeValidationResult wrongTask(Long id) {
        return new BarcodeValidationResult("WRONG_TASK", id);
    }

    public static BarcodeValidationResult pass() {
        return new BarcodeValidationResult("PASS", null);
    }
}
