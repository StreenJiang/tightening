package com.tightening.service;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.tightening.entity.BoltPartsBarcode;
import com.tightening.mapper.BoltPartsBarcodeMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Slf4j
@Service
public class BoltPartsBarcodeService extends ServiceImpl<BoltPartsBarcodeMapper, BoltPartsBarcode> {

    public Set<Long> findBoltBarcodeRuleIds(Long taskId) {
        List<Long> ids = baseMapper.findBoltBarcodeRuleIdsByTaskId(taskId);
        return new HashSet<>(ids);
    }
}
