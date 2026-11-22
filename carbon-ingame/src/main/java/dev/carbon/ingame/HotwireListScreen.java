package dev.carbon.ingame;

import dev.carbon.api.CarbonLogger;
import dev.carbon.hotwire.HotwireEngine;
import dev.carbon.hotwire.HotwireStore;
import dev.carbon.hotwire.ModrinthModels;
import dev.carbon.hotwire.ServerModProbe;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * The full in-game Hotwire manager: live modules, a Modrinth store, and a
 * server mod-list probe/reconciler. Compiled against the mapped game jar and
 * loaded by Carbon's game classloader through the reflection bootstrap.
 */
public final class HotwireListScreen extends Screen {
    private static final CarbonLogger LOG = CarbonLogger.of("Hotwire/UI");
    private static final int ROWS = 9;

    private static HotwireEngine engine;
    private int tab;
    private int page;
    private String query = "";
    private String host = "localhost";
    private String port = "25565";
    private String status = "Ready";
    private final List<String> detail = new ArrayList<>();
    private ServerModProbe.ServerInfo serverInfo;
    private HotwireStore.Plan plan;
    private boolean busy;
    private List<HotwireStore.StoreItem> storeResults = List.of();

    public HotwireListScreen() {
        this(0, 0, "", "localhost", "25565", "Ready", List.of(), null, null, false, List.of());
    }

    private HotwireListScreen(int tab, int page, String query, String host, String port,
                              String status, List<String> detail, ServerModProbe.ServerInfo serverInfo,
                              HotwireStore.Plan plan, boolean busy,
                              List<HotwireStore.StoreItem> storeResults) {
        super(Component.literal("Hotwire"));
        this.tab = tab;
        this.page = page;
        this.query = query;
        this.host = host;
        this.port = port;
        this.status = status;
        this.detail.addAll(detail);
        this.serverInfo = serverInfo;
        this.plan = plan;
        this.busy = busy;
        this.storeResults = storeResults == null ? List.of() : List.copyOf(storeResults);
        engine = HotwireService.get();
    }

    /** Called reflectively by the bootstrap to bind the live engine. */
    public void initFromService() {
        engine = HotwireService.get();
    }

    @Override
    protected void init() {
        super.init();
        int left = this.width / 2 - 150;
        // Tabs occupy y=14..34; inputs y=40..60; list rows start below both so
        // text fields never steal clicks from the tab buttons.
        int top = 70;

        this.addRenderableWidget(tabButton("Modules", 0, left, 14));
        this.addRenderableWidget(tabButton("Mod store", 1, left + 102, 14));
        this.addRenderableWidget(tabButton("Server sync", 2, left + 204, 14));

        switch (tab) {
            case 1 -> buildStore(left, top);
            case 2 -> buildServer(left, top);
            default -> buildModules(left, top);
        }

        this.addRenderableWidget(Button.builder(Component.literal("Done"),
                        pressed -> this.minecraft.setScreen(null))
                .pos(this.width / 2 - 50, this.height - 26).size(100, 20).build());
    }

    private Button tabButton(String label, int target, int x, int y) {
        Button button = Button.builder(Component.literal((tab == target ? "[ " : "  ") + label + (tab == target ? " ]" : "  ")),
                        pressed -> reopen(target, 0, query, status, detail, serverInfo, plan, storeResults))
                .pos(x, y).size(100, 20).build();
        return button;
    }

    private void buildModules(int left, int top) {
        List<HotwireEngine.ModuleRow> rows = engine == null ? List.of() : engine.snapshot();
        int start = page * ROWS;
        for (int i = 0; i < ROWS && start + i < rows.size(); i++) {
            HotwireEngine.ModuleRow row = rows.get(start + i);
            Button button = Button.builder(
                            Component.literal((row.enabled() ? "[ON]  " : "[OFF] ") + row.id()
                                    + "  (" + row.loader() + ")"),
                            pressed -> toggle(row.id()))
                    .pos(left, top + i * 24).size(300, 20).build();
            button.active = row.hotSwappable() && !busy;
            this.addRenderableWidget(button);
        }
        pager(left, rows.size());
    }

