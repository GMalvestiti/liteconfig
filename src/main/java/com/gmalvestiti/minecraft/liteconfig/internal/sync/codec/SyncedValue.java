package com.gmalvestiti.minecraft.liteconfig.internal.sync.codec;

import com.gmalvestiti.minecraft.liteconfig.internal.schema.reflection.ConfigFieldAccess;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;

import java.lang.reflect.Field;
import java.lang.reflect.Type;
import java.util.Arrays;
import java.util.Objects;

public record SyncedValue(String path, Field[] chain, Type type, StreamCodec<ByteBuf, Object> codec,
                          String schema, boolean restart) {

    public Object read(ConfigFieldAccess access, Object root) {
        Object value = root;

        for (Field field : chain) {
            value = access.read(field, value);
        }

        return value;
    }

    public void write(ConfigFieldAccess access, Object root, Object leaf) {
        Object owner = root;

        for (int index = 0; index < chain.length - 1; index++) {
            owner = access.read(chain[index], owner);
        }

        access.write(chain[chain.length - 1], owner, leaf);
    }

    @Override
    public boolean equals(Object o) {
        if (o == null || getClass() != o.getClass()) return false;
        SyncedValue that = (SyncedValue) o;
        return restart == that.restart && Objects.equals(type, that.type) && Objects.equals(path, that.path) && Objects.deepEquals(chain, that.chain) && Objects.equals(schema, that.schema) && Objects.equals(codec, that.codec);
    }

    @Override
    public int hashCode() {
        return Objects.hash(path, Arrays.hashCode(chain), type, codec, schema, restart);
    }

    @Override
    public String toString() {
        return "SyncedValue{" + "path='" + path + '\'' +
            ", chain=" + (chain == null ? "null" : Arrays.asList(chain).toString()) +
            ", type=" + type +
            ", codec=" + codec +
            ", schema='" + schema + '\'' +
            ", restart=" + restart +
            '}';
    }
}
