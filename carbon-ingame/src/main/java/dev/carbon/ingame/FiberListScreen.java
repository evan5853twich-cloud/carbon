package dev.carbon.ingame;

import dev.carbon.api.CarbonLogger;
import dev.carbon.fiber.FiberEngine;
import dev.carbon.fiber.FiberStore;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * The in-game Fiber manager: live modules and a Modrinth store. Compiled
 * against the mapped game jar and loaded by Carbon's game classloader through
 * the reflection bootstrap.
 */
public final class FiberListScreen extends Screen {
    private static final CarbonLogger LOG = CarbonLogger.of("Fiber/UI");
    private static final int ROWS = 9;

    private static FiberEngine engine;
    private int tab;
    private int page;
    private String query = "";
    private String status = "Ready";
    private final List<String> detail = new ArrayList<>();
    private boolean busy;
    private List<FiberStore.StoreItem> storeResults = List.of();

    public FiberListScreen() {
        this(0, 0, "", "Ready", List.of(), false, List.of());
    }

    private FiberListScreen(int tab, int page, String query, String status,
                            List<String> detail, boolean busy,
                            List<FiberStore.StoreItem> storeResults) {
        super(Component.literal("Fiber"));
        this.tab = tab;
        this.page = page;
        this.query = query;
        this.status = status;
        this.detail.addAll(detail);
        this.busy = busy;
        this.storeResults = storeResults == null ? List.of() : List.copyOf(storeResults);
        engine = FiberService.get();
    }

    /** Called reflectively by the bootstrap to bind the live engine. */
    public void initFromService() {
        engine = FiberService.get();
    }

    @Override
    protected void init() {
        super.init();
        int left = this.width / 2 - 150;
        // Tabs occupy y=14..34; the search field y=40..60; list rows start below
        // both so text fields never steal clicks from the tab buttons.
        int top = 70;

        this.addRenderableWidget(tabButton("Modules", 0, left, 14));
        this.addRenderableWidget(tabButton("Mod store", 1, left + 102, 14));

        if (tab == 1) {
            buildStore(left, top);
        } else {
            buildModules(left, top);
        }

        this.addRenderableWidget(Button.builder(Component.literal("Done"),
                        pressed -> this.minecraft.setScreen(null))
                .pos(this.width / 2 - 50, this.height - 26).size(100, 20).build());
    }

    private Button tabButton(String label, int target, int x, int y) {
        return Button.builder(
                        Component.literal((tab == target ? "[ " : "  ") + label + (tab == target ? " ]" : "  ")),
                        pressed -> reopen(target, 0, query, status, detail, storeResults))
                .pos(x, y).size(100, 20).build();
    }

    private void buildModules(int left, int top) {
        List<FiberEngine.ModuleRow> rows = engine == null ? List.of() : engine.snapshot();
        int start = page * ROWS;
        for (int i = 0; i < ROWS && start + i < rows.size(); i++) {
            FiberEngine.ModuleRow row = rows.get(start + i);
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
        List<FiberStore.StoreItem> results = storeResults;
        int start = page * ROWS;
        for (int i = 0; i < ROWS && start + i < results.size(); i++) {
            FiberStore.StoreItem item = results.get(start + i);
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

    /** Searches Modrinth off-thread and caches results for later tab switches. */
    private void asyncSearch() {
        if (busy || this.minecraft == null) return;
        net.minecraft.client.Minecraft client = this.minecraft;
        String term = query;
        reopen(tab, page, query, "Searching Modrinth...", detail, true, storeResults);
        Thread thread = new Thread(() -> {
            List<FiberStore.StoreItem> found = List.of();
            String message;
            try {
                found = engine == null ? List.of() : engine.storeSearch(term.isBlank() ? "mod" : term);
                message = found.size() + " result(s) for '" + term + "'";
            } catch (Exception e) {
                LOG.warn("Fiber store search failed: " + e.getMessage());
                message = "Search failed: " + e.getMessage();
            }
            List<FiberStore.StoreItem> finalResults = found;
            String finalMessage = message;
            client.execute(() -> {
                List<String> updated = new ArrayList<>(detail);
                updated.add(0, finalMessage);
                while (updated.size() > 7) updated.remove(updated.size() - 1);
                reopen(tab, page, query, finalMessage, updated, false, finalResults);
            });
        }, "fiber-ui-search");
        thread.setDaemon(true);
        thread.start();
    }

    private void pager(int left, int total) {
        int pages = Math.max(1, (total + ROWS - 1) / ROWS);
        this.addRenderableWidget(Button.builder(Component.literal("<"),
                        pressed -> reopen(tab, Math.max(0, page - 1), query, status, detail, storeResults))
                .pos(left, this.height - 50).size(30, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal((page + 1) + "/" + pages),
                        pressed -> {})
                .pos(left + 34, this.height - 50).size(60, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal(">"),
                        pressed -> reopen(tab, Math.min(pages - 1, page + 1), query, status, detail, storeResults))
                .pos(left + 98, this.height - 50).size(30, 20).build());
    }

    private void toggle(String id) {
        async(() -> {
            FiberEngine.Result result = engine.toggle(id);
            return result.message();
        }, detail);
    }

    /** Runs blocking Modrinth/network work off the render thread. */
    private void async(java.util.function.Supplier<String> operation, List<String> lines) {
        if (busy || this.minecraft == null) return;
        net.minecraft.client.Minecraft client = this.minecraft;
        reopen(tab, page, query, "Working...", lines, true, storeResults);
        Thread thread = new Thread(() -> {
            String message;
            try {
                message = operation.get();
            } catch (Exception e) {
                LOG.warn("Fiber action failed: " + e.getMessage());
                message = "Failed: " + e.getMessage();
            }
            String finalMessage = message;
            client.execute(() -> {
                List<String> updated = new ArrayList<>(lines);
                if (!finalMessage.isBlank()) updated.add(0, finalMessage);
                while (updated.size() > 7) updated.remove(updated.size() - 1);
                reopen(tab, page, query, finalMessage, updated, false, storeResults);
            });
        }, "fiber-ui-action");
        thread.setDaemon(true);
        thread.start();
    }

    private void reopen(int newTab, int newPage, String newQuery, String newStatus,
                        List<String> lines, List<FiberStore.StoreItem> results) {
        reopen(newTab, newPage, newQuery, newStatus, lines, false, results);
    }

    private void reopen(int newTab, int newPage, String newQuery, String newStatus,
                        List<String> lines, boolean isBusy,
                        List<FiberStore.StoreItem> results) {
        if (this.minecraft == null) return;
        this.minecraft.setScreen(new FiberListScreen(newTab, newPage, newQuery, newStatus,
                lines, isBusy, results));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        // Screen.renderBackground changed signature across supported versions:
        // 1.20.1 has (GuiGraphics), 1.21.1 has (GuiGraphics, int, int, float).
        // A plain fill works on both and avoids NoSuchMethodError on 1.20.1.
        graphics.fill(0, 0, this.width, this.height, 0xC8100010);
        graphics.drawCenteredString(this.font, "Fiber — modules and mod store",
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
