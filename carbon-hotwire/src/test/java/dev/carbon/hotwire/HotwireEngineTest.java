package dev.carbon.hotwire;

import dev.carbon.api.CarbonEnvironment;
import dev.carbon.api.CarbonLogger;
import dev.carbon.api.CarbonModule;
import dev.carbon.api.ModuleContext;
import dev.carbon.api.ModuleDependency;
import dev.carbon.api.ModuleMetadata;
import dev.carbon.core.DependencyResolver;
import dev.carbon.core.ModuleManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HotwireEngineTest {
    private static final CarbonLogger LOG = CarbonLogger.of("HotwireTest");

    @TempDir
    Path tempDir;

    private static class Probe implements CarbonModule {}

    private static final class Stubborn extends Probe {
        @Override
        public boolean canDisableLive() {
            return false;
        }
    }

    private static ModuleMetadata metadata(String id, boolean swappable, String... deps) {
        ModuleMetadata.Builder builder = ModuleMetadata.builder(id)
                .version("1.0")
                .hotSwappable(swappable);
        for (String dep : deps) builder.depends(ModuleDependency.mandatory(dep, "*"));
        return builder.build();
    }

    private HotwireEngine engineWith(ModuleManager manager) {
        return new HotwireEngine(manager, tempDir);
    }

    @Test
    void disablingDependencyCascadesToDependents() {
        ModuleManager manager = new ModuleManager(CarbonEnvironment.CLIENT, "1.21.1", LOG);
        manager.registerBuiltin(metadata("ping", true), new Probe());
        manager.registerBuiltin(metadata("pong", true, "ping"), new Probe());

        for (var ordered : DependencyResolver.resolve(
                manager.handles().stream().map(h -> h.metadata()).toList())) {
            manager.enable(ordered.id());
        }
        HotwireEngine engine = engineWith(manager);

        HotwireEngine.Result result = engine.disable("ping");
        assertTrue(result.ok(), result.message());
        assertEquals(2, result.affected().size());
        assertFalse(manager.isEnabled("ping"));
        assertFalse(manager.isEnabled("pong"));
        assertEquals(2, engine.snapshot().stream().filter(row -> !row.enabled()).count());
        manager.shutdown();
    }

    @Test
    void unsafeSwitchIsQueuedInsteadOfApplied() {
        ModuleManager manager = new ModuleManager(CarbonEnvironment.CLIENT, "1.21.1", LOG);
        manager.registerBuiltin(metadata("ping", true), new Probe());
        manager.registerBuiltin(metadata("stubborn", true, "ping"), new Stubborn());

        manager.enable("ping");
        manager.enable("stubborn");
        HotwireEngine engine = engineWith(manager);

        HotwireEngine.Result result = engine.disable("ping");
        assertFalse(result.ok());
        assertTrue(result.restartRequired());
        assertTrue(manager.isEnabled("ping"));
        assertEquals(1, engine.tasks().size());
        assertEquals("ping", engine.tasks().all().get(0).target());
        assertTrue(engine.tasks().all().get(0).reason().contains("stubborn"));
        manager.shutdown();
    }

    @Test
    void toggleEnablesAndDisables() {
        ModuleManager manager = new ModuleManager(CarbonEnvironment.CLIENT, "1.21.1", LOG);
        manager.registerBuiltin(metadata("solo", true), new Probe());
        HotwireEngine engine = engineWith(manager);

        assertTrue(engine.toggle("solo").ok());
        assertTrue(manager.isEnabled("solo"));
        assertTrue(engine.toggle("solo").ok());
        assertFalse(manager.isEnabled("solo"));
        assertFalse(engine.toggle("missing").ok());
        manager.shutdown();
    }
}
