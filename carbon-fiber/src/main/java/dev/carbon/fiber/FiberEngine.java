package dev.carbon.fiber;

import dev.carbon.api.ModuleDependency;
import dev.carbon.api.ModuleMetadata;
import dev.carbon.core.DependencyResolver;
import dev.carbon.core.ModuleHandle;
import dev.carbon.core.ModuleManager;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Orchestrates live module swaps. Low-level classloader work belongs to
 * {@link ModuleManager}; Fiber adds dependency cascades, safety checks,
 * rollback, a pending-task queue and the Modrinth browser.
 */
public final class FiberEngine {
    public record ModuleRow(String id, String name, String version, String loader,
                            String state, boolean enabled, boolean hotSwappable,
                            boolean requiresWorldReload) {}

    public record Result(boolean ok, String message, boolean restartRequired, List<String> affected) {
        static Result ok(String message, List<String> affected) {
            return new Result(true, message, false, affected);
        }

        static Result restart(String message, List<String> affected) {
            return new Result(false, message, true, affected);
        }

        static Result fail(String message) {
            return new Result(false, message, false, List.of());
        }
    }

    private final ModuleManager manager;
    private final Path modsDirectory;
    private final TaskQueue tasks = new TaskQueue();
    private final ModrinthClient modrinth = new ModrinthClient();
    private final List<FiberFrontend> frontends = new ArrayList<>();
    private final FiberStore store;
    private final ServerModProbe serverProbe = new ServerModProbe();

    public FiberEngine(ModuleManager manager, Path modsDirectory) {
        this.manager = manager;
        this.modsDirectory = modsDirectory;
        this.store = new FiberStore(this, manager, modrinth, modsDirectory, gameVersion());
    }

    public void addFrontend(FiberFrontend frontend) {
        frontends.add(frontend);
    }

    public TaskQueue tasks() {
        return tasks;
    }

    public ModrinthClient modrinth() {
        return modrinth;
    }

    public String gameVersion() {
        return manager.runtime().gameVersion();
    }

    public List<ModuleRow> snapshot() {
        List<ModuleRow> rows = new ArrayList<>();
        for (ModuleHandle handle : manager.handles()) {
            ModuleMetadata metadata = handle.metadata();
            rows.add(new ModuleRow(
                    metadata.id(),
                    metadata.name(),
                    metadata.version(),
                    metadata.sourceLoader().name(),
                    handle.state().name(),
                    handle.isEnabled(),
                    metadata.hotSwappable() && handle.instance().canDisableLive(),
                    metadata.requiresWorldReload()
            ));
        }
        return rows;
    }

    public Result toggle(String id) {
        Optional<ModuleHandle> handle = manager.get(id);
        if (handle.isEmpty()) return Result.fail("Unknown module: " + id);
        return handle.get().isEnabled() ? disable(id) : enable(id);
    }

    public Result enable(String id) {
        try {
            manager.enable(id);
            return finish(Result.ok("Enabled " + id, List.of(id)));
        } catch (RuntimeException e) {
            return finish(Result.fail("Could not enable " + id + ": " + rootMessage(e)));
        }
    }

    /** Disables a module and every enabled module that depends on it. */
    public Result disable(String id) {
        Optional<ModuleHandle> handle = manager.get(id);
        if (handle.isEmpty()) return Result.fail("Unknown module: " + id);
        if (!handle.get().isEnabled()) {
            return finish(Result.ok(id + " was already off", List.of()));
        }

        List<String> cascade = collectEnabledDependents(id);
        List<String> affected = new ArrayList<>(cascade);
        affected.add(id);

        List<String> unsafe = new ArrayList<>();
        for (String candidate : affected) {
            ModuleHandle candidateHandle = manager.get(candidate).orElse(null);
            if (candidateHandle == null) continue;
            if (!candidateHandle.metadata().hotSwappable()
                    || !candidateHandle.instance().canDisableLive()
                    || candidateHandle.metadata().requiresWorldReload()) {
                unsafe.add(candidate);
            }
        }
        if (!unsafe.isEmpty()) {
            String reason = "Live switch is unsafe for: " + String.join(", ", unsafe);
            tasks.add("disable", id, reason);
            return finish(Result.restart(reason + " — queued for next restart.", affected));
        }

        List<String> order = new ArrayList<>(cascade);
        Collections.reverse(order);
        List<String> switched = new ArrayList<>();
        try {
            for (String candidate : order) {
                manager.disable(candidate);
                switched.add(candidate);
            }
            manager.disable(id);
            switched.add(id);
            return finish(Result.ok("Disabled " + id + " (+" + cascade.size() + " dependents)", switched));
        } catch (RuntimeException e) {
            List<String> rollback = new ArrayList<>(switched);
            Collections.reverse(rollback);
            for (String candidate : rollback) {
                try {
                    manager.enable(candidate);
                } catch (RuntimeException ignored) {
                    // Best effort; the failure is already reported to the player.
                }
            }
            return finish(Result.fail("Switch failed and was rolled back: " + rootMessage(e)));
        }
    }

