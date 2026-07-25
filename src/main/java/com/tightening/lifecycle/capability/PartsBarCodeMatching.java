package com.tightening.lifecycle.capability;

import com.tightening.constant.BarCodeRuleType;
import com.tightening.constant.Stage;
import com.tightening.constant.SubState;
import com.tightening.entity.BarCodeMatchingRule;
import com.tightening.i18n.BusinessException;
import com.tightening.lifecycle.TaskContext;
import com.tightening.service.BarCodeMatchingRuleService;
import com.tightening.util.BarcodeMatcher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.List;

@Slf4j
@RequiredArgsConstructor
public class PartsBarCodeMatching implements TriggerCapability {

    private final BarCodeMatchingRuleService ruleService;

    @Override public String id() { return "PartsBarCodeMatching"; }
    @Override public Stage stage() { return Stage.VALIDATION; }
    @Override public SubState subState() { return SubState.VALIDATING; }
    @Override public int priority() { return 2; }

    @Override
    public CapabilityResult execute(TaskContext ctx) {
        List<BarCodeMatchingRule> rules = ruleService.listByTaskId(ctx.getProductTaskId()).stream()
                .filter(r -> r.getRuleType() == BarCodeRuleType.MATERIAL_BARCODE.getCode())
                .toList();

        if (rules.isEmpty()) {
            log.debug("No MATERIAL_BARCODE rule for task {}", ctx.getProductTaskId());
            return CapabilityResult.Skip;
        }

        List<String> codes = ctx.getPartsCodes();
        if (codes == null || codes.isEmpty()) {
            log.warn("MATERIAL_BARCODE rule configured but no partsCodes provided");
            throw BusinessException.of("barcode.material_code_required");
        }

        for (String code : codes) {
            boolean matched = rules.stream().anyMatch(r -> BarcodeMatcher.matches(r, code));
            if (!matched) {
                log.warn("Parts code '{}' does not match any rule", code);
                throw BusinessException.of("barcode.material_not_matched");
            }
        }

        return CapabilityResult.Pass;
    }
}
