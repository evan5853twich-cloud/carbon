package dev.carbon.core;

import dev.carbon.api.ModuleDependency;
import dev.carbon.api.ModuleMetadata;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Dependency validation, topological ordering and reverse-dependency lookup. */
public final class DependencyResolver {
    /** Capabilities supplied by the loader or the game itself. */
    // Loader APIs are provisioned into module classloaders by FiberApiSetup,
    // so they count as satisfied even though they are not registered modules.
    public static final Set<String> BUILTINS = Set.of(
            "minecraft", "carbon", "carbon-api", "fabricloader", "fabric", "fabric-api",
            "neoforge", "forge", "fml", "fancymodloader", "eventbus", "java"
    );

    private DependencyResolver() {}

    public static List<ModuleMetadata> resolve(Collection<ModuleMetadata> modules) {
        return resolveSubset(modules, null);
    }

    /**
     * @param targetId when set, only the target and its transitive dependencies are returned
     */
    public static List<ModuleMetadata> resolveSubset(Collection<ModuleMetadata> modules, String targetId) {
        Map<String, ModuleMetadata> byId = index(modules);

        if (targetId != null && !byId.containsKey(targetId)) {
            throw new CarbonException("Unknown module: " + targetId);
        }

        Map<String, Set<String>> graph = new LinkedHashMap<>();
        for (ModuleMetadata metadata : modules) {
            graph.put(metadata.id(), new LinkedHashSet<>());
        }

        for (ModuleMetadata metadata : modules) {
            for (ModuleDependency dependency : metadata.dependencies()) {
                String depId = dependency.id();
                if (BUILTINS.contains(depId)) continue;
                ModuleMetadata dependencyMetadata = byId.get(depId);
                if (dependencyMetadata == null) {
                    if (dependency.mandatory()) {
                        throw new CarbonException("Missing dependency '" + depId
                                + "' required by " + metadata.id());
                    }
                    continue;
                }
                if (!dependency.range().contains(dependencyMetadata.version())) {
                    String problem = "Module " + metadata.id() + " needs " + depId + " "
                            + dependency.range() + " but found " + dependencyMetadata.version();
                    if (dependency.mandatory()) throw new CarbonException(problem);
                    continue;
                }
                if (dependency.ordering() == ModuleDependency.Ordering.BEFORE) {
                    graph.get(metadata.id()).add(depId);
                } else if (dependency.ordering() == ModuleDependency.Ordering.AFTER) {
                    graph.computeIfAbsent(depId, key -> new LinkedHashSet<>()).add(metadata.id());
                }
            }
        }

        Set<String> wanted = new LinkedHashSet<>();
        if (targetId == null) {
            wanted.addAll(graph.keySet());
        } else {
            Deque<String> pending = new ArrayDeque<>();
            pending.add(targetId);
            while (!pending.isEmpty()) {
                String id = pending.poll();
                if (!wanted.add(id)) continue;
                pending.addAll(graph.getOrDefault(id, Set.of()));
            }
        }

        List<String> ordered = topologicalSort(graph, wanted);
        List<ModuleMetadata> result = new ArrayList<>();
        for (String id : ordered) {
            result.add(byId.get(id));
        }
        return List.copyOf(result);
    }

    /** id -> modules that depend on it (directly), for Fiber's disable cascade. */
    public static Map<String, List<String>> dependents(Collection<ModuleMetadata> modules) {
        Map<String, List<String>> result = new HashMap<>();
        for (ModuleMetadata metadata : modules) {
            for (ModuleDependency dependency : metadata.dependencies()) {
                if (BUILTINS.contains(dependency.id())) continue;
                result.computeIfAbsent(dependency.id(), key -> new ArrayList<>()).add(metadata.id());
            }
        }
        return result;
    }

    private static Map<String, ModuleMetadata> index(Collection<ModuleMetadata> modules) {
        Map<String, ModuleMetadata> byId = new HashMap<>();
        for (ModuleMetadata metadata : modules) {
            if (byId.putIfAbsent(metadata.id(), metadata) != null) {
                throw new CarbonException("Duplicate module id: " + metadata.id());
            }
        }
        return byId;
    }

    private static List<String> topologicalSort(Map<String, Set<String>> graph, Set<String> wanted) {
        List<String> order = new ArrayList<>();
        Map<String, Integer> marks = new HashMap<>();
        for (String node : wanted) visit(node, graph, wanted, marks, order, new ArrayDeque<>());
        return order;
    }

    private static void visit(String node, Map<String, Set<String>> graph, Set<String> wanted,
                              Map<String, Integer> marks, List<String> order, Deque<String> stack) {
        Integer mark = marks.get(node);
        if (mark != null && mark == 2) return;
        if (mark != null && mark == 1) {
            throw new CarbonException("Dependency cycle detected: "
                    + String.join(" -> ", stack) + " -> " + node);
        }
        marks.put(node, 1);
        stack.addLast(node);
        for (String dependency : graph.getOrDefault(node, Set.of())) {
            if (wanted.contains(dependency)) visit(dependency, graph, wanted, marks, order, stack);
        }
        stack.removeLast();
        marks.put(node, 2);
        order.add(node);
    }
}
