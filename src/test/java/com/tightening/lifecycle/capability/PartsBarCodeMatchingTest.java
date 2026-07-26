package com.tightening.lifecycle.capability;

import com.tightening.constant.BarCodeRuleType;
import com.tightening.entity.BarCodeMatchingRule;
import com.tightening.entity.ProductTask;
import com.tightening.i18n.BusinessException;
import com.tightening.lifecycle.TaskContext;
import com.tightening.service.BarCodeMatchingRuleService;
import com.tightening.service.BoltPartsBarcodeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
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
@DisplayName("PartsBarCodeMatching")
class PartsBarCodeMatchingTest {

    @Mock BarCodeMatchingRuleService ruleService;
    @Mock BoltPartsBarcodeService partsBarcodeService;
    PartsBarCodeMatching cap;

    @BeforeEach
    void setUp() { cap = new PartsBarCodeMatching(ruleService, partsBarcodeService); }

    @Test
    @DisplayName("id")
    void id() { assertThat(cap.id()).isEqualTo("PartsBarCodeMatching"); }

    @Test
    @DisplayName("无 MATERIAL_BARCODE 规则 → Skip")
    void noRule() {
        var ctx = TaskContext.builder()
                .productTaskId(1L).taskData(new ProductTask())
                .partsCodes(List.of("MAT")).build();
        when(ruleService.listByTaskId(1L)).thenReturn(List.of());
        when(partsBarcodeService.findBoltBarcodeRuleIds(1L)).thenReturn(Set.of());

        assertThat(cap.execute(ctx)).isEqualTo(CapabilityResult.skip());
    }

    @Test
    @DisplayName("有规则 + partsCodes 为空 → 抛 BusinessException")
    void rulePresentNoCode() {
        var ctx = TaskContext.builder()
                .productTaskId(1L).taskData(new ProductTask())
                .partsCodes(null).build();
        when(ruleService.listByTaskId(1L))
                .thenReturn(List.of(new BarCodeMatchingRule()
                        .setRuleType(BarCodeRuleType.MATERIAL_BARCODE.getCode())
                        .setSegments("[{\"s\":0,\"e\":3,\"v\":\"MAT\"}]")));
        when(partsBarcodeService.findBoltBarcodeRuleIds(1L)).thenReturn(Set.of());

        assertThatThrownBy(() -> cap.execute(ctx))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo("barcode.material_code_required");
    }

    @Test
    @DisplayName("有规则 + 匹配 → Pass")
    void ruleMatch() {
        var ctx = TaskContext.builder()
                .productTaskId(1L).taskData(new ProductTask())
                .partsCodes(List.of("MAT456")).build();
        when(ruleService.listByTaskId(1L))
                .thenReturn(List.of(new BarCodeMatchingRule()
                        .setRuleType(BarCodeRuleType.MATERIAL_BARCODE.getCode())
                        .setSegments("[{\"s\":0,\"e\":3,\"v\":\"MAT\"}]")));
        when(partsBarcodeService.findBoltBarcodeRuleIds(1L)).thenReturn(Set.of());

        assertThat(cap.execute(ctx)).isEqualTo(CapabilityResult.pass());
    }

    @Test
    @DisplayName("全部规则都是 bolt 级别 → Skip（无 task 级别规则）")
    void allBoltRules() {
        var ctx = TaskContext.builder()
                .productTaskId(1L).taskData(new ProductTask())
                .partsCodes(List.of("MAT456")).build();
        var boltRule = new BarCodeMatchingRule();
        boltRule.setId(10L);
        boltRule.setRuleType(BarCodeRuleType.MATERIAL_BARCODE.getCode());
        boltRule.setSeq(1);
        boltRule.setSegments("[{\"s\":0,\"e\":3,\"v\":\"MAT\"}]");
        when(ruleService.listByTaskId(1L)).thenReturn(List.of(boltRule));
        when(partsBarcodeService.findBoltBarcodeRuleIds(1L)).thenReturn(Set.of(10L));

        assertThat(cap.execute(ctx)).isEqualTo(CapabilityResult.skip());
    }

    @Test
    @DisplayName("task 规则数量 ≠ partsCodes 数量 → 抛异常")
    void ruleCountMismatch() {
        var ctx = TaskContext.builder()
                .productTaskId(1L).taskData(new ProductTask())
                .partsCodes(List.of("MAT456")).build();
        var rule1 = new BarCodeMatchingRule();
        rule1.setId(1L);
        rule1.setRuleType(BarCodeRuleType.MATERIAL_BARCODE.getCode());
        rule1.setSeq(1);
        rule1.setSegments("[{\"s\":0,\"e\":3,\"v\":\"MAT\"}]");
        var rule2 = new BarCodeMatchingRule();
        rule2.setId(2L);
        rule2.setRuleType(BarCodeRuleType.MATERIAL_BARCODE.getCode());
        rule2.setSeq(2);
        rule2.setSegments("[{\"s\":0,\"e\":3,\"v\":\"XYZ\"}]");
        when(ruleService.listByTaskId(1L)).thenReturn(List.of(rule1, rule2));
        when(partsBarcodeService.findBoltBarcodeRuleIds(1L)).thenReturn(Set.of());

        assertThatThrownBy(() -> cap.execute(ctx))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("task 规则 + 按序匹配 → Pass")
    void sequentialMatch() {
        var ctx = TaskContext.builder()
                .productTaskId(1L).taskData(new ProductTask())
                .partsCodes(List.of("MAT456", "XYZ789")).build();
        var rule1 = new BarCodeMatchingRule();
        rule1.setId(1L);
        rule1.setRuleType(BarCodeRuleType.MATERIAL_BARCODE.getCode());
        rule1.setSeq(1);
        rule1.setSegments("[{\"s\":0,\"e\":3,\"v\":\"MAT\"}]");
        var rule2 = new BarCodeMatchingRule();
        rule2.setId(2L);
        rule2.setRuleType(BarCodeRuleType.MATERIAL_BARCODE.getCode());
        rule2.setSeq(2);
        rule2.setSegments("[{\"s\":0,\"e\":3,\"v\":\"XYZ\"}]");
        when(ruleService.listByTaskId(1L)).thenReturn(List.of(rule1, rule2));
        when(partsBarcodeService.findBoltBarcodeRuleIds(1L)).thenReturn(Set.of());

        assertThat(cap.execute(ctx)).isEqualTo(CapabilityResult.pass());
    }
}
