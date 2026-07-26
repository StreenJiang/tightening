package com.tightening.lifecycle;

import com.tightening.constant.Stage;
import com.tightening.constant.SubState;
import com.tightening.entity.TaskRecord;
import com.tightening.entity.ProductBolt;
import com.tightening.entity.ProductTask;
import com.tightening.lifecycle.capability.Capability;
import com.tightening.lifecycle.capability.CapabilityResult;
import com.tightening.lifecycle.capability.ErrorAction;
import com.tightening.lifecycle.capability.TriggerCapability;
import com.tightening.lifecycle.message.*;
import com.tightening.service.BarCodeMatchingRuleService;
import com.tightening.service.TaskRecordService;
import com.tightening.constant.SseEvents;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("LifecycleEngine Actor 主循环")
class LifecycleEngineTest {

    @Mock
    private TaskRecordService taskRecordService;

    @Mock
    private BarCodeMatchingRuleService barCodeMatchingRuleService;

    private PipelineDefinition pd;
    private LifecycleEngine engine;

    @BeforeEach
    void setUp() {
        pd = PipelineDefinition.createDefault();
        engine = new LifecycleEngine(pd, taskRecordService, List.of(), List.of(), List.of());
    }

    @Test
    @DisplayName("start() 启动 Actor 线程并设置 alive=true")
    void shouldStartActorThread() throws InterruptedException {
        TaskContext ctx = minimalContext();
        engine.start(ctx);
        Thread.sleep(200);
        assertThat(engine.isAlive()).isTrue();
        engine.postMessage(new EngineInternal.Faulted("stop"));
        Thread.sleep(100);
    }

    @Test
    @DisplayName("Faulted 消息触发 onFaulted 回调")
    void shouldHandleFaultedMessage() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        String[] reason = new String[1];
        engine.onFaulted(r -> { reason[0] = r; latch.countDown(); });

        TaskContext ctx = minimalContext();
        engine.start(ctx);
        engine.postMessage(new EngineInternal.Faulted("test crash"));

