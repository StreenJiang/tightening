package com.tightening.netty.protocol.util.atlas;

import com.tightening.constant.AtlasAngleStatus;
import com.tightening.constant.AtlasTorqueStatus;
import com.tightening.constant.TighteningStatus;
import com.tightening.constant.atlas.AtlasExtraDataKeys;
import com.tightening.dto.TighteningDataDTO;
import com.tightening.util.JsonUtils;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
public final class AtlasTighteningDataParser {

    private AtlasTighteningDataParser() {}

    public static TighteningDataDTO parse(byte[] data, int revision) {
        TighteningDataDTO result = switch (revision) {
            case 1 -> parseRev1(data);
            case 2 -> parseRev2(data);
            case 3 -> parseRev3(data);
            case 4 -> parseRev4(data);
            case 5 -> parseRev5(data);
            case 6 -> parseRev6(data);
            case 7 -> parseRev7(data);
            case 998 -> parseRev998(data);
            case 999 -> parseRev999(data);
            default -> throw new IllegalArgumentException("Unsupported revision: " + revision);
        };
        result.setRevision(revision);
        return result;
    }

    // ==================== Rev 1 ====================

    private static TighteningDataDTO parseRev1(byte[] data) {
        var d = new TighteningDataDTO();
        d.setCellId(AtlasDataUtils.parseIntAtProtocolByte(data, 23, 4));
        d.setChannelId(AtlasDataUtils.parseIntAtProtocolByte(data, 29, 2));
        d.setControllerName(AtlasDataUtils.parseStringAtProtocolByte(data, 33, 25));
        d.setVin(AtlasDataUtils.parseStringAtProtocolByte(data, 60, 25));
        d.setJobId(AtlasDataUtils.parseIntAtProtocolByte(data, 87, 2));
        d.setParameterSet(AtlasDataUtils.parseIntAtProtocolByte(data, 91, 3));
        d.setBatchSize(AtlasDataUtils.parseIntAtProtocolByte(data, 96, 4));
        d.setBatchCounter(AtlasDataUtils.parseIntAtProtocolByte(data, 102, 4));
        setTighteningStatus(d, data, 108);
        setTorqueStatus(d, data, 111);
        setAngleStatus(d, data, 114);
        d.setTorqueMinLimit(parseTorque(data, 117));
        d.setTorqueMaxLimit(parseTorque(data, 125));
        d.setTorqueFinalTarget(parseTorque(data, 133));
        d.setTorque(parseTorque(data, 141));
        d.setAngleMinLimit(AtlasDataUtils.parseIntAtProtocolByte(data, 149, 5));
        d.setAngleMaxLimit(AtlasDataUtils.parseIntAtProtocolByte(data, 156, 5));
        d.setAngleFinalTarget(AtlasDataUtils.parseIntAtProtocolByte(data, 163, 5));
        d.setAngle(AtlasDataUtils.parseIntAtProtocolByte(data, 170, 5));
        d.setTimestamp(AtlasDataUtils.parseStringAtProtocolByte(data, 177, 19));
        d.setBatchStatus(AtlasDataUtils.parseIntAtProtocolByte(data, 219, 1));
        d.setTighteningId(AtlasDataUtils.parseLongAtProtocolByte(data, 222, 10));
        return d;
    }

    // ==================== Rev 2+ shared helpers ====================

