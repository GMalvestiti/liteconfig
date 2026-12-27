package com.gmalvestiti.minecraft.liteconfig.internal.sync.codec;

import com.gmalvestiti.minecraft.liteconfig.internal.schema.reflection.ConfigFieldAccess;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;

import java.lang.reflect.Field;
import java.lang.reflect.Type;
import java.util.List;

public record SyncedValue(String path, List<Field> chain, Type type, StreamCodec<ByteBuf, Object> codec,
                          String schema, boolean restart) {

    public SyncedValue {
        chain = List.copyOf(chain);
    }

    public Object read(ConfigFieldAccess access, Object root) {
        Object value = root;

        for (Field field : chain) {
            value = access.read(field, value);
        }

        return value;
    }

    public void write(ConfigFieldAccess access, Object root, Object leaf) {
        Object owner = root;

        for (int index = 0; index < chain.size() - 1; index++) {
            owner = access.read(chain.get(index), owner);
        }

        access.write(chain.getLast(), owner, leaf);
    }
}
