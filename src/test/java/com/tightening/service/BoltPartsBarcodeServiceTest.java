package com.tightening.service;

import com.tightening.mapper.BoltPartsBarcodeMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("BoltPartsBarcodeService")
class BoltPartsBarcodeServiceTest {

    @Mock BoltPartsBarcodeMapper mapper;

    BoltPartsBarcodeService service;

    @BeforeEach
    void setUp() {
        service = new BoltPartsBarcodeService();
        ReflectionTestUtils.setField(service, "baseMapper", mapper);
    }

    @Test
    @DisplayName("有 bolt 规则 → 返回 ID 集合")
    void returnsRuleIds() {
        when(mapper.findBoltBarcodeRuleIdsByTaskId(1L)).thenReturn(List.of(10L, 20L));

        Set<Long> result = service.findBoltBarcodeRuleIds(1L);

        assertThat(result).containsExactlyInAnyOrder(10L, 20L);
    }

    @Test
    @DisplayName("无 bolt 规则 → 返回空集合")
    void emptyWhenNoRules() {
        when(mapper.findBoltBarcodeRuleIdsByTaskId(1L)).thenReturn(List.of());

        Set<Long> result = service.findBoltBarcodeRuleIds(1L);

        assertThat(result).isEmpty();
    }
}
