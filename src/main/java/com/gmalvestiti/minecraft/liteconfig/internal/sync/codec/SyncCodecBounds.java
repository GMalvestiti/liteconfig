package com.gmalvestiti.minecraft.liteconfig.internal.sync.codec;

import com.gmalvestiti.minecraft.liteconfig.exception.SyncEncodingException;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.codec.ByteBufCodecs;

final class SyncCodecBounds {

    private static final int MAX_COLLECTION_ENTRIES = 16_384;

    private SyncCodecBounds() {}

    static int readCollectionSize(ByteBuf buffer, String kind) {
        int size = ByteBufCodecs.VAR_INT.decode(buffer);
        if (size < 0 || size > MAX_COLLECTION_ENTRIES) {
            throw new DecoderException("Invalid synced " + kind + " size " + size + "; maximum is " + MAX_COLLECTION_ENTRIES);
        }
        return size;
    }

    static void requireCollectionSize(int size, String kind) {
        if (size > MAX_COLLECTION_ENTRIES) {
            throw new SyncEncodingException("sync.collection-size",
                "synced " + kind + " has " + size + " entries; maximum is " + MAX_COLLECTION_ENTRIES);
        }
    }

}
