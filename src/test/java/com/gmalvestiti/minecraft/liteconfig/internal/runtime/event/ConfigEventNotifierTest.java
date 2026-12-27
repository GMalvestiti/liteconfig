package com.gmalvestiti.minecraft.liteconfig.internal.runtime.event;

import com.gmalvestiti.minecraft.liteconfig.api.ConfigSubscription;
import com.gmalvestiti.minecraft.liteconfig.exception.ConfigScope;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

class ConfigEventNotifierTest {

    @Test
    void eventsRunInRegistrationOrderOnTheInitiatingCaller() throws Exception {
        ConfigEventNotifier<Object> notifier = new ConfigEventNotifier<>(new ConfigScope("mod"), new Object());
        Object published = new Object();
        List<String> events = new ArrayList<>();
        AtomicReference<Thread> caller = new AtomicReference<>();
        Consumer<Object> event = state -> {
            assertSame(published, state);
            assertSame(caller.get(), Thread.currentThread());
            events.add("update");
        };
        try (var _ = notifier.addUpdateEvent(event);
             var _ = notifier.addUpdateEvent(_ -> events.add("second"));
             var _ = notifier.addLoadEvent(_ -> events.add("load"));
             var _ = notifier.addSaveEvent(_ -> events.add("save"))) {
            AtomicReference<Throwable> failure = new AtomicReference<>();
            Thread worker = new Thread(() -> {
                try {
                    caller.set(Thread.currentThread());
                    notifier.notifyUpdated(published);
                    assertEquals(List.of("update", "second"), events);
                    notifier.notifyLoaded(published);
                    notifier.notifySaved(published);
                } catch (Throwable raised) {
                    failure.set(raised);
                }
            });
            worker.start();
            worker.join(5000);
            assertFalse(worker.isAlive());
            assertNull(failure.get());
            assertEquals(List.of("update", "second", "load", "save"), events);
        }
    }

    @Test
    void failingEventIsLoggedWithoutStoppingTheOperationOrLaterEvents() {
        ConfigScope scope = spy(new ConfigScope("mod"));
        ConfigEventNotifier<Integer> notifier = new ConfigEventNotifier<>(scope, new Object());
        IllegalStateException failure = new IllegalStateException("broken event");
        List<Integer> seen = new ArrayList<>();
        try (var _ = notifier.addUpdateEvent(_ -> {
            throw failure;
        });
             var _ = notifier.addUpdateEvent(seen::add)) {
            assertDoesNotThrow(() -> notifier.notifyUpdated(4));
            assertEquals(List.of(4), seen);
            verify(scope).logError(contains("broken event"), org.mockito.ArgumentMatchers.same(failure));
        }
    }

    @Test
    void subscriptionsCloseIndependentlyAndNotifierCloseDropsEveryEvent() {
        ConfigEventNotifier<Integer> notifier = new ConfigEventNotifier<>(new ConfigScope("mod"), new Object());
        List<Integer> seen = new ArrayList<>();
        ConfigSubscription first = notifier.addUpdateEvent(seen::add);
        ConfigSubscription second = notifier.addUpdateEvent(state -> seen.add(state * 10));
        ConfigSubscription load = notifier.addLoadEvent(seen::add);
        ConfigSubscription save = notifier.addSaveEvent(seen::add);
        notifier.notifyUpdated(2);
        first.close();
        first.close();
        notifier.notifyUpdated(3);
        notifier.close();
        notifier.close();
        notifier.notifyUpdated(4);
        notifier.notifyLoaded(4);
        notifier.notifySaved(4);
        assertEquals(List.of(2, 20, 30), seen);
        assertSame(ConfigSubscription.NONE, notifier.addUpdateEvent(seen::add));
        assertSame(ConfigSubscription.NONE, notifier.addLoadEvent(seen::add));
        assertSame(ConfigSubscription.NONE, notifier.addSaveEvent(seen::add));
        second.close();
        load.close();
        save.close();
    }

    @Test
    void addingWhileCloseOwnsTheMonitorCannotLeaveAListenerBehind() throws Exception {
        ConfigEventNotifier<Integer> notifier = new ConfigEventNotifier<>(new ConfigScope("mod"), new Object());
        Object monitor = field(notifier, "monitor");
        AtomicReference<ConfigSubscription> added = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch attemptingAdd = new CountDownLatch(1);
        List<Integer> seen = new ArrayList<>();
        Thread subscriber;

        synchronized (monitor) {
            subscriber = new Thread(() -> {
                try {
                    attemptingAdd.countDown();
                    added.set(notifier.addUpdateEvent(seen::add));
                } catch (Throwable thrown) {
                    failure.set(thrown);
                }
            });
            subscriber.start();

            assertTrue(attemptingAdd.await(5, TimeUnit.SECONDS));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (subscriber.getState() != Thread.State.BLOCKED && System.nanoTime() < deadline) {
                Thread.yield();
            }
            assertEquals(Thread.State.BLOCKED, subscriber.getState());
            notifier.close();
        }

        subscriber.join(5000);
        assertFalse(subscriber.isAlive());
        assertNull(failure.get());
        assertSame(ConfigSubscription.NONE, added.get());
        notifier.notifyUpdated(1);
        assertTrue(seen.isEmpty());
    }

    @Test
    void closedTokensReleaseTheirListenerAndNotifierReferences() throws Exception {
        ConfigEventNotifier<Integer> notifier = new ConfigEventNotifier<>(new ConfigScope("mod"), new Object());
        List<Integer> seen = new ArrayList<>();
        try (ConfigSubscription subscription = notifier.addUpdateEvent(seen::add)) {
            List<?> events = (List<?>) field(notifier, "updateEvents");
            subscription.close();
            assertNull(field(subscription, "listener"));
            assertNull(field(subscription, "notifier"));
            assertNull(field(subscription, "listeners"));
            notifier.notifyUpdated(5);
            assertTrue(seen.isEmpty());
            assertTrue(events.isEmpty());
        }
    }

    @Test
    void closingDuringDispatchSkipsEventsRemovedFromTheSnapshot() {
        ConfigEventNotifier<Integer> notifier = new ConfigEventNotifier<>(new ConfigScope("mod"), new Object());
        List<Integer> seen = new ArrayList<>();
        try (var _ = notifier.addUpdateEvent(state -> {
            seen.add(state);
            notifier.close();
        }); var _ = notifier.addUpdateEvent(_ -> fail("closed event"))) {
            notifier.notifyUpdated(2);
            assertEquals(List.of(2), seen);
        }
    }

    @Test
    void unsubscribingALaterEventDuringDispatchSkipsItImmediately() {
        ConfigEventNotifier<Integer> notifier = new ConfigEventNotifier<>(new ConfigScope("mod"), new Object());
        AtomicReference<ConfigSubscription> later = new AtomicReference<>();
        List<Integer> seen = new ArrayList<>();
        try (var _ = notifier.addUpdateEvent(_ -> later.get().close());
             ConfigSubscription removed = notifier.addUpdateEvent(_ -> fail("unsubscribed event"));
             var _ = notifier.addUpdateEvent(seen::add)) {
            later.set(removed);
            notifier.notifyUpdated(3);
            notifier.notifyUpdated(4);
            assertEquals(List.of(3, 4), seen);
        }
    }

    @SuppressWarnings({"java:S3011"})
    private static Object field(Object target, String name) throws ReflectiveOperationException {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        Object value = field.get(target);
        return value instanceof AtomicReference<?> reference ? reference.get() : value;
    }
}
