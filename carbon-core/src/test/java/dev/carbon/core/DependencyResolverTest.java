package dev.carbon.core;

import dev.carbon.api.ModuleDependency;
import dev.carbon.api.ModuleMetadata;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DependencyResolverTest {
    private static ModuleMetadata module(String id, ModuleDependency... dependencies) {
        ModuleMetadata.Builder builder = ModuleMetadata.builder(id).version("1.0.0");
        for (ModuleDependency dependency : dependencies) builder.depends(dependency);
        return builder.build();
    }

    @Test
    void dependencyLoadsFirst() {
        ModuleMetadata base = module("base");
        ModuleMetadata child = module("child", ModuleDependency.mandatory("base", "*"));
        List<ModuleMetadata> order = DependencyResolver.resolve(List.of(child, base));
        assertEquals(List.of("base", "child"), order.stream().map(ModuleMetadata::id).toList());
    }

    @Test
    void subsetUsesOnlyTransitiveDependencies() {
        ModuleMetadata base = module("base");
        ModuleMetadata child = module("child", ModuleDependency.mandatory("base", "*"));
        ModuleMetadata unrelated = module("unrelated");
        List<ModuleMetadata> order = DependencyResolver.resolveSubset(
                List.of(base, child, unrelated), "child");
        assertEquals(List.of("base", "child"), order.stream().map(ModuleMetadata::id).toList());
    }

    @Test
    void cyclesAreRejected() {
        ModuleMetadata a = module("a", ModuleDependency.mandatory("b", "*"));
        ModuleMetadata b = module("b", ModuleDependency.mandatory("a", "*"));
        assertThrows(CarbonException.class, () -> DependencyResolver.resolve(List.of(a, b)));
    }

    @Test
    void missingMandatoryDependencyIsRejected() {
        ModuleMetadata child = module("child", ModuleDependency.mandatory("gone", "*"));
        assertThrows(CarbonException.class, () -> DependencyResolver.resolve(List.of(child)));
    }

    @Test
    void optionalMissingDependencyIsIgnored() {
        ModuleMetadata child = module("child", ModuleDependency.optional("gone", "*"));
        assertEquals(1, DependencyResolver.resolve(List.of(child)).size());
    }

    @Test
    void versionMismatchIsRejected() {
        ModuleMetadata base = base("1.0.0");
        ModuleMetadata child = ModuleMetadata.builder("child")
                .version("1.0.0")
                .depends(ModuleDependency.mandatory("base", ">=2.0.0"))
                .build();
        assertThrows(CarbonException.class, () -> DependencyResolver.resolve(List.of(base, child)));
    }

    @Test
    void reverseDependenciesAreIndexed() {
        ModuleMetadata base = module("base");
        ModuleMetadata child = module("child", ModuleDependency.mandatory("base", "*"));
        assertEquals(List.of("child"), DependencyResolver.dependents(List.of(base, child)).get("base"));
    }

    private static ModuleMetadata base(String version) {
        return ModuleMetadata.builder("base").version(version).build();
    }
}
