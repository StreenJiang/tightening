package com.tightening.netty.protocol.codec.atlas;

import com.tightening.constant.atlas.AtlasConstants;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.CorruptedFrameException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AtlasLengthDecoderTest {

    private EmbeddedChannel newChannel(int maxFrameLength) {
        return new EmbeddedChannel(new AtlasLengthDecoder(
                maxFrameLength,
                AtlasConstants.LENGTH_FIELD_OFFSET,
                AtlasConstants.LENGTH_FIELD_LENGTH,
                AtlasConstants.LENGTH_ADJUSTMENT,
                AtlasConstants.INIT_BYTES_TO_STRIP));
    }

    @Test
    void decode_validAsciiLength_shouldExtractFrame() {
        EmbeddedChannel channel = newChannel(1024);

        // Atlas protocol: length field includes itself. getUnadjustedFrameLength
        // subtracts 4 to convert to Netty semantics.
        // "0022" → raw=22, unadjusted=22-4=18, adjusted=18+1=19
        // total frame = 0 + 4 + 18 + 1 = 23 bytes
        byte[] frame = "0022ABCDEFGHIJKLMNOPQR\0".getBytes(StandardCharsets.US_ASCII);
        assertThat(frame).hasSize(23);

        channel.writeInbound(Unpooled.copiedBuffer(frame));

        ByteBuf result = channel.readInbound();
        assertThat(result).isNotNull();
        assertThat(result.readableBytes()).isEqualTo(23);

        byte[] actual = new byte[result.readableBytes()];
        result.readBytes(actual);
        assertThat(actual).containsExactly(frame);
        result.release();
        channel.finish();
    }

    @Test
    void decode_heartbeatFrame_shouldExtractCorrectly() {
        // Atlas protocol: length=20 includes the 4-byte length field, + \0 terminator
        // getUnadjustedFrameLength subtracts 4 → 16, so frameLength = 0+4+16+1 = 21
        EmbeddedChannel channel = newChannel(Integer.MAX_VALUE);
        byte[] frame = "00209999001         \0".getBytes(StandardCharsets.US_ASCII);
        assertThat(frame).hasSize(21);

        channel.writeInbound(Unpooled.copiedBuffer(frame));

        ByteBuf result = channel.readInbound();
        assertThat(result).as("frame should be extracted by decoder").isNotNull();
        assertThat(result.readableBytes()).isEqualTo(21);
        result.release();
        channel.finish();
    }

    @Test
    void decode_nonNumericLengthField_shouldThrow() {
        EmbeddedChannel channel = newChannel(1024);
        byte[] frame = "ABCDSomeData\0".getBytes(StandardCharsets.US_ASCII);

        // The exception may occur during writeInbound (pipeline processes immediately)
        // or during finish (decoder processes remaining buffered data on channel close).
        // Handle both paths.
        try {
            channel.writeInbound(Unpooled.copiedBuffer(frame));
        } catch (CorruptedFrameException e) {
            assertThat(e).hasMessageContaining("Invalid length field");
            // The decoder still has buffered data; finish() will also throw
            assertThatThrownBy(channel::finish).isInstanceOf(CorruptedFrameException.class);
            return;
        }

        // If writeInbound didn't throw, finish() should throw
        assertThatThrownBy(channel::finish)
                .isInstanceOf(CorruptedFrameException.class)
                .hasMessageContaining("Invalid length field");
    }

    @Test
    void decode_zeroLength_shouldExtractFrame() {
        EmbeddedChannel channel = newChannel(1024);

        // Atlas protocol: empty frame length = 4 (length field itself)
        // "0004" → raw=4, unadjusted=4-4=0, adjusted=0+1=1
        // total frame = 0 + 4 + 0 + 1 = 5 bytes
        byte[] frame = "0004\0".getBytes(StandardCharsets.US_ASCII);

        channel.writeInbound(Unpooled.copiedBuffer(frame));

        ByteBuf result = channel.readInbound();
        assertThat(result).isNotNull();
        assertThat(result.readableBytes()).isEqualTo(5);
        result.release();
        channel.finish();
    }
}
