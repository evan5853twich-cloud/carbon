package dev.carbon.hotwire;

/** UI hook. The in-game screen and the console both implement this. */
public interface HotwireFrontend {
    String name();

    default void onStateChanged(HotwireEngine engine) {}

    default void notify(String message) {}
}
