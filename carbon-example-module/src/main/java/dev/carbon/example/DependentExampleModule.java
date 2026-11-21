package dev.carbon.example;

import dev.carbon.api.CarbonModule;
import dev.carbon.api.ModuleContext;

/** Demonstrates Hotwire's dependent-disable cascade. */
public final class DependentExampleModule implements CarbonModule {
    @Override
    public void onInit(ModuleContext context) {
        context.logger().info("Dependent module found its dependency");
    }
}
