package dev.carbon.core;

import dev.carbon.api.event.CarbonEvent;
import dev.carbon.api.event.EventBus;
import dev.carbon.api.event.ListenerHandle;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/** Thread-safe, owner-aware synchronous event bus. */
public final class SimpleEventBus implements EventBus {
    private record Entry(ListenerHandle handle, Consumer<? super CarbonEvent> listener) {}

    private final Map<Class<? extends CarbonEvent>, Map<UUID, Entry>> listeners = new ConcurrentHashMap<>();
    private final Map<Object, Set<ListenerHandle>> byOwner = new ConcurrentHashMap<>();

    @Override
    public <T extends CarbonEvent> ListenerHandle register(Class<T> type, Consumer<T> listener) {
        return register(type, listener, listener);
    }

    @Override
    public <T extends CarbonEvent> ListenerHandle register(Class<T> type, Object owner, Consumer<T> listener) {
        ListenerHandle handle = ListenerHandle.of(owner, type);
        Entry entry = new Entry(handle, (Consumer<? super CarbonEvent>) listener);
        listeners.computeIfAbsent(type, key -> new ConcurrentHashMap<>()).put(handle.id(), entry);
        byOwner.computeIfAbsent(owner, key -> ConcurrentHashMap.newKeySet()).add(handle);
        return handle;
    }

    @Override
    public void unregister(ListenerHandle handle) {
        Map<UUID, Entry> bucket = listeners.get(handle.eventType());
        if (bucket != null) bucket.remove(handle.id());
        Set<ListenerHandle> owned = byOwner.get(handle.owner());
        if (owned != null) owned.remove(handle);
    }

    @Override
    public void unregisterAll(Object owner) {
        Set<ListenerHandle> owned = byOwner.remove(owner);
        if (owned == null) return;
        for (ListenerHandle handle : owned) {
            Map<UUID, Entry> bucket = listeners.get(handle.eventType());
            if (bucket != null) bucket.remove(handle.id());
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends CarbonEvent> void post(T event) {
        for (Class<?> type : eventTypesOf(event.getClass())) {
            Map<UUID, Entry> bucket = listeners.get(type);
            if (bucket == null) continue;
            for (Entry entry : new ArrayList<>(bucket.values())) {
                ((Consumer<T>) entry.listener()).accept(event);
            }
        }
    }

    private static List<Class<?>> eventTypesOf(Class<?> type) {
        List<Class<?>> result = new ArrayList<>();
        Class<?> current = type;
        while (current != null && current != Object.class) {
            result.add(current);
            for (Class<?> iface : current.getInterfaces()) {
                if (CarbonEvent.class.isAssignableFrom(iface)) result.add(iface);
            }
            current = current.getSuperclass();
        }
        return Collections.unmodifiableList(result);
    }

    @Override
    public int listenerCount() {
        return listeners.values().stream().mapToInt(Map::size).sum();
    }
}