    private static void fillRev2Structured(TighteningDataDTO d, byte[] data) {
        d.setCellId(AtlasDataUtils.parseIntAtProtocolByte(data, 23, 4));
        d.setChannelId(AtlasDataUtils.parseIntAtProtocolByte(data, 29, 2));
        d.setControllerName(AtlasDataUtils.parseStringAtProtocolByte(data, 33, 25));
        d.setVin(AtlasDataUtils.parseStringAtProtocolByte(data, 60, 25));
        d.setJobId(AtlasDataUtils.parseIntAtProtocolByte(data, 87, 2));
        d.setParameterSet(AtlasDataUtils.parseIntAtProtocolByte(data, 91, 3));
        d.setBatchSize(AtlasDataUtils.parseIntAtProtocolByte(data, 109, 4));
        d.setBatchCounter(AtlasDataUtils.parseIntAtProtocolByte(data, 115, 4));
        setTighteningStatus(d, data, 121);
        d.setBatchStatus(AtlasDataUtils.parseIntAtProtocolByte(data, 124, 1));
        setTorqueStatus(d, data, 127);
        setAngleStatus(d, data, 130);
        setRundownAngleStatus(d, data, 133);
        d.setTorqueMinLimit(parseTorque(data, 160));
        d.setTorqueMaxLimit(parseTorque(data, 168));
        d.setTorqueFinalTarget(parseTorque(data, 176));
        d.setTorque(parseTorque(data, 184));
        d.setAngleMinLimit(AtlasDataUtils.parseIntAtProtocolByte(data, 192, 5));
        d.setAngleMaxLimit(AtlasDataUtils.parseIntAtProtocolByte(data, 199, 5));
        d.setAngleFinalTarget(AtlasDataUtils.parseIntAtProtocolByte(data, 206, 5));
        d.setAngle(AtlasDataUtils.parseIntAtProtocolByte(data, 213, 5));
        d.setRundownAngleMinLimit(AtlasDataUtils.parseIntAtProtocolByte(data, 220, 5));
        d.setRundownAngleMaxLimit(AtlasDataUtils.parseIntAtProtocolByte(data, 227, 5));
        d.setRundownAngle(AtlasDataUtils.parseIntAtProtocolByte(data, 234, 5));
        d.setTimestamp(AtlasDataUtils.parseStringAtProtocolByte(data, 346, 19));
        d.setTighteningId(AtlasDataUtils.parseLongAtProtocolByte(data, 304, 10));
    }

    private static Map<String, Object> buildRev2Extra(byte[] data) {
        Map<String, Object> extra = new HashMap<>();
        extra.put(AtlasExtraDataKeys.STRATEGY, AtlasDataUtils.parseIntAtProtocolByte(data, 96, 2));
        extra.put(AtlasExtraDataKeys.STRATEGY_OPTIONS, AtlasDataUtils.parseStringAtProtocolByte(data, 102, 5));
        extra.put(AtlasExtraDataKeys.CURRENT_MONITORING_STATUS, AtlasDataUtils.parseIntAtProtocolByte(data, 136, 1));
        extra.put(AtlasExtraDataKeys.SELF_TAP_STATUS, AtlasDataUtils.parseIntAtProtocolByte(data, 139, 1));
        extra.put(AtlasExtraDataKeys.PV_MONITOR_STATUS, AtlasDataUtils.parseIntAtProtocolByte(data, 142, 1));
        extra.put(AtlasExtraDataKeys.PV_COMPENSATE_STATUS, AtlasDataUtils.parseIntAtProtocolByte(data, 145, 1));
        extra.put(AtlasExtraDataKeys.TIGHTENING_ERROR_STATUS, AtlasDataUtils.parseStringAtProtocolByte(data, 148, 10));
        extra.put(AtlasExtraDataKeys.CURRENT_MONITORING_MIN, AtlasDataUtils.parseIntAtProtocolByte(data, 241, 3));
        extra.put(AtlasExtraDataKeys.CURRENT_MONITORING_MAX, AtlasDataUtils.parseIntAtProtocolByte(data, 246, 3));
        extra.put(AtlasExtraDataKeys.CURRENT_MONITORING_VALUE, AtlasDataUtils.parseIntAtProtocolByte(data, 251, 3));
        extra.put(AtlasExtraDataKeys.SELF_TAP_MIN, parseTorque(data, 256));
        extra.put(AtlasExtraDataKeys.SELF_TAP_MAX, parseTorque(data, 264));
        extra.put(AtlasExtraDataKeys.SELF_TAP_TORQUE, parseTorque(data, 272));
        extra.put(AtlasExtraDataKeys.PV_MONITOR_MIN, parseTorque(data, 280));
        extra.put(AtlasExtraDataKeys.PV_MONITOR_MAX, parseTorque(data, 288));
        extra.put(AtlasExtraDataKeys.PREVAIL_TORQUE, parseTorque(data, 296));
        extra.put(AtlasExtraDataKeys.JOB_SEQUENCE_NUMBER, AtlasDataUtils.parseIntAtProtocolByte(data, 316, 5));
        extra.put(AtlasExtraDataKeys.SYNC_TIGHTENING_ID, AtlasDataUtils.parseIntAtProtocolByte(data, 323, 5));
        extra.put(AtlasExtraDataKeys.TOOL_SERIAL_NUMBER, AtlasDataUtils.parseStringAtProtocolByte(data, 330, 14));
        return extra;
    }

