package com.tightening.dto;

import org.springframework.lang.Nullable;

import java.util.List;

public record TriggerRequestDto(
    @Nullable String productCode,
    @Nullable List<String> partsCodes
) {}
