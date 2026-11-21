package dev.carbon.hotwire;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Cancellable queue of restart-required operations. */
public final class TaskQueue {
    private final Map<UUID, PendingTask> tasks = new LinkedHashMap<>();

    public PendingTask add(String kind, String target, String reason) {
        PendingTask task = PendingTask.of(kind, target, reason);
        tasks.put(task.id(), task);
        return task;
    }

    public List<PendingTask> all() {
        return List.copyOf(tasks.values());
    }

    public Optional<PendingTask> cancel(UUID id) {
        return Optional.ofNullable(tasks.remove(id));
    }

    public void clear() {
        tasks.clear();
    }

    public int size() {
        return tasks.size();
    }

    public List<PendingTask> snapshot() {
        return new ArrayList<>(tasks.values());
    }
}