    // ==================== Rev 2-7 ====================

    private static TighteningDataDTO parseRev2(byte[] data) {
        var d = new TighteningDataDTO();
        fillRev2Structured(d, data);
        d.setExtraData(toJson(buildRev2Extra(data)));
        return d;
    }

    private static TighteningDataDTO parseRev3(byte[] data) {
        var d = new TighteningDataDTO();
        fillRev2Structured(d, data);
        Map<String, Object> extra = buildRev2Extra(data);
        d.setParameterSetName(AtlasDataUtils.parseStringAtProtocolByte(data,388, 25));
        d.setTorqueValuesUnit(AtlasDataUtils.parseIntAtProtocolByte(data,415, 1));
        d.setResultType(AtlasDataUtils.parseIntAtProtocolByte(data,418, 2));
        d.setExtraData(toJson(extra));
        return d;
    }

    private static TighteningDataDTO parseRev4(byte[] data) {
        var d = parseRev3(data);
        Map<String, Object> extra = fromJson(d.getExtraData());
        extra.put(AtlasExtraDataKeys.IDENTIFIER_RESULT_PART_2, AtlasDataUtils.parseStringAtProtocolByte(data,422, 25));
        extra.put(AtlasExtraDataKeys.IDENTIFIER_RESULT_PART_3, AtlasDataUtils.parseStringAtProtocolByte(data,449, 25));
        extra.put(AtlasExtraDataKeys.IDENTIFIER_RESULT_PART_4, AtlasDataUtils.parseStringAtProtocolByte(data,476, 25));
        d.setExtraData(toJson(extra));
        return d;
    }

    private static TighteningDataDTO parseRev5(byte[] data) {
        var d = parseRev4(data);
        Map<String, Object> extra = fromJson(d.getExtraData());
        extra.put(AtlasExtraDataKeys.CUSTOMER_TIGHTENING_ERROR_CODE, AtlasDataUtils.parseStringAtProtocolByte(data,503, 4));
        d.setExtraData(toJson(extra));
        return d;
    }

    private static TighteningDataDTO parseRev6(byte[] data) {
        var d = parseRev5(data);
        Map<String, Object> extra = fromJson(d.getExtraData());
        extra.put(AtlasExtraDataKeys.PV_COMPENSATE_VALUE, parseTorque(data, 509));
        extra.put(AtlasExtraDataKeys.TIGHTENING_ERROR_STATUS_2, AtlasDataUtils.parseStringAtProtocolByte(data,517, 10));
        d.setExtraData(toJson(extra));
        return d;
    }

    private static TighteningDataDTO parseRev7(byte[] data) {
        var d = parseRev6(data);
        Map<String, Object> extra = fromJson(d.getExtraData());
        extra.put(AtlasExtraDataKeys.COMPENSATED_ANGLE, AtlasDataUtils.parseIntAtProtocolByte(data,529, 7));
        extra.put(AtlasExtraDataKeys.FINAL_ANGLE_DECIMAL, AtlasDataUtils.parseIntAtProtocolByte(data,538, 7));
        d.setExtraData(toJson(extra));
        return d;
    }

    // ==================== Rev 998 / 999 ====================

