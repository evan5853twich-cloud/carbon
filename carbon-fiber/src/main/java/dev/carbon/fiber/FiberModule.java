package dev.carbon.fiber;

import dev.carbon.api.CarbonModule;
import dev.carbon.api.ModuleContext;
import dev.carbon.api.event.LifecycleEvent;

/** Native Carbon entrypoint for the built-in Fiber module. */
public final class FiberModule implements CarbonModule {
    private FiberEngine engine;
    private ConsoleFrontend frontend;

    @Override
    public void onInit(ModuleContext context) {
        engine = context.service(FiberEngine.class).orElse(null);
        if (engine == null) {
            context.logger().warn("FiberEngine was not published by the launcher; running headless-disabled");
            return;
        }
        frontend = new ConsoleFrontend(context.logger());
        engine.addFrontend(frontend);
        context.events().register(LifecycleEvent.class, this, event ->
                context.logger().info("Lifecycle: " + event.phase() + " (" + event.moduleId() + ")"));
        context.logger().info("Fiber ready for Minecraft " + context.gameVersion()
                + " — use /fiber or H in game when the screen frontend is installed");
    }

    @Override
    public void onShutdown(ModuleContext context) {
        if (context.events() != null) context.events().unregisterAll(this);
        engine = null;
        frontend = null;
    }

    /** Switching Fiber off would remove the tool doing the switching. */
    @Override
    public boolean canDisableLive() {
        return false;
    }

    public FiberEngine engine() {
        return engine;
    }
}
