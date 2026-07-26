package com.tightening.lifecycle;

import com.tightening.config.LocalSettings;
import com.tightening.constant.BarCodeRuleType;
import com.tightening.constant.DeviceType;
import com.tightening.device.DeviceRegistry;
import com.tightening.device.contract.ITool;
import com.tightening.entity.BarCodeMatchingRule;
import com.tightening.entity.ProductBolt;
import com.tightening.entity.ProductTask;
import com.tightening.judgment.JudgmentStrategy;
import com.tightening.lifecycle.message.InboundCommand;
import com.baomidou.mybatisplus.extension.conditions.query.LambdaQueryChainWrapper;
import com.tightening.entity.BoltPartsBarcode;
import com.tightening.service.BarCodeMatchingRuleService;
import com.tightening.service.BoltPartsBarcodeService;
import com.tightening.service.ExportTaskService;
import com.tightening.service.TaskRecordService;
import com.tightening.service.TighteningDataService;
import com.tightening.service.SseService;
import org.junit.jupiter.api.AfterEach;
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
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.mock;

@ExtendWith(MockitoExtension.class)
@DisplayName("LifecycleEngineFactory")
class LifecycleEngineFactoryTest {

    @Mock private TaskRecordService taskRecordService;
    @Mock private TighteningDataService tighteningDataService;
    @Mock private ExportTaskService exportTaskService;
    @Mock private LocalSettings settings;
    @Mock private JudgmentStrategy judgmentStrategy;
    @Mock private BarCodeMatchingRuleService barCodeMatchingRuleService;
    @Mock private SseService sseService;
    @Mock private BoltPartsBarcodeService partsBarcodeService;
    @Mock private DeviceRegistry deviceRegistry;
    @Mock private ITool mockTool;

    private LifecycleEngineFactory factory;
    private LifecycleEngine testEngine;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        lenient().when(settings.exportTypes()).thenReturn(List.of("standard_excel"));
        lenient().when(mockTool.id()).thenReturn(1L);
        lenient().when(mockTool.type()).thenReturn(DeviceType.ATLAS_PF4000);
        var barcodeChain = (LambdaQueryChainWrapper<BoltPartsBarcode>) mock(LambdaQueryChainWrapper.class);
        lenient().when(barcodeChain.in(any(), anyCollection())).thenReturn(barcodeChain);
        lenient().when(barcodeChain.list()).thenReturn(List.of());
        lenient().when(partsBarcodeService.lambdaQuery()).thenReturn(barcodeChain);
        factory = new LifecycleEngineFactory(
            taskRecordService, tighteningDataService, exportTaskService, settings,
            Map.of(DeviceType.ATLAS_PF4000, judgmentStrategy), barCodeMatchingRuleService,
            partsBarcodeService, sseService, deviceRegistry);
    }

    @AfterEach
    void tearDown() {
        if (testEngine != null && testEngine.isAlive()) {
            testEngine.shutdown();
        }
    }

    @Test
    @DisplayName("createEngine 返回已组装的引擎")
    void shouldCreateEngineWithContext() {
        var task = new ProductTask();
        task.setId(1L);
        var engine = factory.createEngine(task, List.of(), Map.of(), null, null);

        assertThat(engine).isNotNull();
        assertThat(engine.getContext().getProductTaskId()).isEqualTo(1L);
        assertThat(engine.isAlive()).isFalse();
    }

    @Test
    @DisplayName("有 PRODUCT_TRACE 规则但未提供 productCode → trigger pipeline 应 activation_failed")
    void shouldActivationFailedWhenProductCodeRequiredButMissing() throws Exception {
        var rule = new BarCodeMatchingRule();
        rule.setRuleType(BarCodeRuleType.PRODUCT_TRACE.getCode());
        when(barCodeMatchingRuleService.listByTaskId(1L)).thenReturn(List.of(rule));

        var task = new ProductTask();
        task.setId(1L);
        var bolt = new ProductBolt();
        bolt.setSerialNum(1);
        bolt.setTorqueMin(1.0);
        bolt.setTorqueMax(10.0);

        testEngine = factory.createEngine(task, List.of(bolt),
                Map.of(1L, mockTool), null, null);

        CountDownLatch triggered = new CountDownLatch(1);
        CountDownLatch activationFailed = new CountDownLatch(1);
        CountDownLatch faulted = new CountDownLatch(1);
        testEngine.onTriggered(mId -> triggered.countDown());
        testEngine.onActivationFailed(reason -> activationFailed.countDown());
        testEngine.onFaulted(reason -> faulted.countDown());
        testEngine.start(testEngine.getContext());
        testEngine.postMessage(new InboundCommand.TriggerRequest());

        assertThat(activationFailed.await(3, TimeUnit.SECONDS))
                .as("onActivationFailed should fire when productCode missing but rule exists")
                .isTrue();
        assertThat(faulted.await(500, TimeUnit.MILLISECONDS))
                .as("onFaulted should NOT fire for trigger validation failure")
                .isFalse();
        assertThat(triggered.getCount())
                .as("onTriggered should NOT fire")
                .isEqualTo(1);
    }
}
