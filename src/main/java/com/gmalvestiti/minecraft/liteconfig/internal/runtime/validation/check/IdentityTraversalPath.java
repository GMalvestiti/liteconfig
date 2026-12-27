package com.gmalvestiti.minecraft.liteconfig.internal.runtime.validation.check;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/** Identity set of the objects on a traversal path, allocated on the first descent. */
final class IdentityTraversalPath {

    private IdentityTraversalPath() {}

    static Set<Object> extend(Set<Object> ancestors, Object owner) {
        Set<Object> path = ancestors == null ? Collections.newSetFromMap(new IdentityHashMap<>()) : ancestors;
        path.add(owner);
        return path;
    }
}
