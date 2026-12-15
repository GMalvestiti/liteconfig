package com.gmalvestiti.minecraft.liteconfig.internal.runtime.event;

import com.gmalvestiti.minecraft.liteconfig.exception.ConfigScope;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ConfigLocalChangeNotifierTest {

    @Test
    void replacementAndRemovalRespectListenerOwnership() {
        ConfigLocalChangeNotifier notifier = new ConfigLocalChangeNotifier(new ConfigScope("mod"));
        Object owner = new Object();
        Object other = new Object();
        AtomicInteger calls = new AtomicInteger();

        notifier.setListener(owner, () -> calls.addAndGet(1));
        notifier.setListener(owner, () -> calls.addAndGet(2));
        assertThrows(IllegalStateException.class,
            () -> notifier.setListener(other, () -> calls.addAndGet(4)));
        notifier.clearListener(other);
        notifier.notifyLocalChange();
        assertEquals(2, calls.get());

        notifier.clearListener(owner);
        notifier.notifyLocalChange();
        assertEquals(2, calls.get());

        notifier.setListener(other, () -> calls.addAndGet(4));
        notifier.notifyLocalChange();
        assertEquals(6, calls.get());
    }
}
