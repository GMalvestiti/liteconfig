package com.gmalvestiti.minecraft.liteconfig.network.packet;

import com.gmalvestiti.minecraft.liteconfig.network.ConfigBytes;
import com.gmalvestiti.minecraft.liteconfig.network.ConfigPayloads;
import com.gmalvestiti.minecraft.liteconfig.network.ConfigSyncProtocol;
import com.gmalvestiti.minecraft.liteconfig.support.TestSyncPlatform;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.SharedConstants;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.gmalvestiti.minecraft.liteconfig.network.ConfigSyncProtocol.ENTRIES_PER_PACKET;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ConfigSyncS2CPacketTest {

    @BeforeAll
    static void beforeAll() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void testRoundTripsConfigPayloadThroughVanillaCodec(boolean joining) {
        ConfigSyncS2CPacket original =
            new ConfigSyncS2CPacket(
                42, true, joining, Map.of("example.rules", ConfigBytes.of(new byte[]{1, 2, 3})));
        var buffer = Unpooled.buffer();

        ConfigSyncS2CPacket.STREAM_CODEC.encode(buffer, original);
        assertEquals(42, buffer.readLong());
        assertEquals(true, buffer.readBoolean());
        assertEquals(joining, buffer.readBoolean());
        buffer.readerIndex(0);
        ConfigSyncS2CPacket decoded = ConfigSyncS2CPacket.STREAM_CODEC.decode(buffer);

        assertEquals(original.transactionId(), decoded.transactionId());
        assertEquals(original.last(), decoded.last());
        assertEquals(joining, decoded.joining());
        assertEquals(original.configs().keySet(), decoded.configs().keySet());
        assertEquals(original.configs().get("example.rules"), decoded.configs().get("example.rules"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void testRoundTripsHashHandshakeThroughVanillaCodec(boolean joining) {
        ConfigSyncHandshakeS2CPacket original = new ConfigSyncHandshakeS2CPacket(joining, TestSyncPlatform.serverId(), Map.of(
            "example.rules", hash(1),
            "example.client", hash(2)));
        var buffer = Unpooled.buffer();

        ConfigSyncHandshakeS2CPacket.STREAM_CODEC.encode(buffer, original);
        assertEquals(joining, buffer.readBoolean());
        assertEquals(original.serverId().getMostSignificantBits(), buffer.readLong());
        assertEquals(original.serverId().getLeastSignificantBits(), buffer.readLong());
        assertEquals(2, ByteBufCodecs.VAR_INT.decode(buffer));
        buffer.readerIndex(0);
        ConfigSyncHandshakeS2CPacket decoded = ConfigSyncHandshakeS2CPacket.STREAM_CODEC.decode(buffer);

        assertEquals(original.hashes().keySet(), decoded.hashes().keySet());
        assertEquals(original.hashes(), decoded.hashes());
        assertEquals(joining, decoded.joining());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void testRoundTripsConfigRequestThroughVanillaCodec(boolean joining) {
        ConfigSyncRequestC2SPacket original =
            new ConfigSyncRequestC2SPacket(joining, Set.of("example.rules", "example.client"));
        var buffer = Unpooled.buffer();

        ConfigSyncRequestC2SPacket.STREAM_CODEC.encode(buffer, original);
        assertEquals(joining, buffer.readBoolean());
        assertEquals(2, ByteBufCodecs.VAR_INT.decode(buffer));
        buffer.readerIndex(0);
        ConfigSyncRequestC2SPacket decoded = ConfigSyncRequestC2SPacket.STREAM_CODEC.decode(buffer);

        assertEquals(original.configIds(), decoded.configIds());
        assertEquals(joining, decoded.joining());
    }

    @Test
    void testPacketCreationDefensivelyCopiesEntries() {
        Map<String, ConfigBytes> configs = new LinkedHashMap<>();
        configs.put("example.rules", ConfigBytes.of(new byte[]{1}));

        ConfigSyncS2CPacket packet = new ConfigSyncS2CPacket(0, true, true, configs);
        configs.clear();

        assertNotSame(configs, packet.configs());
        assertEquals(Set.of("example.rules"), packet.configs().keySet());
        Map<String, ConfigBytes> published = packet.configs();
        assertThrows(UnsupportedOperationException.class, published::clear);
    }

    @Test
    void testRejectsTruncatedPacketHeaders() {
        var buffer = Unpooled.buffer();
        try {
            assertThrows(DecoderException.class,
                () -> ConfigSyncHandshakeS2CPacket.STREAM_CODEC.decode(buffer));
            assertThrows(DecoderException.class,
                () -> ConfigSyncRequestC2SPacket.STREAM_CODEC.decode(buffer));
            assertThrows(DecoderException.class,
                () -> ConfigSyncS2CPacket.STREAM_CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
    }

    @Test
    void testRejectsHashesThatAreNotSha256Sized() {
        UUID serverId = UUID.randomUUID();
        Map<String, ConfigBytes> hashes = Map.of("example.rules", ConfigBytes.of(new byte[31]));

        assertThrows(
            IllegalArgumentException.class,
            () -> new ConfigSyncHandshakeS2CPacket(true, serverId, hashes));
    }

    @Test
    void testRejectsTooManyRequestIdsBeforeAllocatingThem() {
        var buffer = Unpooled.buffer();
        buffer.writeBoolean(true);
        ByteBufCodecs.VAR_INT.encode(buffer, ENTRIES_PER_PACKET + 1);

        assertThrows(
            DecoderException.class,
            () -> ConfigSyncRequestC2SPacket.STREAM_CODEC.decode(buffer));
    }

    @Test
    void testRejectsOverlongIdsWhileDecodingRequestsAndEntries() {
        String id = "a".repeat(ConfigSyncProtocol.MAX_ID_BYTES + 1);
        var request = Unpooled.buffer();
        var entries = Unpooled.buffer();
        try {
            request.writeBoolean(true);
            ByteBufCodecs.VAR_INT.encode(request, 1);
            ByteBufCodecs.STRING_UTF8.encode(request, id);

            ByteBufCodecs.VAR_INT.encode(entries, 1);
            ByteBufCodecs.STRING_UTF8.encode(entries, id);
            ByteBufCodecs.VAR_INT.encode(entries, 0);

            assertThrows(
                DecoderException.class,
                () -> ConfigSyncRequestC2SPacket.STREAM_CODEC.decode(request));
            assertThrows(DecoderException.class, () -> ConfigPayloads.decodeEntries(entries));
        } finally {
            request.release();
            entries.release();
        }
    }

    @Test
    void testSplitsEntriesIntoPacketsOfSixtyFour() {
        Map<String, ConfigBytes> configs = configs(ENTRIES_PER_PACKET * 2 + 1);

        var batches = ConfigPayloads.batches(configs);

        assertEquals(3, batches.size());
        assertEquals(List.of(64, 64, 1), batches.stream().map(Map::size).toList());
    }

    @Test
    void testDoesNotCapPacketsPerTransaction() {
        int packetCount = 65;
        Map<String, ConfigBytes> configs = configs(ENTRIES_PER_PACKET * packetCount);

        var batches = ConfigPayloads.batches(configs);

        assertEquals(packetCount, batches.size());
    }

    private static Map<String, ConfigBytes> configs(int count) {
        Map<String, ConfigBytes> configs = new LinkedHashMap<>(count);
        ConfigBytes value = ConfigBytes.of(new byte[]{1});
        for (int index = 0; index < count; index++) {
            configs.put("example.config" + index, value);
        }
        return configs;
    }

    private static ConfigBytes hash(int marker) {
        byte[] hash = new byte[ConfigSyncProtocol.HASH_BYTES];
        hash[0] = (byte) marker;
        return ConfigBytes.of(hash);
    }
}
