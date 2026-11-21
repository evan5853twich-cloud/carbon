package dev.carbon.api;

/** Ordered phases every Carbon module passes through. */
public enum LifecyclePhase {
    PRE_INIT,
    INIT,
    POST_INIT,
    CLIENT_INIT,
    SERVER_INIT,
    READY,
    SHUTDOWN;

    public boolean isGameStart() {
        return this == CLIENT_INIT || this == SERVER_INIT || this == READY;
    }
}
