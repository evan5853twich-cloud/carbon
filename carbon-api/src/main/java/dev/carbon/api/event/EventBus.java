package dev.carbon.api.event;

import java.util.function.Consumer;

/**
 * Synchronous event bus. Listeners are owned so Hotwire can detach every
 * listener belonging to a module the instant that module is switched off.
 */
public interface EventBus {
    <T extends CarbonEvent> ListenerHandle register(Class<T> type, Consumer<T> listener);

    <T extends CarbonEvent> ListenerHandle register(Class<T> type, Object owner, Consumer<T> listener);

    void unregister(ListenerHandle handle);

    void unregisterAll(Object owner);

    <T extends CarbonEvent> void post(T event);

    int listenerCount();
}
