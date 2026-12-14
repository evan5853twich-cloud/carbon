package dev.carbon.ingame;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.carbon.api.CarbonLogger;
import dev.carbon.fiber.FiberEngine;
import dev.carbon.fiber.FiberStore;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Carbon's in-game control center. It mirrors the desktop launcher's library
 * (servers, mods, settings and account) without leaving Minecraft, and keeps
 * the live Fiber manager available from the same screen.
 *
 * <p>Minecraft screens work in GUI-scaled units, so the layout is deliberately
 * compact and sized from the available height instead of assuming a desktop
 * window. All text uses the game font at integer scale to stay crisp.</p>
 */
public final class FiberListScreen extends Screen {
    private static final CarbonLogger LOG = CarbonLogger.of("Carbon/UI");

    private static final int HOME = 0;
    private static final int SERVERS = 1;
    private static final int MODS = 2;
    private static final int SETTINGS = 3;

    private static final int BG_TOP = 0xF014161A;
    private static final int BG_BOTTOM = 0xF01B1D21;
    private static final int PANEL = 0xFF15171B;
    private static final int PANEL_RAISED = 0xFF212226;
    private static final int PANEL_HOVER = 0xFF27292E;
    private static final int FIELD = 0xFF2B2C30;
    private static final int STROKE = 0xFF38393E;
    private static final int STROKE_SOFT = 0xFF2B2C30;
    private static final int TEXT = 0xFFF2F2F2;
    private static final int MUTED = 0xFFA5A6A9;
    private static final int DIM = 0xFF74757A;
    private static final int ACCENT = 0xFF3C8527;
    private static final int ACCENT_HOVER = 0xFF4C9E34;
    private static final int ACCENT_DARK = 0xFF2F6A1F;
    private static final int ACCENT_TINT = 0x2E3C8527;
    private static final int GOLD = 0xFFD8A33C;
    private static final int BLUE = 0xFF7FA8D8;

    private static final int HEADER = 34;
    private static final int TABS = 26;
    private static final int CONTENT_TOP = HEADER + TABS + 4;
    private static final int FOOTER = 18;

    private static FiberEngine engine;

    private int tab = HOME;
    private int modView;
    private int scroll;
    private int scrollStep = 27;
    private int maxScroll;
    private String query = "";
    private String status = "Ready";
    private boolean busy;
    private List<FiberStore.StoreItem> storeResults = List.of();
    private CarbonData.Settings settings = CarbonData.settings();
    private EditBox search;

    private final List<Hotspot> hotspots = new ArrayList<>();

    public FiberListScreen() {
        super(Component.literal("Carbon"));
        engine = FiberService.get();
    }

    /** Called reflectively by the bootstrap to bind the live engine. */
    public void initFromService() {
        engine = FiberService.get();
        settings = CarbonData.settings();
    }

