# 物料码顺序校验 & 引擎生命周期修复 实现计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 实现 task 级别物料码 seq 顺序校验（保存时+运行时），区分 task/bolt 级别规则，修复引擎故障后被静默移除的 bug。

**Architecture:** 三表 join 查 bolt 级别规则 ID 集合作为区分依据；`BarcodeValidationService` 拆分为 task/bolt 两套校验方法；`PartsBarCodeMatching` 过滤为 task 级别；`TriggerRequest` 无参化 + `onFaulted` 保留引擎引用。

**Tech Stack:** Java 21, Spring Boot 3.5.10, MyBatis-Plus 3.5.16, MyBatis @Select, JUnit 5 + AssertJ + Mockito, Flyway

## Global Constraints

- 禁止全限定类名，所有类型通过 import 导入
- 匹配现有代码风格（Lombok、`@Slf4j`、JUnit 5 `@Nested`）
- 所有测试使用 AssertJ 断言 + Mockito mock
- 所有用户可见消息必须 i18n（`messages.properties` + `messages_en.properties`）
- 修改现有测试时保持其原有测试意图，只适配新签名

---

### Task 1: BoltPartsBarcodeMapper 三表 join 查询

**Files:**
- Modify: `src/main/java/com/tightening/mapper/BoltPartsBarcodeMapper.java`
- Modify: `src/main/java/com/tightening/service/BoltPartsBarcodeService.java`

**Interfaces:**
- Produces: `BoltPartsBarcodeMapper.findBoltBarcodeRuleIdsByTaskId(Long taskId): List<Long>` — 查某 task 下所有 bolt 关联的 barCodeMatchingRuleId
- Produces: `BoltPartsBarcodeService.findBoltBarcodeRuleIds(Long taskId): Set<Long>` — Service 层包装，返回去重集合

- [ ] **Step 1: 在 Mapper 接口新增查询方法**

```java
// BoltPartsBarcodeMapper.java — 在接口内新增
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import java.util.List;

@Select("""
    <script>
    SELECT DISTINCT bpb.bar_code_matching_rule_id
    FROM bolt_parts_barcode bpb
    JOIN product_bolt pb ON bpb.product_bolt_id = pb.id AND pb.deleted = 0
    JOIN product_side ps ON pb.product_side_id = ps.id AND ps.deleted = 0
    WHERE ps.product_task_id = #{taskId}
      AND bpb.deleted = 0
    </script>
    """)
List<Long> findBoltBarcodeRuleIdsByTaskId(@Param("taskId") Long taskId);
```

- [ ] **Step 2: 在 Service 层新增包装方法**

```java
// BoltPartsBarcodeService.java — 在类内新增
import java.util.Set;
import java.util.HashSet;

public Set<Long> findBoltBarcodeRuleIds(Long taskId) {
    List<Long> ids = baseMapper.findBoltBarcodeRuleIdsByTaskId(taskId);
    return ids.isEmpty() ? Set.of() : new HashSet<>(ids);
}
```

- [ ] **Step 3: 写测试验证 SQL 执行**

```java
// 新建 src/test/java/com/tightening/service/BoltPartsBarcodeServiceTest.java
package com.tightening.service;

import com.tightening.entity.BoltPartsBarcode;
import com.tightening.mapper.BoltPartsBarcodeMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("BoltPartsBarcodeService")
class BoltPartsBarcodeServiceTest {

    @Mock BoltPartsBarcodeMapper mapper;
    @InjectMocks BoltPartsBarcodeService service;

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
```

- [ ] **Step 4: 运行测试，确认通过**

Run: `mvn test -pl . -Dtest=BoltPartsBarcodeServiceTest -DfailIfNoTests=false -q`

- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/tightening/mapper/BoltPartsBarcodeMapper.java \
        src/main/java/com/tightening/service/BoltPartsBarcodeService.java \
        src/test/java/com/tightening/service/BoltPartsBarcodeServiceTest.java
