package com.tightening.netty.protocol.codec.atlas;

/**
 * Real production Atlas frame fixtures shared across tests.
 * "0419"=419 because the Atlas protocol length field includes itself (plus '\0' terminator).
 */
public final class AtlasFrameSamples {
    private AtlasFrameSamples() {}

    /** 420-byte TIGHTEN_DATA frame: length field "0419" + 415-byte payload + '\0' */
    public static final String TIGHTEN_DATA_FRAME_420 =
            "0419006100310000    010000020003ND-5                     04780270-001680000000S00X3 05000006008070108000000900001000001101221301401511611711811912000001310722100092022001080230010002400020825000032600100270000028000002900100300500031000003200033000340003500000036005000370000003800000039999999400000004100000439584200000430000044A7550367      452026-06-02:13:43:19462025-11-30:15:37:2047P01 10.0??0.8N.m         4814901\0";
}