    @Override
    protected void init() {
        super.init();
        hotspots.clear();
        if (tab == MODS && modView == 1) {
            SearchGeometry geometry = searchGeometry();
            search = new EditBox(this.font, geometry.x() + 5, geometry.y(),
                    geometry.width() - 10, 18, Component.literal("Search Modrinth"));
            search.setValue(query);
            search.setResponder(value -> query = value);
            search.setMaxLength(100);
            search.setBordered(false);
            search.setHint(Component.literal("Search Modrinth…"));
            search.setTextColor(TEXT);
            search.setTextColorUneditable(MUTED);
            addRenderableWidget(search);
        } else {
            search = null;
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        hotspots.clear();
        graphics.fillGradient(0, 0, this.width, this.height, BG_TOP, BG_BOTTOM);

        int x = windowX();
        int y = windowY();
        int w = windowWidth();
        int h = windowHeight();

        panel(graphics, x, y, w, h, PANEL, STROKE);
        paintHeader(graphics, x, y, w, mouseX, mouseY);
        paintTabs(graphics, x, y, w, mouseX, mouseY);

        int contentTop = y + CONTENT_TOP;
        int contentBottom = y + h - FOOTER;
        switch (tab) {
            case SERVERS -> paintServers(graphics, x, contentTop, w, contentBottom, mouseX, mouseY);
            case MODS -> paintMods(graphics, x, contentTop, w, contentBottom, mouseX, mouseY);
            case SETTINGS -> paintSettings(graphics, x, contentTop, w, contentBottom, mouseX, mouseY);
            default -> paintHome(graphics, x, contentTop, w, contentBottom, mouseX, mouseY);
        }

        paintFooter(graphics, x, y, w, h);
        // Deliberately not calling super.render(): Screen.render() applies the
        // menu-blur post effect, which would blur the UI we just drew.
        if (search != null) search.render(graphics, mouseX, mouseY, delta);
    }

    private void paintHeader(GuiGraphics graphics, int x, int y, int w, int mouseX, int mouseY) {
        graphics.fill(x + 1, y + 1, x + w - 1, y + HEADER, PANEL_RAISED);
        graphics.fill(x + 1, y + HEADER, x + w - 1, y + HEADER + 1, STROKE_SOFT);

        int badge = 20;
        graphics.fill(x + 11, y + 7, x + 11 + badge, y + 7 + badge, ACCENT);
        graphics.fill(x + 11, y + 7, x + 11 + badge, y + 10, ACCENT_HOVER);
        graphics.drawCenteredString(this.font, "C", x + 11 + badge / 2, y + 11, 0xFFFFFFFF);

        graphics.drawString(this.font, "CARBON", x + 40, y + 6, TEXT, true);
        graphics.drawString(this.font, "MINECRAFT LAUNCHER", x + 41, y + 19, DIM, false);

        CarbonData.Account account = CarbonData.account();
        String name = account.signedIn() ? account.username() : "Not signed in";
        String sub = account.signedIn() ? "Microsoft account" : "Sign in from launcher";
        graphics.drawString(this.font, name, x + w - 40 - this.font.width(name), y + 7,
                account.signedIn() ? MUTED : DIM, false);
        graphics.drawString(this.font, sub, x + w - 40 - this.font.width(sub), y + 19, DIM, false);

        button(graphics, x + w - 26, y + 9, 15, 15, "x", false, mouseX, mouseY, this::onClose);
    }

    private void paintTabs(GuiGraphics graphics, int x, int y, int w, int mouseX, int mouseY) {
        int tabY = y + HEADER;
        int tabX = x + 12;
        String[] labels = {"Home", "Servers", "Mods", "Settings"};
        for (int i = 0; i < labels.length; i++) {
            int width = this.font.width(labels[i]) + 24;
            boolean active = tab == i;
            boolean hover = inside(tabX, tabY, width, TABS, mouseX, mouseY);
            graphics.drawString(this.font, labels[i], tabX + 12, tabY + 9,
                    active ? TEXT : hover ? TEXT : MUTED, false);
            if (active) {
                graphics.fill(tabX + 8, tabY + TABS - 3, tabX + width - 8, tabY + TABS, ACCENT);
            }
            final int target = i;
            hotspot(tabX, tabY, width, TABS, () -> {
                tab = target;
                modView = 0;
                scroll = 0;
                status = "Ready";
                rebuild();
            });
            tabX += width;
        }
        graphics.fill(x + 1, y + HEADER + TABS, x + w - 1, y + HEADER + TABS + 1, STROKE_SOFT);
    }

    private void paintFooter(GuiGraphics graphics, int x, int y, int w, int h) {
        graphics.fill(x + 1, y + h - FOOTER, x + w - 1, y + h - FOOTER + 1, STROKE_SOFT);
        int dot = busy ? GOLD : ACCENT;
        graphics.fill(x + 16, y + h - 12, x + 22, y + h - 6, dot);
        graphics.drawString(this.font, trim(status, w - 190), x + 28, y + h - 13,
                busy ? GOLD : MUTED, false);
        String mark = "Carbon 1.0  ·  Minecraft " + gameVersion();
        graphics.drawString(this.font, mark, x + w - 16 - this.font.width(mark),
                y + h - 13, DIM, false);
    }

    private void paintHome(GuiGraphics graphics, int x, int top, int w, int bottom,
                           int mouseX, int mouseY) {
        int left = x + 16;
        int width = w - 32;
        int available = bottom - top;
        maxScroll = 0;
        int heroHeight = clamp(available * 38 / 100, 44, 92);

        graphics.fill(left, top, left + width, top + heroHeight, 0xFF1D2A1A);
        graphics.fill(left, top, left + width, top + 1, 0xFF365A2A);
        for (int i = 0; i < 10; i++) {
            int bx = left + width - 22 - (i * 43 % Math.max(40, width / 3));
            int by = top + 10 + (i * 23 % Math.max(12, heroHeight - 20));
            graphics.fill(bx, by, bx + 12, by + 12, i % 2 == 0 ? 0x183C8527 : 0x103C8527);
        }

        CarbonData.Account account = CarbonData.account();
        String greeting = account.signedIn() ? "Welcome back, " + account.username() : "Welcome to Carbon";
        graphics.drawString(this.font, "CARBON LIBRARY", left + 12, top + 8, ACCENT_HOVER, false);
        if (available >= 170 && width >= 440) {
            drawScaled(graphics, trim(greeting, (width - 128) / 2), left + 12, top + 19, 2f,
                    TEXT, true);
        } else {
            graphics.drawString(this.font, trim(greeting, width - 120), left + 12, top + 20, TEXT, true);
        }
        CarbonData.Server current = CarbonData.currentServer().orElse(null);
        String subtitle = current == null
                ? "Your servers, mods and settings in one place."
                : current.displayName() + "  ·  " + current.loaderLabel();
        graphics.drawString(this.font, trim(subtitle, width - 120), left + 13, top + 38, MUTED, false);

        button(graphics, left + width - 104, top + heroHeight - 30, 92, 22, "RESUME GAME", true,
                mouseX, mouseY, this::onClose);

        int statTop = top + heroHeight + 8;
        int statHeight = clamp(available * 24 / 100, 30, 50);
        int gap = 8;
        int statWidth = (width - gap * 2) / 3;
        int loaded = engine == null ? 0 : (int) engine.snapshot().stream()
                .filter(FiberEngine.ModuleRow::enabled).count();
        int total = engine == null ? 0 : engine.snapshot().size();
        int servers = CarbonData.servers().size();
        statCard(graphics, left, statTop, statWidth, statHeight, "MODS",
                loaded + " / " + total, "loaded live", ACCENT);
        statCard(graphics, left + statWidth + gap, statTop, statWidth, statHeight, "SERVERS",
                String.valueOf(servers), "saved profiles", GOLD);
        statCard(graphics, left + (statWidth + gap) * 2, statTop, statWidth, statHeight,
                "MEMORY", settings.memoryMb() + " MB",
                settings.windowWidth() + " × " + settings.windowHeight(), BLUE);

        int quickTop = statTop + statHeight + 8;
        graphics.drawString(this.font, "QUICK ACTIONS", left, quickTop, DIM, false);
        int buttonWidth = (width - gap * 2) / 3;
        button(graphics, left, quickTop + 11, buttonWidth, 20, "Servers", false, mouseX, mouseY, () -> {
            tab = SERVERS;
            scroll = 0;
            status = "Ready";
            rebuild();
        });
        button(graphics, left + buttonWidth + gap, quickTop + 11, buttonWidth, 20, "Mods", false,
                mouseX, mouseY, () -> {
                    tab = MODS;
                    modView = 0;
                    scroll = 0;
                    status = "Ready";
                    rebuild();
                });
        button(graphics, left + (buttonWidth + gap) * 2, quickTop + 11, buttonWidth, 20,
                "Settings", false, mouseX, mouseY, () -> {
                    tab = SETTINGS;
                    scroll = 0;
                    status = "Ready";
                    rebuild();
                });

        int noteTop = quickTop + 37;
        if (noteTop + 10 <= bottom) {
            graphics.drawString(this.font,
                    "Press H anywhere in the game to open Carbon. Mod changes apply live.",
                    left, noteTop, DIM, false);
        }
    }

    private void paintServers(GuiGraphics graphics, int x, int top, int w, int bottom,
                              int mouseX, int mouseY) {
        int left = x + 16;
        int width = w - 32;
        List<CarbonData.Server> servers = CarbonData.servers();
        String currentId = CarbonData.currentProfileId();
        int listTop = top + 2;
        int rowHeight = 38;
        int footer = 12;
        int viewBottom = bottom - footer;
        int viewHeight = Math.max(1, viewBottom - listTop);
        int contentHeight = servers.size() * rowHeight;
        scrollStep = rowHeight;
        maxScroll = contentHeight <= viewHeight ? 0
                : ((contentHeight - viewHeight + rowHeight - 1) / rowHeight) * rowHeight;
        scroll = clamp(scroll, 0, maxScroll);

        if (servers.isEmpty()) {
            graphiteEmpty(graphics, left, listTop, width, Math.min(viewHeight, 56),
                    "No servers saved yet", "Add one in the desktop launcher, then reopen this menu.");
        } else {
            graphics.enableScissor(left, listTop, left + width, viewBottom);
            for (int i = 0; i < servers.size(); i++) {
                CarbonData.Server server = servers.get(i);
                int rowY = listTop + i * rowHeight - scroll;
                if (rowY < listTop || rowY + rowHeight - 4 > viewBottom) continue;
                boolean current = server.id().equals(currentId);
                boolean hover = inside(left, rowY, width, rowHeight - 4, mouseX, mouseY);
                graphics.fill(left, rowY, left + width, rowY + rowHeight - 4,
                        current ? 0xFF1E2B1B : hover ? PANEL_HOVER : PANEL_RAISED);
                graphics.fill(left, rowY, left + 3, rowY + rowHeight - 4,
                        current ? ACCENT : server.neoForge() ? ACCENT_DARK
                                : server.fabric() ? GOLD : STROKE);

                String loader = server.loaderLabel();
                int badgeWidth = this.font.width(loader) + 10;
                graphics.fill(left + 10, rowY + 4, left + 10 + badgeWidth, rowY + 15,
                        server.neoForge() ? ACCENT_TINT : server.fabric()
                                ? 0x30D8A33C : 0x22FFFFFF);
                graphics.drawString(this.font, loader, left + 15, rowY + 6,
                        server.neoForge() ? ACCENT_HOVER : server.fabric() ? GOLD : MUTED, false);
                if (current) {
                    String label = "CURRENT";
                    int labelWidth = this.font.width(label) + 8;
                    graphics.fill(left + 14 + badgeWidth, rowY + 4,
                            left + 14 + badgeWidth + labelWidth, rowY + 15, 0x263C8527);
                    graphics.drawString(this.font, label, left + 18 + badgeWidth, rowY + 6,
                            ACCENT_HOVER, false);
                }

                graphics.drawString(this.font, trim(server.displayName(), width - 250),
                        left + 10 + badgeWidth + 8, rowY + 5, TEXT, false);
                graphics.drawString(this.font,
                        trim(server.address() + "  ·  MC " + server.minecraftVersion() + "  ·  "
                                + server.mods() + (server.mods() == 1 ? " mod" : " mods"),
                                width - 150),
                        left + 10, rowY + 19, DIM, false);

                button(graphics, left + width - 108, rowY + 10, 50, 17, "Folder", false,
                        mouseX, mouseY, () -> CarbonData.open(CarbonData.installRoot()
                                .resolve("profiles").resolve(server.id())));
                button(graphics, left + width - 54, rowY + 10, 44, 17, "Join", true,
                        mouseX, mouseY, () -> restartInto(server));
            }
            graphics.disableScissor();
            scrollbar(graphics, left + width - 3, listTop, viewHeight, contentHeight);
        }

        String count = servers.size() + (servers.size() == 1 ? " saved server" : " saved servers");
        graphics.drawString(this.font, count, left, bottom - 11, DIM, false);
    }

    private void paintMods(GuiGraphics graphics, int x, int top, int w, int bottom,
                           int mouseX, int mouseY) {
        int left = x + 16;
        int width = w - 32;

        int tabY = top + 2;
        int installedWidth = this.font.width("Installed") + 20;
        int storeWidth = this.font.width("Modrinth store") + 20;
        subTab(graphics, left, tabY, installedWidth, "Installed", modView == 0, mouseX, mouseY,
                () -> {
                    modView = 0;
                    scroll = 0;
                    rebuild();
                });
        subTab(graphics, left + installedWidth + 4, tabY, storeWidth, "Modrinth store",
                modView == 1, mouseX, mouseY, () -> {
                    modView = 1;
                    scroll = 0;
                    rebuild();
                });

        if (modView == 0) {
            paintInstalledMods(graphics, left, tabY + 24, width, bottom, mouseX, mouseY);
        } else {
            paintStore(graphics, left, tabY + 24, width, bottom, mouseX, mouseY);
        }
    }

    private void paintInstalledMods(GuiGraphics graphics, int left, int listTop, int width,
                                    int bottom, int mouseX, int mouseY) {
        List<FiberEngine.ModuleRow> rows = engine == null ? List.of() : engine.snapshot();
        int rowHeight = 28;
        int footer = 12;
        int viewBottom = bottom - footer;
        int viewHeight = Math.max(1, viewBottom - listTop);
        int contentHeight = rows.size() * rowHeight;
        scrollStep = rowHeight;
        maxScroll = contentHeight <= viewHeight ? 0
                : ((contentHeight - viewHeight + rowHeight - 1) / rowHeight) * rowHeight;
        scroll = clamp(scroll, 0, maxScroll);

        if (rows.isEmpty()) {
            graphiteEmpty(graphics, left, listTop, width, Math.min(viewHeight, 52),
                    "No modules loaded", "Install a mod from the store or add a jar in the launcher.");
        } else {
            graphics.enableScissor(left, listTop, left + width, viewBottom);
            for (int i = 0; i < rows.size(); i++) {
                FiberEngine.ModuleRow row = rows.get(i);
                int rowY = listTop + i * rowHeight - scroll;
                if (rowY < listTop || rowY + rowHeight - 3 > viewBottom) continue;
                boolean hover = inside(left, rowY, width, rowHeight - 3, mouseX, mouseY);
                graphics.fill(left, rowY, left + width, rowY + rowHeight - 3,
                        row.enabled() ? (hover ? 0xFF243022 : 0xFF1E281C)
                                : hover ? PANEL_HOVER : PANEL_RAISED);
                graphics.fill(left, rowY, left + 3, rowY + rowHeight - 3,
                        row.enabled() ? ACCENT : STROKE);
                String badge = row.enabled() ? "ON" : "OFF";
                int badgeWidth = this.font.width(badge) + 10;
                graphics.fill(left + 9, rowY + 4, left + 9 + badgeWidth, rowY + 15,
                        row.enabled() ? ACCENT_TINT : 0x22FFFFFF);
                graphics.drawString(this.font, badge, left + 14, rowY + 5,
                        row.enabled() ? ACCENT_HOVER : DIM, false);

                graphics.drawString(this.font, trim(row.name(), width - 220), left + 15 + badgeWidth,
                        rowY + 4, row.enabled() ? TEXT : MUTED, false);
                graphics.drawString(this.font,
                        trim(row.id() + "  ·  " + row.loader() + " " + row.version(), width - 220),
                        left + 15 + badgeWidth, rowY + 15, DIM, false);

                boolean safe = row.hotSwappable() && !row.requiresWorldReload();
                String action = safe ? (row.enabled() ? "Turn off" : "Turn on")
                        : (row.enabled() ? "Queue off" : "Queue on");
                button(graphics, left + width - 66, rowY + 5, 58, 17, action,
                        row.enabled() && safe, mouseX, mouseY,
                        () -> toggleModule(row.id()));
            }
            graphics.disableScissor();
            scrollbar(graphics, left + width - 3, listTop, viewHeight, contentHeight);
        }

        String count = rows.size() + (rows.size() == 1 ? " module" : " modules");
        graphics.drawString(this.font, count, left, bottom - 11, DIM, false);
    }

    private void paintStore(GuiGraphics graphics, int left, int listTop, int width, int bottom,
                            int mouseX, int mouseY) {
        SearchGeometry geometry = searchGeometry();
        graphics.fill(geometry.x(), geometry.y(), geometry.x() + geometry.width(),
                geometry.y() + 18, FIELD);
        button(graphics, geometry.x() + geometry.width() + 4, geometry.y(), 46, 18,
                "Search", true, mouseX, mouseY, this::searchStore);

        int resultsTop = listTop + 22;
        int rowHeight = 27;
        int footer = 12;
        int viewBottom = bottom - footer;
        int viewHeight = Math.max(1, viewBottom - resultsTop);
        int contentHeight = storeResults.size() * rowHeight;
        scrollStep = rowHeight;
        maxScroll = contentHeight <= viewHeight ? 0
                : ((contentHeight - viewHeight + rowHeight - 1) / rowHeight) * rowHeight;
        scroll = clamp(scroll, 0, maxScroll);

        if (storeResults.isEmpty()) {
            graphiteEmpty(graphics, left, resultsTop, width, Math.min(viewHeight, 52),
                    busy ? "Searching Modrinth…" : "Search Modrinth",
                    "Type a mod name above, then press Search. Required libraries come too.");
        } else {
            graphics.enableScissor(left, resultsTop, left + width, viewBottom);
            for (int i = 0; i < storeResults.size(); i++) {
                FiberStore.StoreItem item = storeResults.get(i);
                int rowY = resultsTop + i * rowHeight - scroll;
                if (rowY < resultsTop || rowY + rowHeight - 3 > viewBottom) continue;
                boolean hover = inside(left, rowY, width, rowHeight - 3, mouseX, mouseY);
                graphics.fill(left, rowY, left + width, rowY + rowHeight - 3,
                        hover ? PANEL_HOVER : PANEL_RAISED);
                graphics.fill(left, rowY, left + 3, rowY + rowHeight - 3,
                        item.installed() ? ACCENT : STROKE);
                String title = trim(item.title(), width - 260);
                graphics.drawString(this.font, title, left + 10, rowY + 3, TEXT, false);
                if (item.installed()) {
                    String tag = "INSTALLED";
                    int tagX = left + 16 + this.font.width(title);
                    graphics.fill(tagX, rowY + 3, tagX + this.font.width(tag) + 8,
                            rowY + 13, ACCENT_TINT);
                    graphics.drawString(this.font, tag, tagX + 4, rowY + 4, ACCENT_HOVER, false);
                }
                graphics.drawString(this.font, trim(item.description(), width - 220),
                        left + 10, rowY + 14, MUTED, false);
                if (item.installed()) {
                    button(graphics, left + width - 108, rowY + 5, 48, 16, "Update", false,
                            mouseX, mouseY, () -> updateStoreItem(item.projectId()));
                    button(graphics, left + width - 56, rowY + 5, 48, 16, "Remove", false,
                            mouseX, mouseY, () -> uninstallStoreItem(item.projectId()));
                } else {
                    button(graphics, left + width - 56, rowY + 5, 48, 16, "Install", true,
                            mouseX, mouseY, () -> installStoreItem(item.projectId()));
                }
            }
            graphics.disableScissor();
            scrollbar(graphics, left + width - 3, resultsTop, viewHeight, contentHeight);
        }

        graphics.drawString(this.font, "Modrinth only  ·  files are verified before install",
                left, bottom - 11, DIM, false);
    }

    private void paintSettings(GuiGraphics graphics, int x, int top, int w, int bottom,
                               int mouseX, int mouseY) {
        int left = x + 16;
        int width = w - 32;
        maxScroll = 0;

        int gridTop = top + 2;
        int gap = 8;
        int cardWidth = (width - gap) / 2;
        int cardHeight = Math.min(74, (bottom - gridTop - gap) / 2);
        settingsCard(graphics, left, gridTop, cardWidth, cardHeight, "MEMORY",
                settings.memoryMb() + " MB", "Restart to apply",
                mouseX, mouseY, new String[]{"-512", "+512"}, new Runnable[]{
                        () -> changeMemory(-512), () -> changeMemory(512)});
        settingsCard(graphics, left + cardWidth + gap, gridTop, cardWidth, cardHeight, "WINDOW",
                settings.windowWidth() + " × " + settings.windowHeight(), "Launcher window size",
                mouseX, mouseY, new String[]{"-", "+"}, new Runnable[]{
                        () -> changeWindow(-40, 0), () -> changeWindow(40, 0)});
        settingsCard(graphics, left, gridTop + cardHeight + gap, cardWidth, cardHeight,
                "GAME FOLDER", trim(CarbonData.installRoot().toString(), cardWidth - 80),
                "Minecraft files, profiles and logs", mouseX, mouseY,
                new String[]{"Open"}, new Runnable[]{() -> CarbonData.open(CarbonData.installRoot())});
        settingsCard(graphics, left + cardWidth + gap, gridTop + cardHeight + gap, cardWidth,
                cardHeight, "ACCOUNT", CarbonData.account().signedIn()
                        ? CarbonData.account().username() : "Not signed in",
                "Switch in the desktop launcher", mouseX, mouseY,
                new String[]{"Home"}, new Runnable[]{() -> CarbonData.open(CarbonData.carbonHome())});
    }

    private void settingsCard(GuiGraphics graphics, int x, int y, int width, int height,
                              String label, String value, String hint,
                              int mouseX, int mouseY, String[] actions, Runnable[] callbacks) {
        graphics.fill(x, y, x + width, y + height, PANEL_RAISED);
        graphics.fill(x, y, x + 3, y + height, ACCENT_DARK);
        graphics.drawString(this.font, label, x + 10, y + 6, DIM, false);
        graphics.drawString(this.font, trim(value, width - 20), x + 10, y + 18, TEXT, false);
        if (height >= 62) {
            graphics.drawString(this.font, trim(hint, width - 20), x + 10, y + 30, MUTED, false);
        }
        int buttonX = x + width - 8;
        for (int i = actions.length - 1; i >= 0; i--) {
            int buttonWidth = Math.max(28, this.font.width(actions[i]) + 12);
            buttonX -= buttonWidth;
            button(graphics, buttonX, y + height - 23, buttonWidth, 17, actions[i], false,
                    mouseX, mouseY, callbacks[i]);
            buttonX -= 4;
        }
    }

    private void statCard(GuiGraphics graphics, int x, int y, int width, int height,
                          String label, String value, String detail, int accent) {
        graphics.fill(x, y, x + width, y + height, PANEL_RAISED);
        graphics.fill(x, y, x + 3, y + height, accent);
        graphics.drawString(this.font, label, x + 9, y + 5, DIM, false);
        graphics.drawString(this.font, trim(value, width - 18), x + 9, y + 15, TEXT, false);
        graphics.drawString(this.font, trim(detail, width - 18), x + 9, y + height - 12, MUTED, false);
    }

    private void graphiteEmpty(GuiGraphics graphics, int x, int y, int width, int height,
                                String title, String hint) {
        int boxHeight = Math.max(40, height);
        graphics.fill(x, y, x + width, y + boxHeight, PANEL);
        graphics.fill(x, y, x + width, y + 1, STROKE_SOFT);
        graphics.drawCenteredString(this.font, title, x + width / 2, y + 14, TEXT);
        graphics.drawCenteredString(this.font, trim(hint, width - 30),
                x + width / 2, y + 26, MUTED);
    }

    private void subTab(GuiGraphics graphics, int x, int y, int width, String label,
                        boolean active, int mouseX, int mouseY, Runnable action) {
        boolean hover = inside(x, y, width, 20, mouseX, mouseY);
        graphics.fill(x, y, x + width, y + 20,
                active ? ACCENT_TINT : hover ? PANEL_HOVER : PANEL_RAISED);
        graphics.drawString(this.font, label, x + 8, y + 6, active ? ACCENT_HOVER : MUTED, false);
        if (active) graphics.fill(x + 5, y + 17, x + width - 5, y + 19, ACCENT);
        hotspot(x, y, width, 20, action);
    }

    private void scrollbar(GuiGraphics graphics, int x, int top, int viewHeight, int contentHeight) {
        if (maxScroll <= 0 || contentHeight <= 0) return;
        graphics.fill(x, top, x + 3, top + viewHeight, 0x332B2C30);
        int thumb = Math.max(18, viewHeight * viewHeight / contentHeight);
        thumb = Math.min(viewHeight, thumb);
        int travel = viewHeight - thumb;
        int offset = travel * scroll / maxScroll;
        graphics.fill(x, top + offset, x + 3, top + offset + thumb, 0xFF4A4C52);
    }

    private void button(GuiGraphics graphics, int x, int y, int width, int height,
                        String label, boolean primary, int mouseX, int mouseY,
                        Runnable action) {
        boolean hover = inside(x, y, width, height, mouseX, mouseY);
        int fill = primary
                ? (hover ? ACCENT_HOVER : ACCENT)
                : (hover ? PANEL_HOVER : 0xFF26272B);
        graphics.fill(x, y, x + width, y + height, fill);
        graphics.fill(x, y, x + width, y + 1, primary ? 0xFF5FAE44 : 0xFF3A3B40);
        graphics.fill(x, y + height - 1, x + width, y + height, 0x40000000);
        if (!primary && hover) {
            graphics.fill(x, y, x + 1, y + height, 0xFF4A4C52);
            graphics.fill(x + width - 1, y, x + width, y + height, 0xFF4A4C52);
        }
        int textY = y + (height - 8) / 2;
        graphics.drawCenteredString(this.font, label, x + width / 2, textY,
                primary ? 0xFFFFFFFF : TEXT);
        if (action != null) hotspot(x, y, width, height, action);
    }

    private void panel(GuiGraphics graphics, int x, int y, int width, int height,
                       int fill, int border) {
        graphics.fill(x, y, x + width, y + height, fill);
        graphics.fill(x, y, x + width, y + 1, border);
        graphics.fill(x, y + height - 1, x + width, y + height, border);
        graphics.fill(x, y, x + 1, y + height, border);
        graphics.fill(x + width - 1, y, x + width, y + height, border);
    }

    private void drawScaled(GuiGraphics graphics, String text, int x, int y, float scale,
                            int color, boolean shadow) {
        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.translate(x, y, 0);
        pose.scale(scale, scale, 1f);
        graphics.drawString(this.font, text, 0, 0, color, shadow);
        pose.popPose();
    }

    private void hotspot(int x, int y, int width, int height, Runnable action) {
        hotspots.add(new Hotspot(x, y, width, height, action));
    }

    private boolean inside(int x, int y, int width, int height, int mouseX, int mouseY) {
        return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        for (Hotspot spot : hotspots) {
            if (spot.contains(mouseX, mouseY)) {
                spot.action().run();
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (search != null && search.isFocused()) {
            if (keyCode == 257) { // Enter
                searchStore();
                return true;
            }
        } else if (keyCode == 72) { // H
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (maxScroll <= 0 || scrollY == 0) {
            return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        }
        int step = Math.max(1, scrollStep);
        if (scrollY < 0) {
            scroll = Math.min(maxScroll, scroll + step);
        } else {
            scroll = Math.max(0, scroll - step);
        }
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void toggleModule(String id) {
        if (engine == null || busy) return;
        runAsync(() -> engine.toggle(id).message());
    }

    private void searchStore() {
        if (engine == null || busy) return;
        busy = true;
        status = "Searching Modrinth…";
        scroll = 0;
        rebuild();
        String term = query == null || query.isBlank() ? "mod" : query;
        Minecraft client = this.minecraft;
        Thread thread = new Thread(() -> {
            List<FiberStore.StoreItem> found = List.of();
            String message;
            try {
                found = engine.storeSearch(term);
                message = found.size() + " result(s) for '" + term + "'";
            } catch (Exception e) {
                LOG.warn("Carbon store search failed: " + e.getMessage());
                message = "Search failed: " + e.getMessage();
            }
            List<FiberStore.StoreItem> finalFound = found;
            String finalMessage = message;
            client.execute(() -> {
                storeResults = finalFound;
                busy = false;
                status = finalMessage;
                scroll = 0;
                rebuild();
            });
        }, "carbon-ui-search");
        thread.setDaemon(true);
        thread.start();
    }

    private void installStoreItem(String project) {
        if (engine == null || busy) return;
        runAsync(() -> engine.install(project).message());
    }

    private void updateStoreItem(String project) {
        if (engine == null || busy) return;
        runAsync(() -> engine.update(project).message());
    }

    private void uninstallStoreItem(String project) {
        if (engine == null || busy) return;
        runAsync(() -> engine.uninstall(project).message());
    }

    private void runAsync(Supplier<String> operation) {
        if (busy || this.minecraft == null) return;
        Minecraft client = this.minecraft;
        busy = true;
        status = "Working…";
        rebuild();
        Thread thread = new Thread(() -> {
            String message;
            try {
                message = operation.get();
            } catch (Exception e) {
                LOG.warn("Carbon menu action failed: " + e.getMessage());
                message = "Failed: " + e.getMessage();
            }
            String finalMessage = message;
            client.execute(() -> {
                busy = false;
                status = finalMessage;
                rebuild();
            });
        }, "carbon-ui-action");
        thread.setDaemon(true);
        thread.start();
    }

    private void restartInto(CarbonData.Server server) {
        if (busy) return;
        if (!CarbonData.queueLaunch(server)) {
            status = "Could not queue " + server.displayName() + " for restart.";
            return;
        }
        busy = true;
        status = "Restarting into " + server.displayName() + "…";
        rebuild();
        Minecraft client = this.minecraft;
        Thread thread = new Thread(() -> {
            try {
                Thread.sleep(700L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            try {
                if (client != null) client.execute(client::stop);
            } catch (Throwable failure) {
                LOG.warn("Could not restart Minecraft: " + failure);
            }
        }, "carbon-ui-restart");
        thread.setDaemon(true);
        thread.start();
    }

    private void changeMemory(int delta) {
        int memory = Math.max(1024, Math.min(32768, settings.memoryMb() + delta));
        settings = new CarbonData.Settings(memory, settings.windowWidth(),
                settings.windowHeight(), settings.installDir(), settings.version());
        CarbonData.saveSettings(settings);
        status = "Memory set to " + memory + " MB for the next launch.";
        rebuild();
    }

    private void changeWindow(int widthDelta, int heightDelta) {
        int width = Math.max(640, Math.min(3840, settings.windowWidth() + widthDelta));
        int height = Math.max(480, Math.min(2160, settings.windowHeight() + heightDelta));
        settings = new CarbonData.Settings(settings.memoryMb(), width, height,
                settings.installDir(), settings.version());
        CarbonData.saveSettings(settings);
        status = "Window set to " + width + " × " + height + " for the next launch.";
        rebuild();
    }

    private void rebuild() {
        if (this.minecraft == null) return;
        this.init(this.minecraft, this.width, this.height);
    }

    private SearchGeometry searchGeometry() {
        int left = windowX() + 16;
        int top = windowY() + CONTENT_TOP + 26;
        int width = windowWidth() - 32 - 50;
        return new SearchGeometry(left, top, Math.max(70, width));
    }

    private int windowX() {
        return (this.width - windowWidth()) / 2;
    }

    private int windowY() {
        return (this.height - windowHeight()) / 2;
    }

    private int windowWidth() {
        return Math.min(this.width - 16, 860);
    }

    private int windowHeight() {
        return Math.min(this.height - 16, 560);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private String gameVersion() {
        if (engine != null) return engine.gameVersion();
        CarbonData.Settings settings = CarbonData.settings();
        return settings.version() == null || settings.version().isBlank()
                ? "1.21.1" : settings.version();
    }

    private String trim(String text, int maxWidth) {
        if (text == null) return "";
        if (this.font.width(text) <= maxWidth) return text;
        String ellipsis = "…";
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            if (this.font.width(result.toString() + text.charAt(i) + ellipsis) > maxWidth) break;
            result.append(text.charAt(i));
        }
        return result + ellipsis;
    }

    private record Hotspot(int x, int y, int width, int height, Runnable action) {
        boolean contains(double mouseX, double mouseY) {
            return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
        }
    }

    private record SearchGeometry(int x, int y, int width) {
    }
}