git commit -m "feat: add BoltPartsBarcodeMapper join query for bolt barcode rule IDs"
```

---

### Task 2: 基础清理 — partNumber 删除 + Flyway + i18n

**Files:**
- Modify: `src/main/java/com/tightening/entity/BarCodeMatchingRule.java:21`
- Modify: `src/main/java/com/tightening/dto/BarCodeRuleDetailItem.java:18`
- Create: `src/main/resources/db/migration/V1.0.27__drop_part_number.sql`
- Modify: `src/main/resources/i18n/messages.properties`
- Modify: `src/main/resources/i18n/messages_en.properties`

**Interfaces:**
- Produces: 删除 `BarCodeMatchingRule.partNumber` / `BarCodeRuleDetailItem.partNumber`
- Produces: 新增 i18n key `barcode.must_validate_in_order`, `barcode.seq_not_sequential`

- [ ] **Step 1: 删除 entity 的 partNumber 字段**

```java
// BarCodeMatchingRule.java — 删除这一行
private String partNumber;
```

- [ ] **Step 2: 删除 DTO 的 partNumber 字段**

```java
// BarCodeRuleDetailItem.java — 删除这一行
private String partNumber;
```

- [ ] **Step 3: 创建 Flyway 迁移**

```sql
-- V1.0.27__drop_part_number.sql
ALTER TABLE bar_code_matching_rule DROP COLUMN part_number;
```

- [ ] **Step 4: 新增 i18n key**

```properties
# messages.properties 新增:
barcode.must_validate_in_order=必须按顺序校验物料码
barcode.seq_not_sequential=物料码序号必须从1开始紧密排列
```

```properties
# messages_en.properties 新增:
barcode.must_validate_in_order=Material codes must be validated in order
barcode.seq_not_sequential=Material code sequence numbers must start from 1 and be consecutive
```

- [ ] **Step 5: 编译验证 — 删除字段后无编译错误**

Run: `mvn compile -q`

- [ ] **Step 6: Commit**

```bash
git add src/main/java/com/tightening/entity/BarCodeMatchingRule.java \
        src/main/java/com/tightening/dto/BarCodeRuleDetailItem.java \
        src/main/resources/db/migration/V1.0.27__drop_part_number.sql \
        src/main/resources/i18n/messages.properties \
        src/main/resources/i18n/messages_en.properties
git commit -m "feat: drop partNumber field, add i18n keys for barcode seq validation"
```

---

### Task 3: 保存时 seq 序列校验

**Files:**
- Modify: `src/main/java/com/tightening/service/TaskConfigValidator.java`
- Modify: `src/main/java/com/tightening/service/ProductTaskService.java:216-248`

**Interfaces:**
- Consumes: `BarCodeRuleDetailItem.getSeq()`, `BarCodeRuleDetailItem.getRuleType()`
- Produces: `TaskConfigValidator.validateMaterialBarcodeSeq(List<BarCodeRuleDetailItem> rules)` — 校验 seq 从 1 开始连续

- [ ] **Step 1: 写测试**

```java
// src/test/java/com/tightening/service/TaskConfigValidatorTest.java 内新增 Nested class
import com.tightening.dto.BarCodeRuleDetailItem;
import com.tightening.constant.BarCodeRuleType;

@Nested
@DisplayName("validateMaterialBarcodeSeq")
class ValidateMaterialBarcodeSeq {

