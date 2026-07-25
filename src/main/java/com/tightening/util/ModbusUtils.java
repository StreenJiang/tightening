package com.tightening.util;

public final class ModbusUtils {

    private ModbusUtils() {}

    public static byte[] buildReadFrame(int slaveAddr, int register, int count) {
        return buildFrame(slaveAddr, (byte) 0x03, register, count);
    }

    public static byte[] buildWriteFrame(int slaveAddr, int register, int value) {
        return buildFrame(slaveAddr, (byte) 0x06, register, value);
    }

    private static byte[] buildFrame(int slaveAddr, byte functionCode, int register, int data) {
        byte[] payload = new byte[6];
        payload[0] = (byte) slaveAddr;
        payload[1] = functionCode;
        payload[2] = (byte) ((register >> 8) & 0xFF);
        payload[3] = (byte) (register & 0xFF);
        payload[4] = (byte) ((data >> 8) & 0xFF);
        payload[5] = (byte) (data & 0xFF);
        int crc = Crc16Utils.compute(payload);
        byte[] frame = new byte[8];
        System.arraycopy(payload, 0, frame, 0, 6);
        frame[6] = (byte) (crc & 0xFF);
        frame[7] = (byte) ((crc >> 8) & 0xFF);
        return frame;
    }
}
