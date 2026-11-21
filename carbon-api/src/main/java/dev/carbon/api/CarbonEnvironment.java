package dev.carbon.api;

/** Which physical side a module is allowed to run on. */
public enum CarbonEnvironment {
    CLIENT,
    SERVER,
    UNIVERSAL;

    public boolean allows(CarbonEnvironment side) {
        return this == UNIVERSAL || this == side;
    }
}