    @Test
    @DisplayName("空列表 → 通过")
    void emptyListPasses() {
        assertThatCode(() -> validator.validateMaterialBarcodeSeq(List.of()))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("无 MATERIAL_BARCODE 规则 → 通过")
    void onlyProductTracePasses() {
        var rules = List.of(
            new BarCodeRuleDetailItem().setRuleType(BarCodeRuleType.PRODUCT_TRACE).setSeq(10)
        );
        assertThatCode(() -> validator.validateMaterialBarcodeSeq(rules))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("seq 从 1 开始连续 → 通过")
    void sequentialPasses() {
        var rules = List.of(
            new BarCodeRuleDetailItem().setRuleType(BarCodeRuleType.MATERIAL_BARCODE).setSeq(1),
            new BarCodeRuleDetailItem().setRuleType(BarCodeRuleType.MATERIAL_BARCODE).setSeq(2),
            new BarCodeRuleDetailItem().setRuleType(BarCodeRuleType.MATERIAL_BARCODE).setSeq(3)
        );
        assertThatCode(() -> validator.validateMaterialBarcodeSeq(rules))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("seq 不从 1 开始 → 抛异常")
    void notStartingFromOneThrows() {
        var rules = List.of(
            new BarCodeRuleDetailItem().setRuleType(BarCodeRuleType.MATERIAL_BARCODE).setSeq(2),
            new BarCodeRuleDetailItem().setRuleType(BarCodeRuleType.MATERIAL_BARCODE).setSeq(3)
        );
        assertThatThrownBy(() -> validator.validateMaterialBarcodeSeq(rules))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo("barcode.seq_not_sequential");
    }

    @Test
    @DisplayName("seq 不连续 → 抛异常")
    void nonConsecutiveThrows() {
        var rules = List.of(
            new BarCodeRuleDetailItem().setRuleType(BarCodeRuleType.MATERIAL_BARCODE).setSeq(1),
            new BarCodeRuleDetailItem().setRuleType(BarCodeRuleType.MATERIAL_BARCODE).setSeq(3)
        );
        assertThatThrownBy(() -> validator.validateMaterialBarcodeSeq(rules))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo("barcode.seq_not_sequential");
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `mvn test -pl . -Dtest=TaskConfigValidatorTest -DfailIfNoTests=false -q`
Expected: FAIL — 方法未定义

- [ ] **Step 3: 在 TaskConfigValidator 实现方法**

```java
// TaskConfigValidator.java — 新增方法
import com.tightening.constant.BarCodeRuleType;
import com.tightening.dto.BarCodeRuleDetailItem;

public void validateMaterialBarcodeSeq(List<BarCodeRuleDetailItem> rules) {
    if (rules == null || rules.isEmpty()) return;

    List<Integer> seqs = rules.stream()
            .filter(r -> BarCodeRuleType.MATERIAL_BARCODE == r.getRuleType())
            .map(BarCodeRuleDetailItem::getSeq)
            .filter(s -> s != null)
            .sorted()
            .toList();

    if (seqs.isEmpty()) return;
    if (seqs.get(0) != 1) throw BusinessException.of("barcode.seq_not_sequential");
    for (int i = 1; i < seqs.size(); i++) {
        if (seqs.get(i) != seqs.get(i - 1) + 1) {
            throw BusinessException.of("barcode.seq_not_sequential");
        }
    }
}
```

- [ ] **Step 4: 运行测试确认通过**

Run: `mvn test -pl . -Dtest=TaskConfigValidatorTest -DfailIfNoTests=false -q`

- [ ] **Step 5: 在 ProductTaskService.saveTask 中调用**

```java
// ProductTaskService.saveTask — 在 validator.validateBarcodeRules(result.rules()) 之前插入
validator.validateMaterialBarcodeSeq(
    dto.getBarcodeRules() != null
        ? dto.getBarcodeRules().stream()
            .filter(r -> BarCodeRuleType.MATERIAL_BARCODE == r.getRuleType())
            .toList()
        : List.of()
);
```

- [ ] **Step 6: 运行全部测试确认无回归**

Run: `mvn test -q`

- [ ] **Step 7: Commit**

```bash
git add src/main/java/com/tightening/service/TaskConfigValidator.java \
        src/main/java/com/tightening/service/ProductTaskService.java \
        src/test/java/com/tightening/service/TaskConfigValidatorTest.java
git commit -m "feat: validate material barcode seq must start from 1 and be consecutive"
```

---

### Task 4: BarcodeValidationService 拆分为 task/bolt 两套方法

**Files:**
- Modify: `src/main/java/com/tightening/service/BarcodeValidationService.java`
- Modify: `src/test/java/com/tightening/service/BarcodeValidationServiceTest.java`

**Interfaces:**
- Consumes: `BoltPartsBarcodeService.findBoltBarcodeRuleIds(Long taskId): Set<Long>` (from Task 1)
- Consumes: `BarCodeMatchingRule.getSeq()` (Integer, nullable)
- Produces: `validateTaskPartsCode(Long taskId, String partsCode, int alreadyMatchedCount): boolean` — 抛 `BusinessException` 做校验
- Produces: `validateBoltPartsCode(Long taskId, String partsCode): boolean`

- [ ] **Step 1: 更新 BarcodeValidationServiceTest 测试**

```java
// BarcodeValidationServiceTest.java — 新增 @Mock BoltPartsBarcodeService + 替换 validatePartsCode 测试

import com.tightening.i18n.BusinessException;
import java.util.Set;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Mock BoltPartsBarcodeService partsBarcodeService;
// setUp 改为: service = new BarcodeValidationService(ruleService, partsBarcodeService);

@Nested
@DisplayName("validateTaskPartsCode")
class ValidateTaskPartsCode {

    @Test
    @DisplayName("无 MATERIAL_BARCODE 规则 → true")
    void noRules() {
        when(ruleService.listByTaskId(1L)).thenReturn(List.of());
        when(partsBarcodeService.findBoltBarcodeRuleIds(1L)).thenReturn(Set.of());

        assertThat(service.validateTaskPartsCode(1L, "M001", 0)).isTrue();
    }

    @Test
    @DisplayName("全部规则都是 bolt 级别 → true（无 task 级别规则）")
    void allBoltRules() {
        var boltRule = new BarCodeMatchingRule().setId(10L)
                .setRuleType(BarCodeRuleType.MATERIAL_BARCODE.getCode()).setSeq(1);
        when(ruleService.listByTaskId(1L)).thenReturn(List.of(boltRule));
        when(partsBarcodeService.findBoltBarcodeRuleIds(1L)).thenReturn(Set.of(10L));

        assertThat(service.validateTaskPartsCode(1L, "M001", 0)).isTrue();
    }

    @Test
    @DisplayName("第一条码匹配 seq=1 → true")
    void firstMatches() {
        var rule = new BarCodeMatchingRule().setId(1L)
                .setRuleType(BarCodeRuleType.MATERIAL_BARCODE.getCode()).setSeq(1)
                .setSegments("[{\"s\":0,\"e\":3,\"v\":\"M00\"}]");
        when(ruleService.listByTaskId(1L)).thenReturn(List.of(rule));
        when(partsBarcodeService.findBoltBarcodeRuleIds(1L)).thenReturn(Set.of());

        assertThat(service.validateTaskPartsCode(1L, "M001", 0)).isTrue();
    }

    @Test
    @DisplayName("跳过 seq 顺序匹配后续规则 → 抛 must_validate_in_order")
    void skipsOrder() {
        var rule1 = new BarCodeMatchingRule().setId(1L)
                .setRuleType(BarCodeRuleType.MATERIAL_BARCODE.getCode()).setSeq(1)
                .setSegments("[{\"s\":0,\"e\":1,\"v\":\"A\"}]");
        var rule2 = new BarCodeMatchingRule().setId(2L)
                .setRuleType(BarCodeRuleType.MATERIAL_BARCODE.getCode()).setSeq(2)
                .setSegments("[{\"s\":0,\"e\":3,\"v\":\"M00\"}]");
        when(ruleService.listByTaskId(1L)).thenReturn(List.of(rule1, rule2));
        when(partsBarcodeService.findBoltBarcodeRuleIds(1L)).thenReturn(Set.of());

        assertThatThrownBy(() -> service.validateTaskPartsCode(1L, "M001", 0))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo("barcode.must_validate_in_order");
    }

    @Test
    @DisplayName("完全不匹配任何 task 规则 → 抛 material_not_matched")
    void noMatchAtAll() {
        var rule = new BarCodeMatchingRule().setId(1L)
                .setRuleType(BarCodeRuleType.MATERIAL_BARCODE.getCode()).setSeq(1)
                .setSegments("[{\"s\":0,\"e\":1,\"v\":\"X\"}]");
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
        when(ruleService.listByTaskId(1L)).thenReturn(List.of());
        when(partsBarcodeService.findBoltBarcodeRuleIds(1L)).thenReturn(Set.of());

        assertThat(service.validateBoltPartsCode(1L, "M001")).isTrue();
    }

    @Test
    @DisplayName("有 bolt 规则且匹配 → true")
    void boltRuleMatches() {
        var boltRule = new BarCodeMatchingRule().setId(10L)
                .setRuleType(BarCodeRuleType.MATERIAL_BARCODE.getCode())
                .setSegments("[{\"s\":0,\"e\":3,\"v\":\"M00\"}]");
        when(ruleService.listByTaskId(1L)).thenReturn(List.of(boltRule));
        when(partsBarcodeService.findBoltBarcodeRuleIds(1L)).thenReturn(Set.of(10L));

        assertThat(service.validateBoltPartsCode(1L, "M001")).isTrue();
    }

    @Test
    @DisplayName("有 bolt 规则但不匹配 → false")
    void boltRuleNoMatch() {
        var boltRule = new BarCodeMatchingRule().setId(10L)
                .setRuleType(BarCodeRuleType.MATERIAL_BARCODE.getCode())
                .setSegments("[{\"s\":0,\"e\":1,\"v\":\"X\"}]");
        when(ruleService.listByTaskId(1L)).thenReturn(List.of(boltRule));
        when(partsBarcodeService.findBoltBarcodeRuleIds(1L)).thenReturn(Set.of(10L));

        assertThat(service.validateBoltPartsCode(1L, "M001")).isFalse();
    }

    @Test
    @DisplayName("混合 task+bolt 规则 → 只匹配 bolt 级别")
    void mixedRulesOnlyMatchesBolt() {
        var taskRule = new BarCodeMatchingRule().setId(1L)
                .setRuleType(BarCodeRuleType.MATERIAL_BARCODE.getCode())
                .setSegments("[{\"s\":0,\"e\":1,\"v\":\"X\"}]");
        var boltRule = new BarCodeMatchingRule().setId(10L)
                .setRuleType(BarCodeRuleType.MATERIAL_BARCODE.getCode())
                .setSegments("[{\"s\":0,\"e\":3,\"v\":\"M00\"}]");
        when(ruleService.listByTaskId(1L)).thenReturn(List.of(taskRule, boltRule));
        when(partsBarcodeService.findBoltBarcodeRuleIds(1L)).thenReturn(Set.of(10L));

        assertThat(service.validateBoltPartsCode(1L, "M001")).isTrue();
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `mvn test -pl . -Dtest=BarcodeValidationServiceTest -DfailIfNoTests=false -q`
Expected: FAIL — 新方法未定义

- [ ] **Step 3: 实现拆分后的方法**

```java
// BarcodeValidationService.java — 替换整个类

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
        List<BarCodeMatchingRule> allRules = ruleService.listByTaskId(taskId).stream()
                .filter(r -> r.getRuleType() == BarCodeRuleType.MATERIAL_BARCODE.getCode())
                .toList();
        if (allRules.isEmpty()) return true;

        Set<Long> boltRuleIds = partsBarcodeService.findBoltBarcodeRuleIds(taskId);
        List<BarCodeMatchingRule> taskRules = allRules.stream()
                .filter(r -> !boltRuleIds.contains(r.getId()))
                .sorted(Comparator.comparing(BarCodeMatchingRule::getSeq, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();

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
        List<BarCodeMatchingRule> allRules = ruleService.listByTaskId(taskId).stream()
                .filter(r -> r.getRuleType() == BarCodeRuleType.MATERIAL_BARCODE.getCode())
                .toList();
        if (allRules.isEmpty()) return true;

        Set<Long> boltRuleIds = partsBarcodeService.findBoltBarcodeRuleIds(taskId);
        if (boltRuleIds.isEmpty()) return true;

        return partsCode != null && allRules.stream()
                .filter(r -> boltRuleIds.contains(r.getId()))
                .anyMatch(r -> BarcodeMatcher.matches(r, partsCode));
    }
}
```

- [ ] **Step 4: 运行测试确认通过**

Run: `mvn test -pl . -Dtest=BarcodeValidationServiceTest -DfailIfNoTests=false -q`

- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/tightening/service/BarcodeValidationService.java \
        src/test/java/com/tightening/service/BarcodeValidationServiceTest.java
git commit -m "feat: split BarcodeValidationService into task/bolt parts code methods"
```

---

### Task 5: PartsBarCodeMatching 过滤为 task 级别 + LifecycleEngineFactory 适配

**Files:**
- Modify: `src/main/java/com/tightening/lifecycle/capability/PartsBarCodeMatching.java`
- Modify: `src/main/java/com/tightening/lifecycle/LifecycleEngineFactory.java:96-100`
- Modify: `src/test/java/com/tightening/lifecycle/capability/PartsBarCodeMatchingTest.java`

**Interfaces:**
- Consumes: `BoltPartsBarcodeService.findBoltBarcodeRuleIds(Long taskId): Set<Long>` (from Task 1)
- Produces: `PartsBarCodeMatching` 构造器新增 `BoltPartsBarcodeService` 参数

- [ ] **Step 1: 更新 PartsBarCodeMatchingTest**

```java
// PartsBarCodeMatchingTest.java — 新增 @Mock BoltPartsBarcodeService + 更新 setUp + 新增测试

import com.tightening.service.BoltPartsBarcodeService;
import java.util.Set;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Mock BoltPartsBarcodeService partsBarcodeService;
// setUp 改为: cap = new PartsBarCodeMatching(ruleService, partsBarcodeService);

@Test
@DisplayName("全部规则都是 bolt 级别 → Skip（无 task 级别规则）")
void allBoltRules() {
    var ctx = TaskContext.builder()
            .productTaskId(1L).taskData(new ProductTask())
            .partsCodes(List.of("MAT456")).build();
    var boltRule = new BarCodeMatchingRule().setId(10L)
            .setRuleType(BarCodeRuleType.MATERIAL_BARCODE.getCode()).setSeq(1)
            .setSegments("[{\"s\":0,\"e\":3,\"v\":\"MAT\"}]");
    when(ruleService.listByTaskId(1L)).thenReturn(List.of(boltRule));
    when(partsBarcodeService.findBoltBarcodeRuleIds(1L)).thenReturn(Set.of(10L));

    assertThat(cap.execute(ctx)).isEqualTo(Skip);
}

@Test
@DisplayName("task 规则数量 ≠ partsCodes 数量 → 抛异常")
void ruleCountMismatch() {
    var ctx = TaskContext.builder()
            .productTaskId(1L).taskData(new ProductTask())
            .partsCodes(List.of("MAT456")).build();
    var rule1 = new BarCodeMatchingRule().setId(1L)
            .setRuleType(BarCodeRuleType.MATERIAL_BARCODE.getCode()).setSeq(1)
            .setSegments("[{\"s\":0,\"e\":3,\"v\":\"MAT\"}]");
    var rule2 = new BarCodeMatchingRule().setId(2L)
            .setRuleType(BarCodeRuleType.MATERIAL_BARCODE.getCode()).setSeq(2)
            .setSegments("[{\"s\":0,\"e\":3,\"v\":\"XYZ\"}]");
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
    var rule1 = new BarCodeMatchingRule().setId(1L)
            .setRuleType(BarCodeRuleType.MATERIAL_BARCODE.getCode()).setSeq(1)
            .setSegments("[{\"s\":0,\"e\":3,\"v\":\"MAT\"}]");
    var rule2 = new BarCodeMatchingRule().setId(2L)
            .setRuleType(BarCodeRuleType.MATERIAL_BARCODE.getCode()).setSeq(2)
            .setSegments("[{\"s\":0,\"e\":3,\"v\":\"XYZ\"}]");
    when(ruleService.listByTaskId(1L)).thenReturn(List.of(rule1, rule2));
    when(partsBarcodeService.findBoltBarcodeRuleIds(1L)).thenReturn(Set.of());

    assertThat(cap.execute(ctx)).isEqualTo(Pass);
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `mvn test -pl . -Dtest=PartsBarCodeMatchingTest -DfailIfNoTests=false -q`
Expected: FAIL — 编译错误（构造器签名变了）

- [ ] **Step 3: 更新 PartsBarCodeMatching 实现**

```java
// PartsBarCodeMatching.java — 替换整个类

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
                .filter(r -> !boltRuleIds.contains(r.getId()))
                .sorted(Comparator.comparing(BarCodeMatchingRule::getSeq, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();

        if (taskRules.isEmpty()) {
            log.debug("No task-level MATERIAL_BARCODE rule for task {}", ctx.getProductTaskId());
            return CapabilityResult.Skip;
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

        return CapabilityResult.Pass;
    }
}
```

需要新增 import:
```java
import com.tightening.service.BoltPartsBarcodeService;
import java.util.Comparator;
import java.util.Set;
```

- [ ] **Step 4: 更新 LifecycleEngineFactory**

```java
// LifecycleEngineFactory.java:98 — 构造传参新增
new PartsBarCodeMatching(barCodeMatchingRuleService, partsBarcodeService),
```

- [ ] **Step 5: 运行测试确认通过**

Run: `mvn test -pl . -Dtest=PartsBarCodeMatchingTest -DfailIfNoTests=false -q`

- [ ] **Step 6: Commit**

```bash
git add src/main/java/com/tightening/lifecycle/capability/PartsBarCodeMatching.java \
        src/main/java/com/tightening/lifecycle/LifecycleEngineFactory.java \
        src/test/java/com/tightening/lifecycle/capability/PartsBarCodeMatchingTest.java
git commit -m "feat: filter PartsBarCodeMatching to task-level rules only, check seq order"
```

---

### Task 6: Controller 端点适配（问题 1）

**Files:**
- Modify: `src/main/java/com/tightening/controller/TaskLifecycleController.java:51-80`

**Interfaces:**
- Consumes: `BarcodeValidationService.validateTaskPartsCode(Long, String, int): boolean` (from Task 4)
- Consumes: `BarcodeValidationService.validateBoltPartsCode(Long, String): boolean` (from Task 4)

- [ ] **Step 1: 更新 validateBarcode 方法拆分**

```java
// TaskLifecycleController.java — 替换 validatePartsBarcode 和 validateBoltBarcode 方法

@PostMapping("/{id}/validate-parts-barcode")
public ResponseEntity<ApiResponse<BarcodeValidationResult>> validatePartsBarcode(
        @PathVariable Long id,
        @RequestBody ValidatePartsBarcodeRequest req) {
    var engine = orchestrator.getActiveEngine(id)
            .orElseThrow(() -> BusinessException.of("barcode.validate_product_first"));
    int alreadyMatched = engine.getContext().getPartsCodes() != null
            ? engine.getContext().getPartsCodes().size() : 0;
    boolean pass = barcodeService.validateTaskPartsCode(id, req.partsCode(), alreadyMatched);
    if (pass) {
        engine.getContext().addPartsCode(req.partsCode());
        return ResponseEntity.ok(ApiResponse.ok(BarcodeValidationResult.pass()));
    }
    // validateTaskPartsCode 已抛异常的场景不会到这里；返回 false 表示无 task 规则，直接通过
    engine.getContext().addPartsCode(req.partsCode());
    return ResponseEntity.ok(ApiResponse.ok(BarcodeValidationResult.pass()));
}

@PostMapping("/{id}/validate-bolt-barcode")
public ResponseEntity<ApiResponse<BarcodeValidationResult>> validateBoltBarcode(
        @PathVariable Long id,
        @RequestBody ValidatePartsBarcodeRequest req) {
    var engine = orchestrator.getActiveEngine(id)
            .orElseThrow(() -> BusinessException.of("task.engine_not_created"));
    boolean pass = barcodeService.validateBoltPartsCode(id, req.partsCode());
    if (pass) {
        engine.getContext().setPartsCodeForCurrentBolt(req.partsCode());
        return ResponseEntity.ok(ApiResponse.ok(BarcodeValidationResult.pass()));
    }
    return ResponseEntity.ok(ApiResponse.ok(
            BarcodeValidationResult.fail("barcode.material_not_matched")));
}
```

删除私有方法 `validateBarcode`（不再使用）。

- [ ] **Step 2: 运行全部测试确认无回归**

Run: `mvn test -q`

- [ ] **Step 3: Commit**

```bash
git add src/main/java/com/tightening/controller/TaskLifecycleController.java
git commit -m "feat: split validate-parts-barcode and validate-bolt-barcode endpoints"
```

---

### Task 7: 问题 2 — TriggerRequest 无参化 + 引擎生命周期修复

**Files:**
- Modify: `src/main/java/com/tightening/lifecycle/message/InboundCommand.java:16-19`
- Modify: `src/main/java/com/tightening/lifecycle/LifecycleEngine.java:131-141,553`
- Modify: `src/main/java/com/tightening/lifecycle/TaskOrchestrator.java:113-121,129-131,88-99`
- Modify: `src/main/java/com/tightening/controller/TaskLifecycleController.java:82-92,104-124`
- Delete: `src/main/java/com/tightening/dto/TriggerRequestDto.java`

**Interfaces:**
- Consumes: 所有对 `TriggerRequest`、`startEngine`、`trigger` 的引用

- [ ] **Step 1: 更新 InboundCommand.TriggerRequest 为无参 record**

```java
// InboundCommand.java:16-19
record TriggerRequest() implements InboundCommand {}
```

- [ ] **Step 2: 删除 TriggerRequestDto**

```bash
rm src/main/java/com/tightening/dto/TriggerRequestDto.java
```

- [ ] **Step 3: 更新 LifecycleEngine.handleTriggerRequest**

```java
// LifecycleEngine.java:131-168 — 删除 line 135-141 的 Objects.equals 比较
void handleTriggerRequest(InboundMessage msg, TaskContext ctx, LifecycleEngine engine) {
    var cmd = (InboundCommand.TriggerRequest) msg;
    log.info("Trigger request for task {}", ctx.getProductTaskId());

    // 移除:
    // if (!Objects.equals(cmd.productCode(), ctx.getProductCode())) { ... }
    // if (!Objects.equals(cmd.partsCodes(), ctx.getPartsCodes())) { ... }

    CapabilityResult triggerResult = executeTriggerPipeline(ctx);
    // ... 其余逻辑不变
}
```

`interrupt` 方法（line 553）不变。

- [ ] **Step 4: 更新 TaskOrchestrator.startEngine**

```java
// TaskOrchestrator.java:113-121
public void startEngine(Long taskId) {
    LifecycleEngine engine = activeEngines.get(taskId);
    if (engine == null) {
        throw new IllegalStateException("No engine for task " + taskId);
    }
    engine.start(engine.getContext());
    engine.postMessage(new InboundCommand.TriggerRequest());
    log.info("Task {} trigger posted", taskId);
}
```

- [ ] **Step 5: 更新 TaskOrchestrator.trigger**

```java
// TaskOrchestrator.java:123-131
public LifecycleEngine trigger(ProductTask task, List<ProductBolt> bolts,
                                String productCode, List<String> partsCodes) {
    LifecycleEngine engine = createEngine(task, bolts, productCode, partsCodes);
    if (engine == null) return null;
    startEngine(task.getId());
    return engine;
}
```

- [ ] **Step 6: 更新 TaskOrchestrator.createEngine — 移除 onFaulted 中的 cleanup**

```java
// TaskOrchestrator.java:96-99
engine.onFaulted(reason -> {
    log.warn("Task {} faulted: {}", taskId, reason);
});
// 移除 cleanup(taskId) 调用
```

- [ ] **Step 7: 更新 TaskLifecycleController.trigger 端点**

```java
// TaskLifecycleController.java:82-92
@PostMapping("/{id}/trigger")
public ResponseEntity<ApiResponse<String>> trigger(@PathVariable Long id) {
    if (orchestrator.getActiveEngine(id).isEmpty()) {
        throw BusinessException.of("task.engine_not_created");
    }
    orchestrator.startEngine(id);
    return ResponseEntity.ok().body(ApiResponse.ok("trigger request accepted"));
}
```

移除 `TriggerRequestDto` import。

- [ ] **Step 8: 更新 TaskLifecycleController.getTaskStatus — 增加 faulted 状态**

```java
// TaskLifecycleController.java:113
String status = engine.isAlive() ? "running"
        : (ctx != null && ctx.getCurrentStage() == Stage.FINALIZATION) ? "faulted"
        : "finished";
```

需要新增 import: `import com.tightening.constant.Stage;`

- [ ] **Step 9: 更新测试文件**

```java
// LifecycleEngineTest.java:137 — TriggerRequest 构造
engine.postMessage(new InboundCommand.TriggerRequest());

// LifecycleEngineFactoryTest.java:115 — 同上
testEngine.postMessage(new InboundCommand.TriggerRequest());

// TaskOrchestratorTest.java — startEngine/trigger 调用适配
orchestrator.startEngine(1L);  // 原来是 startEngine(1L, null, null)
```

- [ ] **Step 10: 编译并运行全部测试**

Run: `mvn test -q`

- [ ] **Step 11: Commit**

```bash
git add src/main/java/com/tightening/lifecycle/message/InboundCommand.java \
        src/main/java/com/tightening/lifecycle/LifecycleEngine.java \
        src/main/java/com/tightening/lifecycle/TaskOrchestrator.java \
        src/main/java/com/tightening/controller/TaskLifecycleController.java \
        src/test/java/com/tightening/lifecycle/LifecycleEngineTest.java \
        src/test/java/com/tightening/lifecycle/LifecycleEngineFactoryTest.java \
        src/test/java/com/tightening/lifecycle/TaskOrchestratorTest.java
git rm src/main/java/com/tightening/dto/TriggerRequestDto.java
git commit -m "fix: remove productCode/partsCodes from TriggerRequest, keep engine on fault"
```
