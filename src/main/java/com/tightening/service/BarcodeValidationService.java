package com.tightening.service;

import com.tightening.constant.BarCodeRuleType;
import com.tightening.entity.BarCodeMatchingRule;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import com.tightening.i18n.BusinessException;
import com.tightening.util.BarcodeMatcher;
import java.util.List;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class BarcodeValidationService {

    private final BarCodeMatchingRuleService ruleService;
    private final BoltPartsBarcodeService partsBarcodeService;

    public record ProductCodeResult(boolean matched, Long suggestedTaskId) {
        public static ProductCodeResult matchedOk() { return new ProductCodeResult(true, null); }
        public static ProductCodeResult notMatched() { return new ProductCodeResult(false, null); }
        public static ProductCodeResult wrongTask(Long id) { return new ProductCodeResult(false, id); }
    }

    public ProductCodeResult validateProductCode(Long taskId, String productCode) {
        List<BarCodeMatchingRule> rules = ruleService.listByTaskId(taskId).stream()
                .filter(r -> r.getRuleType() == BarCodeRuleType.PRODUCT_TRACE.getCode())
                .toList();

        if (rules.isEmpty()) return ProductCodeResult.matchedOk();
        if (rules.stream().anyMatch(r -> BarcodeMatcher.matches(r, productCode))) return ProductCodeResult.matchedOk();

        List<BarCodeMatchingRule> otherRules = ruleService.findProductTraceRulesExcluding(taskId);
        return otherRules.stream()
                .filter(r -> BarcodeMatcher.matches(r, productCode))
                .findFirst()
                .map(r -> ProductCodeResult.wrongTask(r.getProductTaskId()))
                .orElse(ProductCodeResult.notMatched());
    }

    /** task 级别物料码顺序校验。alreadyMatchedCount = context 中已通过的条码数 */
    public boolean validateTaskPartsCode(Long taskId, String partsCode, int alreadyMatchedCount) {
        List<BarCodeMatchingRule> taskRules = getTaskMaterialRules(taskId);
        if (taskRules.isEmpty()) return true;
        if (partsCode == null) throw BusinessException.of("barcode.material_not_matched");

        int expectedSeq = alreadyMatchedCount + 1;

        // 检查是否匹配期望 seq 的规则
        var expectedRule = taskRules.stream()
                .filter(r -> r.getSeq() != null && r.getSeq() == expectedSeq)
                .findFirst();
        if (expectedRule.isPresent() && BarcodeMatcher.matches(expectedRule.get(), partsCode)) {
            return true;
        }

        // 检查是否匹配了更后面的规则
        boolean matchesLater = taskRules.stream()
                .anyMatch(r -> r.getSeq() != null && r.getSeq() > expectedSeq
                        && BarcodeMatcher.matches(r, partsCode));
        if (matchesLater) {
            throw BusinessException.of("barcode.must_validate_in_order");
        }

        throw BusinessException.of("barcode.material_not_matched");
    }

    /** bolt 级别物料码校验，无顺序要求 */
    public boolean validateBoltPartsCode(Long taskId, String partsCode) {
        Set<Long> boltRuleIds = partsBarcodeService.findBoltBarcodeRuleIds(taskId);
        if (boltRuleIds.isEmpty()) return true;

        List<BarCodeMatchingRule> allRules = getMaterialBarcodeRules(taskId);
        return partsCode != null && allRules.stream()
                .filter(r -> boltRuleIds.contains(r.getId()))
                .anyMatch(r -> BarcodeMatcher.matches(r, partsCode));
    }

    private List<BarCodeMatchingRule> getMaterialBarcodeRules(Long taskId) {
        return ruleService.listByTaskId(taskId).stream()
                .filter(r -> r.getRuleType() == BarCodeRuleType.MATERIAL_BARCODE.getCode())
                .toList();
    }

    /** task 级别物料码规则 = 所有 MATERIAL_BARCODE 规则中排除 bolt 关联的 */
    private List<BarCodeMatchingRule> getTaskMaterialRules(Long taskId) {
        List<BarCodeMatchingRule> allRules = getMaterialBarcodeRules(taskId);
        if (allRules.isEmpty()) return List.of();

        Set<Long> boltRuleIds = partsBarcodeService.findBoltBarcodeRuleIds(taskId);
        return allRules.stream()
                .filter(r -> !boltRuleIds.contains(r.getId()))
                .toList();
    }
}
