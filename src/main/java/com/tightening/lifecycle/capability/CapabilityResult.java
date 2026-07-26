package com.tightening.lifecycle.capability;

import org.springframework.lang.Nullable;

/**
 * 能力单元执行结果。
 * <p>
 * Pass / Skip / Interrupt 是单例（{@code ==} 比较安全）。
 * Fail 每次创建新实例以携带失败原因，使用 {@link #isFail()} 判断。
 */
public final class CapabilityResult {

    private static final CapabilityResult PASS = new CapabilityResult(false, null);
    private static final CapabilityResult SKIP = new CapabilityResult(false, null);
    private static final CapabilityResult INTERRUPT = new CapabilityResult(false, null);

    private final boolean fail;
    @Nullable
    private final String failReason;

    private CapabilityResult(boolean fail, @Nullable String failReason) {
        this.fail = fail;
        this.failReason = failReason;
    }

    public static CapabilityResult pass() {
        return PASS;
    }

    public static CapabilityResult skip() {
        return SKIP;
    }

    public static CapabilityResult interrupt() {
        return INTERRUPT;
    }

    /** 携带具体失败原因的 Fail。 */
    public static CapabilityResult fail(String reason) {
        return new CapabilityResult(true, reason);
    }

    /** 无原因 Fail，兜底使用通用 i18n。 */
    public static CapabilityResult fail() {
        return new CapabilityResult(true, null);
    }

    public boolean isPass() {
        return this == PASS;
    }

    public boolean isFail() {
        return fail;
    }

    public boolean isSkip() {
        return this == SKIP;
    }

    public boolean isInterrupt() {
        return this == INTERRUPT;
    }

    /** 失败原因，可能为 null（此时应使用通用 i18n）。 */
    @Nullable
    public String failReason() {
        return failReason;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof CapabilityResult that)) return false;
        if (this.fail != that.fail) return false;
        if (!this.fail) return false; // Pass/Skip/Interrupt 不同单例，仅身份相等
        return java.util.Objects.equals(this.failReason, that.failReason);
    }

    @Override
    public int hashCode() {
        if (!this.fail) return System.identityHashCode(this);
        return java.util.Objects.hash(fail, failReason);
    }

    @Override
    public String toString() {
        if (fail) return "Fail" + (failReason != null ? "(" + failReason + ")" : "");
        if (this == PASS) return "Pass";
        if (this == SKIP) return "Skip";
        if (this == INTERRUPT) return "Interrupt";
        return super.toString();
    }
}