        assertThat(latch.await(2, TimeUnit.SECONDS)).isTrue();
        assertThat(reason[0]).isEqualTo("test crash");
    }

    @Test
    @DisplayName("interrupt() 在 FINALIZATION 阶段被忽略")
    void shouldNotInterruptDuringFinalization() throws InterruptedException {
        TaskContext ctx = minimalContext();
        ctx.setCurrentStage(Stage.FINALIZATION);
        engine.start(ctx);
        Thread.sleep(100);
        engine.interrupt("test");
        assertThat(ctx.isInterruptRequested()).isFalse();
        engine.postMessage(new EngineInternal.Faulted("stop"));
    }

    @Test
    @DisplayName("interrupt() 在非 FINALIZATION 阶段设置标志")
    void shouldInterruptOutsideFinalization() throws InterruptedException {
        TaskContext ctx = minimalContext();
        ctx.setCurrentStage(Stage.OPERATION);
        engine.start(ctx);
        Thread.sleep(100);
        engine.interrupt("user requested");
        Thread.sleep(100);
        assertThat(ctx.isInterruptRequested()).isTrue();
        engine.postMessage(new EngineInternal.Faulted("stop"));
    }

    @Test
    @DisplayName("TriggerRequest 初始化 BoltStates 并推进管道")
    void shouldTriggerAndAdvancePipeline() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);

        Capability cap = mock(Capability.class);
        when(cap.id()).thenReturn("test");
        when(cap.stage()).thenReturn(Stage.ACTIVATION);
        when(cap.subState()).thenReturn(SubState.PREPARING);
        when(cap.priority()).thenReturn(0);
        when(cap.precondition(any())).thenReturn(true);
        when(cap.execute(any())).thenAnswer(inv -> {
            latch.countDown();
            return CapabilityResult.pass();
        });

        PipelineDefinition customPd = PipelineDefinition.createDefault();
        customPd.registerCapability(cap).sortByPriority();
        engine = new LifecycleEngine(customPd, taskRecordService, List.of(cap), List.of(), List.of());

        ProductTask pm = new ProductTask();
        pm.setId(1L);
        ProductBolt bolt = new ProductBolt().setSerialNum(1);
        var mockTool = mock(com.tightening.device.contract.ITool.class);
        when(mockTool.id()).thenReturn(1L);
        TaskContext ctx = TaskContext.builder()
            .productTaskId(1L)
            .taskData(pm)
            .boltConfigs(List.of(bolt))
            .deviceRegistry(Map.of(1L, mockTool))

            .build();

        engine.start(ctx);
        engine.postMessage(new InboundCommand.TriggerRequest());
        assertThat(latch.await(3, TimeUnit.SECONDS)).isTrue();
        engine.postMessage(new EngineInternal.Faulted("stop"));
    }

    @Test
    @DisplayName("handleActorCrash 保存 checkpoint 到 DB")
    void shouldSaveCheckpointOnCrash() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);

        Capability cap = mock(Capability.class);
        when(cap.id()).thenReturn("crash-test");
        when(cap.stage()).thenReturn(Stage.OPERATION);
        when(cap.subState()).thenReturn(SubState.STORING);
        when(cap.priority()).thenReturn(0);
        when(cap.precondition(any())).thenReturn(true);
        when(cap.execute(any())).thenThrow(new RuntimeException("boom"));
        when(cap.onError(any(), any())).thenReturn(ErrorAction.FAIL_STAGE);

        PipelineDefinition customPd = PipelineDefinition.createDefault();
        customPd.registerCapability(cap).sortByPriority();
        engine = new LifecycleEngine(customPd, taskRecordService, List.of(cap), List.of(), List.of());
        engine.onFaulted(r -> latch.countDown());

        TaskRecord record = new TaskRecord();
        record.setId(42L);
        ProductTask pm2 = new ProductTask();
        pm2.setId(1L);
        TaskContext ctx = TaskContext.builder()
            .productTaskId(1L)
            .taskData(pm2)
            .boltConfigs(List.of(new ProductBolt().setSerialNum(1)))
            .deviceRegistry(Map.of())
            
            .taskRecord(record)
            .currentStage(Stage.OPERATION)
            .currentSubState(SubState.STORING)
            .build();

        engine.start(ctx);
        Thread.sleep(100);
        engine.postMessage(new InboundCommand.AdvancePipeline());

        assertThat(latch.await(3, TimeUnit.SECONDS)).isTrue();
        verify(taskRecordService, timeout(2000).atLeastOnce())
            .updateSnapshot(eq(42L), anyString());
    }

    @Test
    @DisplayName("VALIDATION 阶段 Capability 失败 → activation_failed（非 faulted）")
    void validationStageFailureEmitsActivationFailed() throws Exception {
        CountDownLatch activationLatch = new CountDownLatch(1);
        String[] capturedReason = new String[1];
        engine.onActivationFailed(r -> { capturedReason[0] = r; activationLatch.countDown(); });

        CountDownLatch faultLatch = new CountDownLatch(1);
        engine.onFaulted(r -> faultLatch.countDown());

        Capability cap = mock(Capability.class);
        when(cap.id()).thenReturn("validation-fail");
        when(cap.stage()).thenReturn(Stage.VALIDATION);
        when(cap.subState()).thenReturn(SubState.VALIDATING);
        when(cap.priority()).thenReturn(0);
        when(cap.precondition(any())).thenReturn(true);
        when(cap.execute(any())).thenReturn(CapabilityResult.fail("capability.no_bolts"));

        PipelineDefinition customPd = PipelineDefinition.createDefault();
        customPd.registerCapability(cap).sortByPriority();
        engine = new LifecycleEngine(customPd, taskRecordService, List.of(cap), List.of(), List.of());
        engine.onActivationFailed(r -> { capturedReason[0] = r; activationLatch.countDown(); });
        engine.onFaulted(r -> faultLatch.countDown());

        TaskContext ctx = minimalContext();
        ctx.setCurrentStage(Stage.VALIDATION);
        ctx.setCurrentSubState(SubState.VALIDATING);
        engine.start(ctx);
        engine.postMessage(new InboundCommand.AdvancePipeline());

        assertThat(activationLatch.await(3, TimeUnit.SECONDS)).as("activation_fired").isTrue();
        assertThat(faultLatch.await(500, TimeUnit.MILLISECONDS)).as("fault_should_not_fire").isFalse();
        assertThat(ctx.getCurrentSubState()).isNotEqualTo(SubState.FAULTED);
    }

    @Test
    @DisplayName("ACTIVATION 阶段 Capability 失败 → faulted（非 activation_failed）")
    void activationStageFailureEmitsFaulted() throws Exception {
        CountDownLatch activationLatch = new CountDownLatch(1);
        CountDownLatch faultLatch = new CountDownLatch(1);
        String[] faultReason = new String[1];
        engine.onActivationFailed(r -> activationLatch.countDown());
        engine.onFaulted(r -> { faultReason[0] = r; faultLatch.countDown(); });

        Capability cap = mock(Capability.class);
        when(cap.id()).thenReturn("activation-fail");
        when(cap.stage()).thenReturn(Stage.ACTIVATION);
        when(cap.subState()).thenReturn(SubState.PREPARING);
        when(cap.priority()).thenReturn(0);
        when(cap.precondition(any())).thenReturn(true);
        when(cap.execute(any())).thenReturn(CapabilityResult.fail("capability.no_bolts"));

        PipelineDefinition customPd = PipelineDefinition.createDefault();
        customPd.registerCapability(cap).sortByPriority();
        engine = new LifecycleEngine(customPd, taskRecordService, List.of(cap), List.of(), List.of());
        engine.onActivationFailed(r -> activationLatch.countDown());
        engine.onFaulted(r -> { faultReason[0] = r; faultLatch.countDown(); });

        TaskRecord record = new TaskRecord();
        record.setId(42L);
        TaskContext ctx = minimalContext();
        ctx.setTaskRecord(record);
        ctx.setCurrentStage(Stage.ACTIVATION);
        ctx.setCurrentSubState(SubState.PREPARING);
        engine.start(ctx);
        engine.postMessage(new InboundCommand.AdvancePipeline());

        assertThat(faultLatch.await(3, TimeUnit.SECONDS)).as("fault_should_fire").isTrue();
        assertThat(activationLatch.await(500, TimeUnit.MILLISECONDS)).as("activation_should_not_fire").isFalse();
        assertThat(faultReason[0]).isNotNull();
    }

    @Test
    @DisplayName("Trigger Capability 失败 → activation_failed")
    void triggerFailureEmitsActivationFailed() throws Exception {
        CountDownLatch activationLatch = new CountDownLatch(1);
        engine.onActivationFailed(r -> activationLatch.countDown());

        TriggerCapability triggerCap = mock(TriggerCapability.class);
        when(triggerCap.id()).thenReturn("ProductBarCodeCheck");
        when(triggerCap.stage()).thenReturn(Stage.VALIDATION);
        when(triggerCap.subState()).thenReturn(SubState.VALIDATING);
        when(triggerCap.priority()).thenReturn(0);
        when(triggerCap.precondition(any())).thenReturn(true);
        when(triggerCap.execute(any())).thenReturn(CapabilityResult.fail("barcode.product_not_matched"));

        engine = new LifecycleEngine(PipelineDefinition.createDefault(), taskRecordService,
                List.of(), List.of(), List.of(triggerCap));
        engine.onActivationFailed(r -> activationLatch.countDown());

        TaskContext ctx = minimalContext();
        engine.start(ctx);
        engine.postMessage(new InboundCommand.TriggerRequest());

        assertThat(activationLatch.await(3, TimeUnit.SECONDS)).as("activation_failed_fired").isTrue();
    }

    @Test
    @DisplayName("activation_failed 不调用 markFaulted 和 updateSnapshot")
    void activationFailedDoesNotWriteToDb() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        engine.onActivationFailed(r -> latch.countDown());

        Capability cap = mock(Capability.class);
        when(cap.id()).thenReturn("validation-fail");
        when(cap.stage()).thenReturn(Stage.VALIDATION);
        when(cap.subState()).thenReturn(SubState.VALIDATING);
        when(cap.priority()).thenReturn(0);
        when(cap.precondition(any())).thenReturn(true);
        when(cap.execute(any())).thenReturn(CapabilityResult.fail("capability.no_bolts"));

        PipelineDefinition customPd = PipelineDefinition.createDefault();
        customPd.registerCapability(cap).sortByPriority();
        engine = new LifecycleEngine(customPd, taskRecordService, List.of(cap), List.of(), List.of());
        engine.onActivationFailed(r -> latch.countDown());

        TaskContext ctx = minimalContext();
        ctx.setCurrentStage(Stage.VALIDATION);
        ctx.setCurrentSubState(SubState.VALIDATING);
        engine.start(ctx);
        engine.postMessage(new InboundCommand.AdvancePipeline());

        assertThat(latch.await(3, TimeUnit.SECONDS)).isTrue();
        verify(taskRecordService, never()).markFaulted(anyLong(), anyString());
        verify(taskRecordService, never()).updateSnapshot(anyLong(), anyString());
    }

    @Test
    @DisplayName("activation_failed 不设 SubState FAULTED")
    void activationFailedDoesNotSetFaultedSubState() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        engine.onActivationFailed(r -> latch.countDown());

        Capability cap = mock(Capability.class);
        when(cap.id()).thenReturn("validation-fail");
        when(cap.stage()).thenReturn(Stage.VALIDATION);
        when(cap.subState()).thenReturn(SubState.VALIDATING);
        when(cap.priority()).thenReturn(0);
        when(cap.precondition(any())).thenReturn(true);
        when(cap.execute(any())).thenReturn(CapabilityResult.fail("capability.no_bolts"));

        PipelineDefinition customPd = PipelineDefinition.createDefault();
        customPd.registerCapability(cap).sortByPriority();
        engine = new LifecycleEngine(customPd, taskRecordService, List.of(cap), List.of(), List.of());
        engine.onActivationFailed(r -> latch.countDown());

        TaskContext ctx = minimalContext();
        ctx.setCurrentStage(Stage.VALIDATION);
        ctx.setCurrentSubState(SubState.VALIDATING);
        engine.start(ctx);
        engine.postMessage(new InboundCommand.AdvancePipeline());

        assertThat(latch.await(3, TimeUnit.SECONDS)).isTrue();
        assertThat(ctx.getCurrentSubState()).isNotEqualTo(SubState.FAULTED);
    }

    private static TaskContext minimalContext() {
        ProductTask pm = new ProductTask();
        pm.setId(1L);
        return TaskContext.builder()
            .productTaskId(1L)
            .taskData(pm)
            .boltConfigs(List.of())
            .deviceRegistry(Map.of())
            
            .build();
    }
}
