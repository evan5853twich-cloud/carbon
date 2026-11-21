package dev.carbon.api.event;

import dev.carbon.api.LifecyclePhase;

/** Posted as modules move through their lifecycle. */
public record LifecycleEvent(LifecyclePhase phase, String moduleId) implements CarbonEvent {
}
