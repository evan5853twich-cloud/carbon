package dev.carbon.fiber;

import dev.carbon.api.CarbonLogger;

/** Headless frontend, also used by tests and dedicated servers. */
public final class ConsoleFrontend implements FiberFrontend {
    private final CarbonLogger logger;

    public ConsoleFrontend(CarbonLogger logger) {
        this.logger = logger;
    }

    @Override
    public String name() {
        return "console";
    }

    @Override
    public void notify(String message) {
        logger.info(message);
    }

    @Override
    public void onStateChanged(FiberEngine engine) {
        logger.info("Fiber state changed: " + engine.snapshot().size() + " modules visible");
    }
}
