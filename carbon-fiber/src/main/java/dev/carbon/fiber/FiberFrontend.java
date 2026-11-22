package dev.carbon.fiber;

/** UI hook. The in-game screen and the console both implement this. */
public interface FiberFrontend {
    String name();

    default void onStateChanged(FiberEngine engine) {}

    default void notify(String message) {}
}
