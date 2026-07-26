package com.tightening.lifecycle.capability;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("CapabilityResult")
class CapabilityResultTest {

    @Test
    @DisplayName("pass/skip/interrupt 是单例")
    void singletonsAreIdentityEqual() {
        assertThat(CapabilityResult.pass()).isSameAs(CapabilityResult.pass());
        assertThat(CapabilityResult.skip()).isSameAs(CapabilityResult.skip());
        assertThat(CapabilityResult.interrupt()).isSameAs(CapabilityResult.interrupt());
    }

    @Test
    @DisplayName("fail 携带错误码")
    void failCarriesReason() {
        CapabilityResult r = CapabilityResult.fail("test reason");
        assertThat(r.isFail()).isTrue();
        assertThat(r.errorCode()).isEqualTo("test reason");
    }

    @Test
    @DisplayName("无参 fail errorCode 为 null")
    void failWithoutReasonHasNullReason() {
        CapabilityResult r = CapabilityResult.fail();
        assertThat(r.isFail()).isTrue();
        assertThat(r.errorCode()).isNull();
    }

    @Test
    @DisplayName("fail 每次创建新实例")
    void failCreatesNewInstance() {
        CapabilityResult r1 = CapabilityResult.fail("a");
        CapabilityResult r2 = CapabilityResult.fail("a");
        assertThat(r1).isNotSameAs(r2);
    }

    @Test
    @DisplayName("类型判断方法正确")
    void typeCheckMethods() {
        assertThat(CapabilityResult.pass().isPass()).isTrue();
        assertThat(CapabilityResult.pass().isFail()).isFalse();
        assertThat(CapabilityResult.pass().isSkip()).isFalse();
        assertThat(CapabilityResult.pass().isInterrupt()).isFalse();

        assertThat(CapabilityResult.fail().isPass()).isFalse();
        assertThat(CapabilityResult.fail().isFail()).isTrue();

        assertThat(CapabilityResult.skip().isSkip()).isTrue();
        assertThat(CapabilityResult.interrupt().isInterrupt()).isTrue();
    }
}

@DisplayName("ErrorAction 枚举")
class ErrorActionTest {

    @Test
    @DisplayName("包含四个值")
    void shouldHaveFourValues() {
        assertThat(ErrorAction.values()).hasSize(4);
    }

    @Test
    @DisplayName("default onError 返回 FAIL_STAGE")
    void defaultOnErrorShouldReturnFailStage() {
        Capability cap = mock(Capability.class);
        when(cap.onError(any(), any())).thenCallRealMethod();
        assertThat(cap.onError(null, new RuntimeException()))
            .isEqualTo(ErrorAction.FAIL_STAGE);
    }
}
