package com.tightening.lifecycle.capability;

import com.tightening.constant.BarCodeRuleType;
import com.tightening.constant.Stage;
import com.tightening.constant.SubState;
import com.tightening.entity.BarCodeMatchingRule;
import com.tightening.i18n.BusinessException;
import com.tightening.lifecycle.TaskContext;
import com.tightening.service.BarCodeMatchingRuleService;
import com.tightening.service.BoltPartsBarcodeService;
import com.tightening.util.BarcodeMatcher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.List;
import java.util.Set;

@Slf4j
@RequiredArgsConstructor
public class PartsBarCodeMatching implements TriggerCapability {

    private final BarCodeMatchingRuleService ruleService;
    private final BoltPartsBarcodeService partsBarcodeService;

    @Override public String id() { return "PartsBarCodeMatching"; }
    @Override public Stage stage() { return Stage.VALIDATION; }
    @Override public SubState subState() { return SubState.VALIDATING; }
    @Override public int priority() { return 2; }

    @Override
    public CapabilityResult execute(TaskContext ctx) {
        List<BarCodeMatchingRule> allRules = ruleService.listByTaskId(ctx.getProductTaskId()).stream()
                .filter(r -> r.getRuleType() == BarCodeRuleType.MATERIAL_BARCODE.getCode())
                .toList();

        Set<Long> boltRuleIds = partsBarcodeService.findBoltBarcodeRuleIds(ctx.getProductTaskId());
        List<BarCodeMatchingRule> taskRules = allRules.stream()
                .filter(r -> r.getId() == null || !boltRuleIds.contains(r.getId()))
                .toList();

        if (taskRules.isEmpty()) {
            log.debug("No task-level MATERIAL_BARCODE rule for task {}", ctx.getProductTaskId());
            return CapabilityResult.skip();
        }

        List<String> codes = ctx.getPartsCodes();
        if (codes == null || codes.isEmpty()) {
            log.warn("Task-level barcode rules configured but no partsCodes provided");
            throw BusinessException.of("barcode.material_code_required");
        }
        if (codes.size() != taskRules.size()) {
            log.warn("Expected {} partsCodes but got {}", taskRules.size(), codes.size());
            throw BusinessException.of("barcode.material_not_matched");
        }

        for (int i = 0; i < codes.size(); i++) {
            if (!BarcodeMatcher.matches(taskRules.get(i), codes.get(i))) {
                log.warn("Parts code '{}' does not match rule seq={}", codes.get(i), taskRules.get(i).getSeq());
                throw BusinessException.of("barcode.material_not_matched");
            }
        }

        return CapabilityResult.pass();
    }
}