    public Result reload(String id) {
        Optional<ModuleHandle> handle = manager.get(id);
        if (handle.isEmpty()) return Result.fail("Unknown module: " + id);
        if (!handle.get().metadata().hotSwappable() || !handle.get().instance().canDisableLive()) {
            tasks.add("reload", id, "Module does not support a live switch");
            return finish(Result.restart(id + " needs a restart to reload.", List.of(id)));
        }
        Result stopped = disable(id);
        if (!stopped.ok()) return stopped;
        return enable(id);
    }

    /** Validates metadata, game version and dependencies before committing a jar. */
    public Result addJar(Path jar) {
        try {
            Optional<ModuleMetadata> described = manager.describeJar(jar);
            if (described.isEmpty()) {
                return finish(Result.fail("No Carbon/Fabric/NeoForge descriptor in " + jar.getFileName()));
            }
            ModuleMetadata metadata = described.get();
            if (!metadata.gameVersions().contains(gameVersion())) {
                return finish(Result.fail(metadata.id() + " does not support " + gameVersion()));
            }
            if (manager.get(metadata.id()).isPresent()) {
                return finish(Result.fail(metadata.id() + " is already loaded"));
            }
            for (ModuleDependency dependency : metadata.dependencies()) {
                if (!dependency.mandatory()) continue;
                String depId = dependency.id();
                if (DependencyResolver.BUILTINS.contains(depId)) continue;
                if (manager.get(depId).isEmpty()) {
                    return finish(Result.fail("Missing dependency " + depId + " for " + metadata.id()));
                }
            }
            manager.loadJar(jar);
            Result enabled = enable(metadata.id());
            if (!enabled.ok()) {
                // A failed live injection must not leave a FAILED handle in the
                // registry: the next install would report "already loaded".
                try {
                    manager.remove(metadata.id());
                } catch (RuntimeException ignored) {
                    // Keep the original enable failure as the user-visible error.
                }
            }
            return enabled;
        } catch (Exception e) {
            return finish(Result.fail("Could not add " + jar.getFileName() + ": " + rootMessage(e)));
        }
    }

    public Result downloadAndAdd(String project, String version) {
        try {
            List<ModrinthModels.Version> versions = modrinth.versions(project, gameVersion());
            if (versions.isEmpty()) {
                return finish(Result.fail("No version of " + project + " for " + gameVersion()));
            }
            ModrinthModels.Version chosen = version == null || version.isBlank()
                    ? versions.get(0)
                    : versions.stream()
                            .filter(v -> v.id().equals(version) || v.versionNumber().equals(version))
                            .findFirst()
                            .orElse(versions.get(0));
            if (chosen.files().isEmpty()) {
                return finish(Result.fail("Version " + chosen.name() + " has no downloadable file"));
            }
            Path jar = modrinth.download(chosen.files().get(0), modsDirectory);
            return addJar(jar);
        } catch (Exception e) {
            return finish(Result.fail("Download failed: " + rootMessage(e)));
        }
    }

    public List<ModrinthModels.Project> search(String query) {
        return modrinth.search(query, gameVersion(), 20);
    }

    /** Built-in Modrinth store (browse, install, update, uninstall). */
    public FiberStore store() {
        return store;
    }

    public List<FiberStore.StoreItem> storeSearch(String query) {
        return store.search(query);
    }

    public FiberStore.Receipt install(String projectId) {
        return finish(store.install(projectId));
    }

    public FiberStore.Receipt uninstall(String projectId) {
        return finish(store.uninstall(projectId));
    }

    public FiberStore.Receipt update(String projectId) {
        return finish(store.update(projectId));
    }

    /** Reads a server's version and any advertised mod list via status ping. */
    public ServerModProbe.ServerInfo probeServer(String host, int port) {
        return serverProbe.probe(host, port);
    }

    /** Plans client/server mod reconciliation; removals only for authoritative lists. */
    public FiberStore.Plan reconcilePlan(ServerModProbe.ServerInfo info) {
        return store.plan(info);
    }

    public FiberStore.Receipt applyReconciliation(FiberStore.Plan plan) {
        return finish(store.apply(plan));
    }

    private FiberStore.Receipt finish(FiberStore.Receipt receipt) {
        for (FiberFrontend frontend : frontends) {
            frontend.notify(receipt.message());
            frontend.onStateChanged(this);
        }
        return receipt;
    }

    private List<String> collectEnabledDependents(String id) {
        Map<String, List<String>> reverse = DependencyResolver.dependents(
                manager.handles().stream().map(ModuleHandle::metadata).toList());
        Set<String> visited = new LinkedHashSet<>();
        Deque<String> pending = new ArrayDeque<>();
        pending.add(id);
        while (!pending.isEmpty()) {
            String current = pending.poll();
            for (String dependent : reverse.getOrDefault(current, List.of())) {
                if (visited.add(dependent) && manager.isEnabled(dependent)) pending.add(dependent);
            }
        }
        return new ArrayList<>(visited);
    }

    private Result finish(Result result) {
        for (FiberFrontend frontend : frontends) {
            frontend.notify(result.message());
            frontend.onStateChanged(this);
        }
        return result;
    }

    private static String rootMessage(Throwable throwable) {
        Throwable current = throwable;
        while (current.getCause() != null) current = current.getCause();
        return current.getMessage() == null ? current.getClass().getSimpleName() : current.getMessage();
    }
}
