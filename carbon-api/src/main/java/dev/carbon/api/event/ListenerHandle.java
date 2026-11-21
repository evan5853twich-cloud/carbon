package dev.carbon.api.event;

import java.util.UUID;

/** Opaque ticket returned when a listener is registered. */
public record ListenerHandle(Object owner, UUID id, Class<? extends CarbonEvent> eventType) {
    public static ListenerHandle of(Object owner, Class<? extends CarbonEvent> eventType) {
        return new ListenerHandle(owner, UUID.randomUUID(), eventType);
    }
}
