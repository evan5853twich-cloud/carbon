package dev.carbon.ingame;

import dev.carbon.api.CarbonLogger;
import dev.carbon.hotwire.HotwireEngine;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * In-game Hotwire screen: lists modules loaded through Carbon and lets the
 * player toggle hot-swappable ones with a click.
 *
 * <p>Compiled against the mapped Minecraft jar; at runtime this class is
 * loaded by Carbon's game classloader through the reflection bootstrap.
 */
public final class HotwireListScreen extends Screen {
    private static final CarbonLogger LOG = CarbonLogger.of("Hotwire/UI");
    private static HotwireEngine engine;

    public HotwireListScreen() {
        super(Component.literal("Hotwire"));
    }

    /** Called reflectively by the bootstrap to bind the live engine. */
    public void initFromService() {
        // The launcher publishes the engine into a static holder so this class,
        // loaded by the game loader, can reach the same instance.
        engine = HotwireService.get();
    }

    @Override
    protected void init() {
        super.init();
        List<HotwireEngine.ModuleRow> rows = engine == null ? List.of() : engine.snapshot();
        int top = 40;
        for (int i = 0; i < rows.size() && i < 12; i++) {
            HotwireEngine.ModuleRow row = rows.get(i);
            final String id = row.id();
            boolean toggleable = row.hotSwappable();
            Button button = Button.builder(
                    Component.literal((row.enabled() ? "[ON]  " : "[OFF] ") + id),
                    pressed -> toggle(id))
                    .pos(this.width / 2 - 100, top + i * 24)
                    .size(200, 20)
                    .build();
            button.active = toggleable;
            this.addRenderableWidget(button);
        }
        this.addRenderableWidget(Button.builder(Component.literal("Done"),
                pressed -> this.minecraft.setScreen(null))
                .pos(this.width / 2 - 50, this.height - 30).size(100, 20).build());
    }

    private void toggle(String id) {
        if (engine == null) return;
        try {
            HotwireEngine.Result result = engine.toggle(id);
            LOG.info("Hotwire UI toggle " + id + ": " + result.message());
            if (this.minecraft != null) this.minecraft.setScreen(new HotwireListScreen());
        } catch (Exception e) {
            LOG.warn("Could not toggle " + id + ": " + e.getMessage());
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        this.renderBackground(graphics, mouseX, mouseY, delta);
        graphics.drawCenteredString(this.font, "Hotwire — live module manager",
                this.width / 2, 15, 0xFFFFFF);
        if (engine == null) {
            graphics.drawCenteredString(this.font, "Hotwire engine unavailable",
                    this.width / 2, this.height / 2, 0xFF5555);
        }
        super.render(graphics, mouseX, mouseY, delta);
    }
}
