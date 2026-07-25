package com.tightening.lifecycle;

import com.tightening.constant.BoltState;
import com.tightening.constant.DeviceType;
import com.tightening.constant.LockReason;
import com.tightening.constant.Stage;
import com.tightening.constant.SubState;
import com.tightening.device.contract.IArranger;
import com.tightening.device.contract.IArm;
import com.tightening.device.contract.ISetterSelector;
import com.tightening.device.contract.ITool;
import com.tightening.entity.*;
import com.tightening.judgment.JudgmentResult;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Getter
@Builder
public class TaskContext {

    // ═══ 第一层：核心字段 ═══

    /** 不可变 — Workstation 就绪时注入 */
    private final Long productTaskId;
    private final ProductTask taskData;
    private final List<ProductBolt> boltConfigs;       // 按 serialNum 排序（调用方保证）
    private final Map<Long, ITool> deviceRegistry;
    /** 可变 — 引擎核心代码维护 (volatile 确保 HTTP 线程读取可见性) */
    @Builder.Default @Setter private volatile Stage currentStage = Stage.VALIDATION;
    @Builder.Default @Setter private volatile SubState currentSubState = SubState.IDLE;
    @Builder.Default @Setter private BoltState[] boltStates = new BoltState[0];
    @Builder.Default @Setter private String[] boltPartsCodes = new String[0];
    @Builder.Default @Setter private volatile int currentBoltIndex = 0;
    @Builder.Default @Setter private int currentSideIndex = 0;
    @Builder.Default @Setter private volatile TaskRecord taskRecord = null;
    @Builder.Default private final List<TighteningData> tighteningDataList = new ArrayList<>();
    /** 产品追溯码（触发阶段写入，生命周期内不可变） */
    @Builder.Default @Setter
    private String productCode = null;
    /** 物料码列表（触发阶段写入，生命周期内不可变） */
    @Builder.Default @Setter
    private List<String> partsCodes = null;
    /** boltId → barCodeMatchingRuleId（触发阶段预加载，BoltBarCodeCheck 读取） */
    @Builder.Default
    private final Map<Long, Long> boltBarcodeRuleIds = new HashMap<>();

    // ═══ 子设备注册表 ═══

    @Builder.Default
    private final Map<Long, IArm> armRegistry = new ConcurrentHashMap<>();

    @Builder.Default
    private final Map<Long, ISetterSelector> setterSelectorRegistry = new ConcurrentHashMap<>();

    @Builder.Default
    private final Map<Long, IArranger> arrangerRegistry = new ConcurrentHashMap<>();

    @Builder.Default @Setter private volatile boolean interruptRequested = false;
    @Builder.Default @Setter private volatile String interruptReason = null;

    // ═══ 第二层：管道间传递数据 ═══

    @Builder.Default @Setter private TighteningData currentOperationData = null;
    @Builder.Default @Setter private DeviceType currentDeviceType = null;  // 由 handleTighteningData 从 deviceRegistry 解析
    @Builder.Default @Setter private volatile Integer currentPSet = null;  // SendPSet 写入，仅 SudongX7 等不回传协议使用
    @Builder.Default @Setter private JudgmentResult judgeResult = null;
    @Builder.Default private final Set<LockReason> lockReasons = ConcurrentHashMap.newKeySet();
    @Builder.Default @Setter private volatile boolean boltUnlockOverride = false;

    // ═══ 第三层：Capability 间临时数据 ═══

    @Builder.Default private final Map<String, Object> extras = new ConcurrentHashMap<>();

    // ═══ 崩溃恢复 ═══

    @Builder.Default @Setter private ContextCheckpoint checkpoint = null;

    /** 创建引擎时的请求 locale，用于 SSE 错误消息国际化，null 时回退到中文 */
    @Builder.Default @Setter @Getter(AccessLevel.NONE) private Locale locale = null;

    public Locale getEffectiveLocale() {
        return locale != null ? locale : Locale.SIMPLIFIED_CHINESE;
    }

    // ═══ 便捷方法 ═══

    public ProductBolt currentBolt() {
        if (boltConfigs == null || currentBoltIndex < 0 || currentBoltIndex >= boltConfigs.size()) {
            return null;
        }
        return boltConfigs.get(currentBoltIndex);
    }

    public boolean hasMoreBolts() {
        return boltConfigs != null && currentBoltIndex < boltConfigs.size() - 1;
    }

    public int totalBolts() {
        return boltConfigs != null ? boltConfigs.size() : 0;
    }

    public boolean allBoltsCompleted() {
        return boltStates != null && Arrays.stream(boltStates)
            .allMatch(s -> s == BoltState.JUDGED_OK || s == BoltState.JUDGED_NG);
    }

    public void addPartsCode(String partsCode) {
        if (partsCodes == null) {
            partsCodes = new ArrayList<>();
        }
        partsCodes.add(partsCode);
    }

    public void setPartsCodeForCurrentBolt(String code) {
        if (isValidBoltIndex()) {
            boltPartsCodes[currentBoltIndex] = code;
        }
    }

    private boolean isValidBoltIndex() {
        return boltPartsCodes != null && currentBoltIndex >= 0 && currentBoltIndex < boltPartsCodes.length;
    }
}
