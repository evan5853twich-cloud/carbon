package dev.carbon.launcher.ui;

import java.awt.Color;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Carbon's visual language.
 *
 * <p>The palette is deliberately restrained and neutral with Minecraft's own
 * grass green as the only loud colour. Cards are soft charcoal, strokes are
 * barely visible, and type follows the Windows launcher stack so Carbon reads
 * as a first-party product rather than a hobby tool.</p>
 */
public final class Theme {
    public static final Color CANVAS = new Color(0x141518);
    public static final Color SIDEBAR = new Color(0x1A1B1E);
    public static final Color CARD = new Color(0x212226);
    public static final Color CARD_RAISED = new Color(0x26272B);
    public static final Color FIELD = new Color(0x2B2C30);
    public static final Color STROKE = new Color(0x38393E);
    public static final Color STROKE_SOFT = new Color(0x2B2C30);
    public static final Color TEXT = new Color(0xF2F2F2);
    public static final Color MUTED = new Color(0xA5A6A9);
    public static final Color DIM = new Color(0x74757A);

    /** Minecraft's grass-block green, used for primary actions. */
    public static final Color ACCENT = new Color(0x3C8527);
    public static final Color ACCENT_HOVER = new Color(0x4C9E34);
    public static final Color ACCENT_PRESS = new Color(0x2F6A1F);
    public static final Color ACCENT_TINT = new Color(60, 133, 39, 46);
    public static final Color ON_ACCENT = Color.WHITE;

    public static final Color GOLD = new Color(0xD8A33C);
    public static final Color DANGER = new Color(0xD36A6A);

    public static final String UI_FONT = pickFont(
            "Segoe UI Variable Text", "Segoe UI", "Inter", "Dialog");
    public static final String DISPLAY_FONT = pickFont(
            "Segoe UI Variable Display", "Segoe UI Semibold", "Segoe UI", "Inter", "Dialog");
    public static final String MONO_FONT = pickFont(
            "Cascadia Mono", "Consolas", "JetBrains Mono", "Monospaced");

    private Theme() {
    }

    public static Font font(int style, float size) {
        return new Font(UI_FONT, style, 12).deriveFont(size);
    }

    public static Font display(float size) {
        return new Font(DISPLAY_FONT, Font.BOLD, 12).deriveFont(size);
    }

    private static String pickFont(String... candidates) {
        try {
            Set<String> available = new HashSet<>(List.of(
                    GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
            for (String candidate : candidates) {
                if (available.contains(candidate)) return candidate;
            }
        } catch (Throwable ignored) {
            // Fall through to a logical font.
        }
        return Font.SANS_SERIF;
    }
}