    private void buildStore(int left, int top) {
        EditBox search = new EditBox(this.font, left, 40, 210, 20, Component.literal("Search Modrinth"));
        search.setValue(query);
        search.setResponder(value -> query = value);
        search.setMaxLength(120);
        this.addRenderableWidget(search);
        this.addRenderableWidget(Button.builder(Component.literal("Search"),
                        pressed -> asyncSearch())
                .pos(left + 216, 40).size(84, 20).build());

        // Results are cached in screen state. Querying Modrinth in init() used
        // to block the render thread every time a tab was switched.
        List<HotwireStore.StoreItem> results = storeResults;
        int start = page * ROWS;
        for (int i = 0; i < ROWS && start + i < results.size(); i++) {
            HotwireStore.StoreItem item = results.get(start + i);
            if (item.installed()) {
                this.addRenderableWidget(Button.builder(Component.literal("UP " + item.title()),
                                pressed -> async(() -> engine.update(item.projectId()).message(), detail))
                        .pos(left, top + i * 24).size(145, 20).build());
                this.addRenderableWidget(Button.builder(Component.literal("DEL " + item.versionName()),
                                pressed -> async(() -> engine.uninstall(item.projectId()).message(), detail))
                        .pos(left + 152, top + i * 24).size(148, 20).build());
            } else {
                this.addRenderableWidget(Button.builder(
                                Component.literal("+ " + item.title() + " " + item.versionName()),
                                pressed -> async(() -> engine.install(item.projectId()).message(), detail))
                        .pos(left, top + i * 24).size(300, 20).build());
            }
        }
        pager(left, results.size());
    }

    private void buildServer(int left, int top) {
        EditBox hostBox = new EditBox(this.font, left, 40, 180, 20, Component.literal("Server host"));
        hostBox.setValue(host);
        hostBox.setResponder(value -> host = value);
        this.addRenderableWidget(hostBox);
        EditBox portBox = new EditBox(this.font, left + 186, 40, 60, 20, Component.literal("Port"));
        portBox.setValue(port);
        portBox.setResponder(value -> port = value);
        this.addRenderableWidget(portBox);
        this.addRenderableWidget(Button.builder(Component.literal("Check"),
                        pressed -> async(this::probeServer, detail))
                .pos(left + 252, 40).size(48, 20).build());

        if (serverInfo != null) {
            detail.add("Server: " + serverInfo.summary());
            serverInfo.mods().forEach(mod -> detail.add("  " + mod.id() + " " + mod.version()));
        }
        if (plan != null) {
            plan.install().forEach(id -> detail.add("Need: " + id));
            plan.remove().forEach(id -> detail.add("Extra: " + id));
            this.addRenderableWidget(Button.builder(Component.literal("Apply mod sync"),
                            pressed -> async(() -> engine.applyReconciliation(plan).message(), detail))
                    .pos(left, top).size(300, 20).build());
        }
    }

    /** Searches Modrinth off-thread and caches results for later tab switches. */
    private void asyncSearch() {
        if (busy || this.minecraft == null) return;
        net.minecraft.client.Minecraft client = this.minecraft;
        String term = query;
        reopen(tab, page, query, host, port, "Searching Modrinth...", detail,
                serverInfo, plan, true, storeResults);
        Thread thread = new Thread(() -> {
            List<HotwireStore.StoreItem> found = List.of();
            String message;
            try {
                found = engine == null ? List.of() : engine.storeSearch(term.isBlank() ? "mod" : term);
                message = found.size() + " result(s) for '" + term + "'";
            } catch (Exception e) {
                LOG.warn("Hotwire store search failed: " + e.getMessage());
                message = "Search failed: " + e.getMessage();
            }
            List<HotwireStore.StoreItem> finalResults = found;
            String finalMessage = message;
            client.execute(() -> {
                List<String> updated = new ArrayList<>(detail);
                updated.add(0, finalMessage);
                while (updated.size() > 7) updated.remove(updated.size() - 1);
                reopen(tab, page, query, host, port, finalMessage, updated,
                        serverInfo, plan, false, finalResults);
            });
        }, "hotwire-ui-search");
        thread.setDaemon(true);
        thread.start();
    }