    private static TighteningDataDTO parseRev998(byte[] data) {
        var d = parseRev6(data);
        Map<String, Object> extra = fromJson(d.getExtraData());
        int totalStages = AtlasDataUtils.parseIntAtProtocolByte(data,529, 2);
        int completedStages = AtlasDataUtils.parseIntAtProtocolByte(data,533, 2);
        extra.put(AtlasExtraDataKeys.TOTAL_STAGES, totalStages);
        extra.put(AtlasExtraDataKeys.COMPLETED_STAGES, completedStages);

        List<Map<String, Object>> stages = new ArrayList<>();
        int offset = 537;
        for (int i = 0; i < completedStages; i++) {
            Map<String, Object> stage = new HashMap<>();
            stage.put("torque", parseTorque(data, offset));
            stage.put("angle", AtlasDataUtils.parseIntAtProtocolByte(data,offset + 6, 5));
            stages.add(stage);
            offset += 11;
        }
        extra.put(AtlasExtraDataKeys.STAGE_RESULTS, stages);
        d.setExtraData(toJson(extra));
        return d;
    }

    private static TighteningDataDTO parseRev999(byte[] data) {
        var d = new TighteningDataDTO();
        d.setVin(AtlasDataUtils.parseStringAtProtocolByte(data,21, 25));
        d.setJobId(AtlasDataUtils.parseIntAtProtocolByte(data,46, 2));
        d.setParameterSet(AtlasDataUtils.parseIntAtProtocolByte(data,48, 3));
        d.setBatchSize(AtlasDataUtils.parseIntAtProtocolByte(data,51, 4));
        d.setBatchCounter(AtlasDataUtils.parseIntAtProtocolByte(data,55, 4));
        d.setBatchStatus(AtlasDataUtils.parseIntAtProtocolByte(data,59, 1));
        setTighteningStatus(d, data, 60);
        setTorqueStatus(d, data, 61);
        setAngleStatus(d, data, 62);
        d.setTorque(parseTorque(data, 63));
        d.setAngle(AtlasDataUtils.parseIntAtProtocolByte(data,69, 5));
        d.setTimestamp(AtlasDataUtils.parseStringAtProtocolByte(data,74, 19));
        d.setTighteningId(AtlasDataUtils.parseLongAtProtocolByte(data,112, 10));
        return d;
    }

    // ==================== Utility methods ====================

    private static double parseTorque(byte[] data, int protocolByte) {
        return AtlasDataUtils.parseIntAtProtocolByte(data, protocolByte, 6) / 100.0;
    }

    private static void setTorqueStatus(TighteningDataDTO d, byte[] data, int protocolByte) {
        AtlasTorqueStatus status = AtlasTorqueStatus.fromCode(AtlasDataUtils.parseIntAtProtocolByte(data,protocolByte, 1))
                .orElse(AtlasTorqueStatus.LOW);
        d.setTorqueStatus(status.getCode());
        d.setTorqueStatusName(status.name());
    }

    private static void setAngleStatus(TighteningDataDTO d, byte[] data, int protocolByte) {
        AtlasAngleStatus status = AtlasAngleStatus.fromCode(AtlasDataUtils.parseIntAtProtocolByte(data,protocolByte, 1))
                .orElse(AtlasAngleStatus.LOW);
        d.setAngleStatus(status.getCode());
        d.setAngleStatusName(status.name());
    }

    private static void setRundownAngleStatus(TighteningDataDTO d, byte[] data, int protocolByte) {
        AtlasAngleStatus status = AtlasAngleStatus.fromCode(AtlasDataUtils.parseIntAtProtocolByte(data,protocolByte, 1))
                .orElse(AtlasAngleStatus.LOW);
        d.setRundownAngleStatus(status.getCode());
        d.setRundownAngleStatusName(status.name());
    }

    private static void setTighteningStatus(TighteningDataDTO d, byte[] data, int protocolByte) {
        int code = AtlasDataUtils.parseIntAtProtocolByte(data,protocolByte, 1);
        d.setTighteningStatus(code);
        TighteningStatus.fromCode(code).ifPresent(s -> d.setTighteningStatusName(s.name()));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> fromJson(String json) {
        if (json == null || json.isBlank()) return new HashMap<>();
        try { return JsonUtils.OBJECT_MAPPER.readValue(json, Map.class); }
        catch (Exception e) { return new HashMap<>(); }
    }

    private static String toJson(Map<String, Object> map) {
        if (map.isEmpty()) return null;
        try { return JsonUtils.OBJECT_MAPPER.writeValueAsString(map); }
        catch (Exception e) { return null; }
    }
}
