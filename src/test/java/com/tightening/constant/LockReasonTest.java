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
