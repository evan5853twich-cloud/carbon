package dev.carbon.example;

import dev.carbon.api.CarbonModule;
import dev.carbon.api.ModuleContext;

/** Tiny native module used to demonstrate live switching. */
public final class ExampleModule implements CarbonModule {
    @Override
    public void onPreInit(ModuleContext context) {
        context.logger().info("Example module says hello on " + context.gameVersion());
    }

    @Override
    public void onShutdown(ModuleContext context) {
        context.logger().info("Example module shut down cleanly");
    }
}
