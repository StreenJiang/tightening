package com.tightening.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tightening.entity.BoltPartsBarcode;

import java.util.List;

@Mapper
public interface BoltPartsBarcodeMapper extends BaseMapper<BoltPartsBarcode> {

    @Select("""
            SELECT DISTINCT bpb.bar_code_matching_rule_id
            FROM bolt_parts_barcode bpb
            JOIN product_bolt pb ON bpb.product_bolt_id = pb.id AND pb.deleted = 0
            JOIN product_side ps ON pb.product_side_id = ps.id AND ps.deleted = 0
            WHERE ps.product_task_id = #{taskId}
              AND bpb.deleted = 0
            """)
    List<Long> findBoltBarcodeRuleIdsByTaskId(@Param("taskId") Long taskId);
}
