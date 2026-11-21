package dev.carbon.hotwire;

import java.time.Instant;
import java.util.UUID;

/** An operation that could not be performed live and waits for a restart. */
public record PendingTask(UUID id, String kind, String target, String reason, Instant created) {
    public static PendingTask of(String kind, String target, String reason) {
        return new PendingTask(UUID.randomUUID(), kind, target, reason, Instant.now());
    }
}
