package dev.carbon.hotwire;

import dev.carbon.api.CarbonModule;
import dev.carbon.api.ModuleContext;
import dev.carbon.api.event.LifecycleEvent;

/** Native Carbon entrypoint for the built-in Hotwire module. */
public final class HotwireModule implements CarbonModule {
    private HotwireEngine engine;
    private ConsoleFrontend frontend;

    @Override
    public void onInit(ModuleContext context) {
        engine = context.service(HotwireEngine.class).orElse(null);
        if (engine == null) {
            context.logger().warn("HotwireEngine was not published by the launcher; running headless-disabled");
            return;
        }
        frontend = new ConsoleFrontend(context.logger());
        engine.addFrontend(frontend);
        context.events().register(LifecycleEvent.class, this, event ->
                context.logger().info("Lifecycle: " + event.phase() + " (" + event.moduleId() + ")"));
        context.logger().info("Hotwire ready for Minecraft " + context.gameVersion()
                + " — use /hotwire or H in game when the screen frontend is installed");
    }

    @Override
    public void onShutdown(ModuleContext context) {
        if (context.events() != null) context.events().unregisterAll(this);
        engine = null;
        frontend = null;
    }

    /** Switching Hotwire off would remove the tool doing the switching. */
    @Override
    public boolean canDisableLive() {
        return false;
    }

    public HotwireEngine engine() {
        return engine;
    }
}