    private void pager(int left, int total) {
        int pages = Math.max(1, (total + ROWS - 1) / ROWS);
        this.addRenderableWidget(Button.builder(Component.literal("<"),
                        pressed -> reopen(tab, Math.max(0, page - 1), query, status, detail, serverInfo, plan, storeResults))
                .pos(left, this.height - 50).size(30, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal((page + 1) + "/" + pages),
                        pressed -> {})
                .pos(left + 34, this.height - 50).size(60, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal(">"),
                        pressed -> reopen(tab, Math.min(pages - 1, page + 1), query, status, detail, serverInfo, plan, storeResults))
                .pos(left + 98, this.height - 50).size(30, 20).build());
    }

    private void toggle(String id) {
        async(() -> {
            HotwireEngine.Result result = engine.toggle(id);
            return result.message();
        }, detail);
    }

    /** Runs blocking Modrinth/network work off the render thread. */
    private void async(java.util.function.Supplier<String> operation, List<String> lines) {
        if (busy || this.minecraft == null) return;
        net.minecraft.client.Minecraft client = this.minecraft;
        reopen(tab, page, query, host, port, "Working...", lines, serverInfo, plan, true, storeResults);
        Thread thread = new Thread(() -> {
            String message;
            try {
                message = operation.get();
            } catch (Exception e) {
                LOG.warn("Hotwire action failed: " + e.getMessage());
                message = "Failed: " + e.getMessage();
            }
            String finalMessage = message;
            client.execute(() -> {
                List<String> updated = new ArrayList<>(lines);
                if (!finalMessage.isBlank()) updated.add(0, finalMessage);
                while (updated.size() > 7) updated.remove(updated.size() - 1);
                reopen(tab, page, query, host, port, finalMessage, updated,
                        serverInfo, plan, false, storeResults);
            });
        }, "hotwire-ui-action");
        thread.setDaemon(true);
        thread.start();
    }

    private String probeServer() {
        int parsedPort;
        try {
            parsedPort = Integer.parseInt(port.trim());
        } catch (NumberFormatException e) {
            return "Invalid port: " + port;
        }
        serverInfo = engine.probeServer(host.trim(), parsedPort);
        plan = engine.reconcilePlan(serverInfo);
        return serverInfo.summary() + " | " + plan.reason();
    }

    private void reopen(int newTab, int newPage, String newQuery, String newStatus,
                        List<String> lines, ServerModProbe.ServerInfo info, HotwireStore.Plan newPlan,
                        List<HotwireStore.StoreItem> results) {
        reopen(newTab, newPage, newQuery, host, port, newStatus, lines, info, newPlan, false, results);
    }

    private void reopen(int newTab, int newPage, String newQuery, String newHost, String newPort,
                        String newStatus, List<String> lines, ServerModProbe.ServerInfo info,
                        HotwireStore.Plan newPlan, boolean isBusy,
                        List<HotwireStore.StoreItem> results) {
        if (this.minecraft == null) return;
        this.minecraft.setScreen(new HotwireListScreen(newTab, newPage, newQuery, newHost, newPort,
                newStatus, lines, info, newPlan, isBusy, results));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        this.renderBackground(graphics, mouseX, mouseY, delta);
        graphics.drawCenteredString(this.font, "Hotwire — modules, store and server sync",
                this.width / 2, 6, 0xFFFFFF);
        int y = this.height - 140;
        graphics.drawString(this.font, status, this.width / 2 - 150, y, 0xFFFF00);
        for (int i = 0; i < detail.size() && i < 5; i++) {
            String line = detail.get(i);
            graphics.drawString(this.font, line.length() > 52 ? line.substring(0, 52) : line,
                    this.width / 2 - 150, y + 11 + i * 10, 0xAAAAAA);
        }
        super.render(graphics, mouseX, mouseY, delta);
    }
}
