package dev.carbon.ingame;

import dev.carbon.hotwire.HotwireEngine;

/** Static handoff of the Hotwire engine into the game classloader. */
public final class HotwireService {
    private static volatile HotwireEngine engine;

    private HotwireService() {}

    public static void set(HotwireEngine value) { engine = value; }

    public static HotwireEngine get() { return engine; }
}
