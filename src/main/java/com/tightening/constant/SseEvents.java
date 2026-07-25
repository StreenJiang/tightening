package com.tightening.constant;

/** SSE 事件类型常量。 */
public final class SseEvents {
    private SseEvents() {}

    public static final String TASK_STATE = "task:state";
    public static final String BOLT_STATE = "bolt:state";
    public static final String CURVE_DATA = "curve:data";
    public static final String DEVICE_STATUS = "device:status";
}
