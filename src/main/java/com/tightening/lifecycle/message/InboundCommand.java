package com.tightening.lifecycle.message;

public sealed interface InboundCommand extends InboundMessage {

    /** 推进管道到下一个子状态 */
    record AdvancePipeline() implements InboundCommand {}

    /** 中断当前 Task */
    record InterruptTask(String reason) implements InboundCommand {}

    /** 触发激活请求，投递到引擎 inbox */
    record TriggerRequest() implements InboundCommand {}
}
