package dev.carbon.core;

public enum ModuleState {
    /** Descriptor parsed and instance constructed, but not initialized. */
    LOADED,
    /** All lifecycle phases up to the current game phase have run. */
    ENABLED,
    DISABLING,
    DISABLED,
    FAILED;
}
