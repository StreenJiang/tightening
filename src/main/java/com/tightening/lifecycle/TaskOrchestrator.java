package com.tightening.lifecycle;

import com.tightening.constant.SseEvents;
import com.tightening.device.DeviceRegistry;
import com.tightening.device.contract.ITool;
import com.tightening.device.event.CurveDataSavedEvent;
import com.tightening.device.event.TighteningDataReceivedEvent;
import com.tightening.entity.ProductBolt;
import com.tightening.entity.ProductTask;
import com.tightening.entity.TighteningData;
import com.tightening.lifecycle.message.DeviceEvent;
import com.tightening.lifecycle.message.InboundCommand;
import com.tightening.lifecycle.message.InboundMessage;
import com.tightening.i18n.BusinessException;
import com.tightening.service.SseService;
import com.tightening.util.Converter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Slf4j
@Component
public class TaskOrchestrator {

    private final LifecycleEngineFactory factory;
    private final DeviceRegistry deviceRegistry;
    private final SseService sseService;

    /** taskId -> 活跃引擎 */
    private final Map<Long, LifecycleEngine> activeEngines = new ConcurrentHashMap<>();
    /** deviceId -> taskId（数据路由用） */
    private final Map<Long, Long> deviceToTaskId = new ConcurrentHashMap<>();

    public TaskOrchestrator(LifecycleEngineFactory factory,
                               DeviceRegistry deviceRegistry,
                               SseService sseService) {
        this.factory = factory;
        this.deviceRegistry = deviceRegistry;
        this.sseService = sseService;
    }

    // === 拧紧数据路由 ===

    @EventListener
    void onTighteningDataReceived(TighteningDataReceivedEvent event) {
        long deviceId = event.getDeviceId();
        Long taskId = deviceToTaskId.get(deviceId);
        if (taskId == null) {
            log.warn("No active task for deviceId={}, dropping tightening data", deviceId);
            return;
        }
        LifecycleEngine engine = activeEngines.get(taskId);
        if (engine == null) {
            log.warn("Engine for taskId={} not alive, dropping tightening data", taskId);
            return;
        }
        TighteningData data = Converter.dto2Entity(event.getData(), TighteningData::new);
        engine.postMessage(new DeviceEvent.TighteningDataReceived(data, deviceId));
    }

    @EventListener
    void onCurveDataSaved(CurveDataSavedEvent event) {
        sseService.emitWorkplace(SseEvents.CURVE_DATA, event.getData());
    }

    // === 触发阶段入口 ===

    /** 创建引擎但不启动（注册回调，放入 activeEngines）。已存在则返回 null。 */
    public LifecycleEngine createEngine(ProductTask task, List<ProductBolt> bolts,
                                         String productCode, List<String> partsCodes) {
        Long taskId = task.getId();
        if (activeEngines.containsKey(taskId)) {
            log.warn("Task {} already active", taskId);
            return null;
        }

        Map<Long, ITool> devices = deviceRegistry.getAllTools().stream()
                .collect(Collectors.toMap(ITool::id, t -> t));
        LifecycleEngine engine = factory.createEngine(
                task, bolts, devices,
                productCode, partsCodes);

        engine.onTriggered(mId -> {
            engine.getContext().getDeviceRegistry().keySet()
                    .forEach(deviceId -> deviceToTaskId.put(deviceId, mId));
            engine.startMonitorTicks();
        });

        engine.onCompleted(recordId -> cleanup(taskId));

        engine.onFaulted(reason -> {
            log.warn("Task {} faulted: {}", taskId, reason);
            cleanup(taskId);
        });

        engine.onActivationFailed(reason -> {
            log.warn("Task {} activation failed: {}", taskId, reason);
            cleanup(taskId);
        });

        engine.onPipelineEvent((type, data) -> sseService.emitWorkplace(type, data));

        LifecycleEngine prev = activeEngines.putIfAbsent(taskId, engine);
        if (prev != null) {
            engine.shutdown();
            log.warn("Concurrent create for task {}, rejected", taskId);
            return null;
        }
        return engine;
    }

    /** 启动已创建的引擎 → 启动 actor → 发送 TriggerRequest。 */
    public void startEngine(Long taskId) {
        LifecycleEngine engine = activeEngines.get(taskId);
        if (engine == null) {
            throw BusinessException.of("task.engine_not_created");
        }
        engine.start(engine.getContext());
        engine.postMessage(new InboundCommand.TriggerRequest());
        log.info("Task {} trigger posted", taskId);
    }

    public LifecycleEngine trigger(ProductTask task, List<ProductBolt> bolts,
                                    String productCode, List<String> partsCodes) {
        LifecycleEngine engine = createEngine(task, bolts, productCode, partsCodes);
        if (engine == null) {
            return null;
        }
        startEngine(task.getId());
        return engine;
    }

    // === 内部辅助 ===

    private void cleanup(Long taskId) {
        activeEngines.remove(taskId);
        deviceToTaskId.values().removeIf(v -> v.equals(taskId));
    }

    /** 关闭并移除已有引擎（用于产品码重扫场景：先废弃旧 engine，再创建新的）。 */
    public void resetEngine(Long taskId) {
        LifecycleEngine engine = activeEngines.get(taskId);
        if (engine != null) {
            engine.shutdown();
            cleanup(taskId);
        }
    }

    public Optional<LifecycleEngine> getActiveEngine(Long taskId) {
        return Optional.ofNullable(activeEngines.get(taskId));
    }

    public void postMessage(Long taskId, InboundMessage msg) {
        LifecycleEngine engine = activeEngines.get(taskId);
        if (engine != null) {
            engine.postMessage(msg);
        } else {
            log.debug("No active engine for taskId={}", taskId);
        }
    }
}
