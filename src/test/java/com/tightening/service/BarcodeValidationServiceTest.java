package com.tightening.service;

import com.tightening.constant.BarCodeRuleType;
import com.tightening.entity.BarCodeMatchingRule;
import com.tightening.i18n.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("BarcodeValidationService")
class BarcodeValidationServiceTest {

    @Mock BarCodeMatchingRuleService ruleService;
    @Mock BoltPartsBarcodeService partsBarcodeService;

    BarcodeValidationService service;

    @BeforeEach
    void setUp() { service = new BarcodeValidationService(ruleService, partsBarcodeService); }

    @Nested
    @DisplayName("validateProductCode")
    class ValidateProductCode {

        @Test
        @DisplayName("无 PRODUCT_TRACE 规则 → matched")
        void noProductTraceRule() {
            when(ruleService.listByTaskId(1L)).thenReturn(List.of());

            var result = service.validateProductCode(1L, "ABC123");

            assertThat(result.matched()).isTrue();
            assertThat(result.suggestedTaskId()).isNull();
        }

        @Test
        @DisplayName("有规则且位置匹配 → matched")
        void positionMatch() {
            var rule = new BarCodeMatchingRule()
                    .setRuleType(BarCodeRuleType.PRODUCT_TRACE.getCode())
                    .setSegments("[{\"s\":0,\"e\":2,\"v\":\"AB\"}]")
                    .setExpectedLength(6).setProductTaskId(1L);
            when(ruleService.listByTaskId(1L)).thenReturn(List.of(rule));

            var result = service.validateProductCode(1L, "ABC123");

            assertThat(result.matched()).isTrue();
        }

        @Test
        @DisplayName("有规则但不匹配当前 Task → 查其它 Task")
        void wrongTask() {
            var rule1 = new BarCodeMatchingRule()
                    .setRuleType(BarCodeRuleType.PRODUCT_TRACE.getCode())
                    .setSegments("[{\"s\":0,\"e\":1,\"v\":\"X\"}]")
                    .setExpectedLength(6).setProductTaskId(1L);
            when(ruleService.listByTaskId(1L)).thenReturn(List.of(rule1));
            // 模拟全库查询：只有 task 2 匹配
            when(ruleService.findProductTraceRulesExcluding(1L)).thenReturn(List.of(
                new BarCodeMatchingRule()
                    .setRuleType(BarCodeRuleType.PRODUCT_TRACE.getCode())
                    .setSegments("[{\"s\":0,\"e\":1,\"v\":\"A\"}]")
                    .setExpectedLength(6).setProductTaskId(2L)
            ));

            var result = service.validateProductCode(1L, "ABC123");

            assertThat(result.matched()).isFalse();
            assertThat(result.suggestedTaskId()).isEqualTo(2L);
        }
    }

    @Nested
    @DisplayName("validateTaskPartsCode")
    class ValidateTaskPartsCode {

        @Test
        @DisplayName("无 MATERIAL_BARCODE 规则 → true")
        void noRules() {
            when(ruleService.listByTaskId(1L)).thenReturn(List.of());

            assertThat(service.validateTaskPartsCode(1L, "M001", 0)).isTrue();
        }

        @Test
        @DisplayName("全部规则都是 bolt 级别 → true（无 task 级别规则）")
        void allBoltRules() {
            var boltRule = new BarCodeMatchingRule()
                    .setRuleType(BarCodeRuleType.MATERIAL_BARCODE.getCode()).setSeq(1);
            boltRule.setId(10L);
            when(ruleService.listByTaskId(1L)).thenReturn(List.of(boltRule));
            when(partsBarcodeService.findBoltBarcodeRuleIds(1L)).thenReturn(Set.of(10L));

            assertThat(service.validateTaskPartsCode(1L, "M001", 0)).isTrue();
        }

        @Test
        @DisplayName("第一条码匹配 seq=1 → true")
        void firstMatches() {
            var rule = new BarCodeMatchingRule()
                    .setRuleType(BarCodeRuleType.MATERIAL_BARCODE.getCode()).setSeq(1)
                    .setSegments("[{\"s\":0,\"e\":3,\"v\":\"M00\"}]");
            rule.setId(1L);
            when(ruleService.listByTaskId(1L)).thenReturn(List.of(rule));
            when(partsBarcodeService.findBoltBarcodeRuleIds(1L)).thenReturn(Set.of());

            assertThat(service.validateTaskPartsCode(1L, "M001", 0)).isTrue();
        }

