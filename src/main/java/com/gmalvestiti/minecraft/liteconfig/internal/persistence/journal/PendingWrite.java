package com.gmalvestiti.minecraft.liteconfig.internal.persistence.journal;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Objects;

record PendingWrite(Path marker, byte[] previous, byte[] candidate) {

    @Override
    public boolean equals(Object other) {
        return other instanceof PendingWrite(Path otherMarker, byte[] otherPrevious, byte[] otherCandidate)
            && Objects.equals(marker, otherMarker)
            && Arrays.equals(previous, otherPrevious)
            && Arrays.equals(candidate, otherCandidate);
    }

    @Override
    public int hashCode() {
        return Objects.hash(marker, Arrays.hashCode(previous), Arrays.hashCode(candidate));
    }

    @Override
    public String toString() {
        return "PendingWrite[marker=" + marker + ", previous=" + size(previous)
            + ", candidate=" + size(candidate) + "]";
    }

    private static String size(byte[] bytes) {
        return bytes == null ? "null" : bytes.length + " bytes";
    }
}
