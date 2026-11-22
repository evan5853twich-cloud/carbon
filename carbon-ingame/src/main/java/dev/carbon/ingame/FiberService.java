package dev.carbon.ingame;

import dev.carbon.fiber.FiberEngine;

/** Static handoff of the Fiber engine into the game classloader. */
public final class FiberService {
    private static volatile FiberEngine engine;

    private FiberService() {}

    public static void set(FiberEngine value) { engine = value; }

    public static FiberEngine get() { return engine; }
}