        @Test
        @DisplayName("跳过 seq 顺序匹配后续规则 → 抛 must_validate_in_order")
        void skipsOrder() {
            var rule1 = new BarCodeMatchingRule()
                    .setRuleType(BarCodeRuleType.MATERIAL_BARCODE.getCode()).setSeq(1)
                    .setSegments("[{\"s\":0,\"e\":1,\"v\":\"A\"}]");
            rule1.setId(1L);
            var rule2 = new BarCodeMatchingRule()
                    .setRuleType(BarCodeRuleType.MATERIAL_BARCODE.getCode()).setSeq(2)
                    .setSegments("[{\"s\":0,\"e\":3,\"v\":\"M00\"}]");
            rule2.setId(2L);
            when(ruleService.listByTaskId(1L)).thenReturn(List.of(rule1, rule2));
            when(partsBarcodeService.findBoltBarcodeRuleIds(1L)).thenReturn(Set.of());

            assertThatThrownBy(() -> service.validateTaskPartsCode(1L, "M001", 0))
                    .isInstanceOf(BusinessException.class)
                    .extracting("errorCode").isEqualTo("barcode.must_validate_in_order");
        }

        @Test
        @DisplayName("完全不匹配任何 task 规则 → 抛 material_not_matched")
        void noMatchAtAll() {
            var rule = new BarCodeMatchingRule()
                    .setRuleType(BarCodeRuleType.MATERIAL_BARCODE.getCode()).setSeq(1)
                    .setSegments("[{\"s\":0,\"e\":1,\"v\":\"X\"}]");
            rule.setId(1L);
            when(ruleService.listByTaskId(1L)).thenReturn(List.of(rule));
            when(partsBarcodeService.findBoltBarcodeRuleIds(1L)).thenReturn(Set.of());

            assertThatThrownBy(() -> service.validateTaskPartsCode(1L, "M001", 0))
                    .isInstanceOf(BusinessException.class)
                    .extracting("errorCode").isEqualTo("barcode.material_not_matched");
        }
    }

    @Nested
    @DisplayName("validateBoltPartsCode")
    class ValidateBoltPartsCode {

        @Test
        @DisplayName("无 bolt 级别规则 → true")
        void noBoltRules() {
            when(partsBarcodeService.findBoltBarcodeRuleIds(1L)).thenReturn(Set.of());

            assertThat(service.validateBoltPartsCode(1L, "M001")).isTrue();
        }

        @Test
        @DisplayName("有 bolt 规则且匹配 → true")
        void boltRuleMatches() {
            var boltRule = new BarCodeMatchingRule()
                    .setRuleType(BarCodeRuleType.MATERIAL_BARCODE.getCode())
                    .setSegments("[{\"s\":0,\"e\":3,\"v\":\"M00\"}]");
            boltRule.setId(10L);
            when(ruleService.listByTaskId(1L)).thenReturn(List.of(boltRule));
            when(partsBarcodeService.findBoltBarcodeRuleIds(1L)).thenReturn(Set.of(10L));

            assertThat(service.validateBoltPartsCode(1L, "M001")).isTrue();
        }

        @Test
        @DisplayName("有 bolt 规则但不匹配 → false")
        void boltRuleNoMatch() {
            var boltRule = new BarCodeMatchingRule()
                    .setRuleType(BarCodeRuleType.MATERIAL_BARCODE.getCode())
                    .setSegments("[{\"s\":0,\"e\":1,\"v\":\"X\"}]");
            boltRule.setId(10L);
            when(ruleService.listByTaskId(1L)).thenReturn(List.of(boltRule));
            when(partsBarcodeService.findBoltBarcodeRuleIds(1L)).thenReturn(Set.of(10L));

            assertThat(service.validateBoltPartsCode(1L, "M001")).isFalse();
        }

        @Test
        @DisplayName("混合 task+bolt 规则 → 只匹配 bolt 级别")
        void mixedRulesOnlyMatchesBolt() {
            var taskRule = new BarCodeMatchingRule()
                    .setRuleType(BarCodeRuleType.MATERIAL_BARCODE.getCode())
                    .setSegments("[{\"s\":0,\"e\":1,\"v\":\"X\"}]");
            taskRule.setId(1L);
            var boltRule = new BarCodeMatchingRule()
                    .setRuleType(BarCodeRuleType.MATERIAL_BARCODE.getCode())
                    .setSegments("[{\"s\":0,\"e\":3,\"v\":\"M00\"}]");
            boltRule.setId(10L);
            when(ruleService.listByTaskId(1L)).thenReturn(List.of(taskRule, boltRule));
            when(partsBarcodeService.findBoltBarcodeRuleIds(1L)).thenReturn(Set.of(10L));

            assertThat(service.validateBoltPartsCode(1L, "M001")).isTrue();
        }
    }
}
