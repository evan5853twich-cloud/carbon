package dev.carbon.api;

import dev.carbon.api.event.LifecycleEvent;

/**
 * Base type for native Carbon modules. Override only the phases you need.
 */
public interface CarbonModule {
    default void onPreInit(ModuleContext context) {}
    default void onInit(ModuleContext context) {}
    default void onPostInit(ModuleContext context) {}
    default void onClientInit(ModuleContext context) {}
    default void onServerInit(ModuleContext context) {}
    default void onReady(ModuleContext context) {}
    default void onShutdown(ModuleContext context) {}

    /** Return false if this module cannot be switched off without a restart. */
    default boolean canDisableLive() {
        return true;
    }

    /** Central dispatch; modules may override for custom phase handling. */
    default void onLifecycle(LifecyclePhase phase, ModuleContext context) {
        switch (phase) {
            case PRE_INIT -> onPreInit(context);
            case INIT -> onInit(context);
            case POST_INIT -> onPostInit(context);
            case CLIENT_INIT -> onClientInit(context);
            case SERVER_INIT -> onServerInit(context);
            case READY -> onReady(context);
            case SHUTDOWN -> onShutdown(context);
        }
        context.events().post(new LifecycleEvent(phase, context.metadata().id()));
    }
}
