package com.gmalvestiti.minecraft.liteconfig.internal.runtime.event;

import com.gmalvestiti.minecraft.liteconfig.internal.schema.reflection.ConfigFieldAccess;
import java.lang.invoke.MethodHandle;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Objects;

record ConfigFieldListener(List<Field> chain, MethodHandle handle) {

    ConfigFieldListener {
        chain = List.copyOf(chain);
    }

    void invokeIfChanged(
        ConfigFieldAccess fieldAccess,
        Object oldState,
        Object newState,
        boolean fromSync
    ) throws Throwable {
        Object oldOwner = resolveOwner(fieldAccess, oldState);
        Object newOwner = resolveOwner(fieldAccess, newState);

        Object oldValue = oldOwner == null ? null : fieldAccess.read(chain.getLast(), oldOwner);
        Object newValue = newOwner == null ? null : fieldAccess.read(chain.getLast(), newOwner);

        if (Objects.deepEquals(oldValue, newValue)) {
            return;
        }

        if (newOwner != null) {
            handle.invokeExact(newOwner, oldValue, newValue, fromSync);
        }
    }

    private Object resolveOwner(ConfigFieldAccess fieldAccess, Object root) {
        Object owner = root;

        for (int index = 0; owner != null && index < chain.size() - 1; index++) {
            owner = fieldAccess.read(chain.get(index), owner);
        }

        return owner;
    }
}
