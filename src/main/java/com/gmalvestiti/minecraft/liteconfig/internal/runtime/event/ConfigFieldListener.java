package com.gmalvestiti.minecraft.liteconfig.internal.runtime.event;

import com.gmalvestiti.minecraft.liteconfig.internal.schema.reflection.ConfigFieldAccess;
import java.lang.invoke.MethodHandle;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Objects;

record ConfigFieldListener(Field[] chain, MethodHandle handle) {

    void invokeIfChanged(
        ConfigFieldAccess fieldAccess,
        Object oldState,
        Object newState,
        boolean fromSync
    ) throws Throwable {
        Object oldOwner = resolveOwner(fieldAccess, oldState);
        Object newOwner = resolveOwner(fieldAccess, newState);

        Object oldValue = oldOwner == null ? null : fieldAccess.read(chain[chain.length - 1], oldOwner);
        Object newValue = newOwner == null ? null : fieldAccess.read(chain[chain.length - 1], newOwner);

        if (Objects.deepEquals(oldValue, newValue)) {
            return;
        }

        if (newOwner != null) {
            handle.invokeExact(newOwner, oldValue, newValue, fromSync);
        }
    }

    private Object resolveOwner(ConfigFieldAccess fieldAccess, Object root) {
        Object owner = root;

        for (int index = 0; owner != null && index < chain.length - 1; index++) {
            owner = fieldAccess.read(chain[index], owner);
        }

        return owner;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ConfigFieldListener(Field[] otherChain, MethodHandle otherHandle)
            && Arrays.equals(chain, otherChain) && Objects.equals(handle, otherHandle);
    }

    @Override
    public int hashCode() {
        return Objects.hash(Arrays.hashCode(chain), handle);
    }

    @Override
    public String toString() {
        return "ConfigFieldListener[chain=" + Arrays.toString(chain) + ", handle=" + handle + "]";
    }
}
