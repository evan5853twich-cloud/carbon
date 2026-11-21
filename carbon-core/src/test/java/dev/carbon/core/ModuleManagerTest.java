package dev.carbon.core;

import dev.carbon.api.CarbonEnvironment;
import dev.carbon.api.CarbonLogger;
import dev.carbon.api.CarbonModule;
import dev.carbon.api.LifecyclePhase;
import dev.carbon.api.ModuleContext;
import dev.carbon.api.ModuleDependency;
import dev.carbon.api.ModuleMetadata;
import dev.carbon.api.event.LifecycleEvent;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ModuleManagerTest {
    private static final CarbonLogger LOG = CarbonLogger.of("Test");

    private static final class Probe implements CarbonModule {
        final List<LifecyclePhase> phases = new ArrayList<>();

        @Override
        public void onLifecycle(LifecyclePhase phase, ModuleContext context) {
            phases.add(phase);
            CarbonModule.super.onLifecycle(phase, context);
        }
    }

    @Test
    void builtinsEnableInDependencyOrderAndShutDownCleanly() {
        ModuleManager manager = new ModuleManager(CarbonEnvironment.CLIENT, "1.21.1", LOG);
        Probe base = new Probe();
        Probe child = new Probe();

        manager.registerBuiltin(ModuleMetadata.builder("base").version("1.0").build(), base);
        manager.registerBuiltin(ModuleMetadata.builder("child").version("1.0")
                .depends(ModuleDependency.mandatory("base", "*")).build(), child);

        AtomicInteger events = new AtomicInteger();
        manager.events().register(LifecycleEvent.class, child, event -> events.incrementAndGet());

        for (ModuleHandle handle : manager.resolveAll()) manager.enable(handle.id());
        manager.postLifecycle(LifecyclePhase.INIT);

        assertEquals(List.of(LifecyclePhase.PRE_INIT, LifecyclePhase.INIT), base.phases);
        assertEquals(List.of(LifecyclePhase.PRE_INIT, LifecyclePhase.INIT), child.phases);
        assertTrue(events.get() >= 4);

        int before = manager.events().listenerCount();
        manager.disable("child");
        assertTrue(manager.events().listenerCount() < before);
        assertEquals(ModuleState.DISABLED, manager.get("child").orElseThrow().state());

        manager.enable("child");
        assertEquals(ModuleState.ENABLED, manager.get("child").orElseThrow().state());
        manager.shutdown();
    }

    @Test
    void clientOnlyPhasesAreSkippedOnServer() {
        ModuleManager manager = new ModuleManager(CarbonEnvironment.SERVER, "1.20.1", LOG);
        Probe probe = new Probe();
        manager.registerBuiltin(ModuleMetadata.builder("probe").version("1.0").build(), probe);
        manager.enable("probe");
        manager.postLifecycle(LifecyclePhase.CLIENT_INIT);
        assertFalse(probe.phases.contains(LifecyclePhase.CLIENT_INIT));
        manager.shutdown();
    }
}
