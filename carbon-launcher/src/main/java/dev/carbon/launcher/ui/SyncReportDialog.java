package dev.carbon.launcher.ui;

import dev.carbon.launcher.profile.ServerProfile;
import dev.carbon.launcher.profile.modsync.ServerModInstaller;
import dev.carbon.launcher.profile.modsync.ServerModSync;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.LayoutManager;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.geom.RoundRectangle2D;
import java.util.List;
import java.util.Locale;

import static dev.carbon.launcher.ui.Theme.ACCENT;
import static dev.carbon.launcher.ui.Theme.ACCENT_HOVER;
import static dev.carbon.launcher.ui.Theme.ACCENT_PRESS;
import static dev.carbon.launcher.ui.Theme.ACCENT_TINT;
import static dev.carbon.launcher.ui.Theme.CANVAS;
import static dev.carbon.launcher.ui.Theme.CARD;
import static dev.carbon.launcher.ui.Theme.CARD_RAISED;
import static dev.carbon.launcher.ui.Theme.DANGER;
import static dev.carbon.launcher.ui.Theme.DIM;
import static dev.carbon.launcher.ui.Theme.FIELD;
import static dev.carbon.launcher.ui.Theme.GOLD;
import static dev.carbon.launcher.ui.Theme.MONO_FONT;
import static dev.carbon.launcher.ui.Theme.MUTED;
import static dev.carbon.launcher.ui.Theme.ON_ACCENT;
import static dev.carbon.launcher.ui.Theme.STROKE;
import static dev.carbon.launcher.ui.Theme.STROKE_SOFT;
import static dev.carbon.launcher.ui.Theme.TEXT;
import static dev.carbon.launcher.ui.Theme.display;
import static dev.carbon.launcher.ui.Theme.font;

/**
 * The polished report shown after Carbon syncs a server's mods.
 *
 * <p>It doubles as the "launch anyway?" confirmation: when unresolved channels
 * exist, the primary button is "Launch anyway" and the dialog reports whether
 * the player chose to continue.</p>
 */
public final class SyncReportDialog {
    private boolean approved;
    private final JDialog dialog;

    private SyncReportDialog(Component parent, ServerProfile profile,
                             ServerModSync.Result result, boolean beforeLaunch) {
        Window owner = parent == null ? null : SwingUtilities.getWindowAncestor(parent);
        dialog = new JDialog(owner, "Server mods", Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        dialog.setResizable(true);

        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(CANVAS);
        root.add(buildHeader(profile, result), BorderLayout.NORTH);
        root.add(buildBody(profile, result), BorderLayout.CENTER);
        root.add(buildFooter(profile, result, beforeLaunch), BorderLayout.SOUTH);
        dialog.setContentPane(root);
        dialog.setSize(680, 640);
        dialog.setMinimumSize(new Dimension(580, 520));
        dialog.setLocationRelativeTo(parent);

        dialog.getRootPane().registerKeyboardAction(event -> cancel(),
                javax.swing.KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.getRootPane().setDefaultButton(null);
    }

    public static boolean show(Component parent, ServerProfile profile,
                               ServerModSync.Result result, boolean beforeLaunch) {
        if (SwingUtilities.isEventDispatchThread()) {
            return buildAndShow(parent, profile, result, beforeLaunch);
        }
        boolean[] value = {false};
        try {
            SwingUtilities.invokeAndWait(() ->
                    value[0] = buildAndShow(parent, profile, result, beforeLaunch));
        } catch (Exception ignored) {
            return false;
        }
        return value[0];
    }

    private static boolean buildAndShow(Component parent, ServerProfile profile,
                                        ServerModSync.Result result, boolean beforeLaunch) {
        SyncReportDialog report = new SyncReportDialog(parent, profile, result, beforeLaunch);
        report.dialog.setVisible(true);
        report.dialog.dispose();
        return report.approved;
    }

    private JPanel buildHeader(ServerProfile profile, ServerModSync.Result result) {
        JPanel header = new JPanel(new BorderLayout(16, 0));
        header.setBackground(CANVAS);
        header.setBorder(BorderFactory.createEmptyBorder(26, 30, 18, 30));

        JLabel icon = new JLabel("C");
        icon.setOpaque(true);
        icon.setBackground(ACCENT);
        icon.setForeground(ON_ACCENT);
        icon.setFont(display(22f));
        icon.setHorizontalAlignment(SwingConstants.CENTER);
        icon.setPreferredSize(new Dimension(52, 52));
        icon.setBorder(BorderFactory.createEmptyBorder());
        header.add(icon, BorderLayout.WEST);

        JPanel text = new JPanel();
        text.setOpaque(false);
        text.setLayout(new StackLayout(0));
        JLabel kicker = new JLabel("SERVER MODS");
        kicker.setFont(font(Font.BOLD, 9.5f));
        kicker.setForeground(DIM);
        kicker.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel title = new JLabel(profile.displayName());
        title.setFont(display(23f));
        title.setForeground(TEXT);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel subtitle = new JLabel(profile.address + "   ·   " + profile.loaderLabel()
                + "   ·   Minecraft " + profile.minecraftVersion);
        subtitle.setFont(font(Font.PLAIN, 11.5f));
        subtitle.setForeground(MUTED);
        subtitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        text.add(kicker);
        text.add(strut(4));
        text.add(title);
        text.add(strut(4));
        text.add(subtitle);
        header.add(text, BorderLayout.CENTER);
        return header;
    }

    private JPanel buildBody(ServerProfile profile, ServerModSync.Result result) {
        ServerModInstaller.Result install = result.installer();
        JPanel body = new JPanel(new BorderLayout(0, 16));
        body.setBackground(CANVAS);
        body.setBorder(BorderFactory.createEmptyBorder(0, 30, 8, 30));

        JPanel stats = new JPanel(new GridLayout(1, 4, 10, 0));
        stats.setOpaque(false);
        stats.add(new StatTile("CHANNELS", String.valueOf(result.catalog().namespaceCount()), TEXT));
        stats.add(new StatTile("INSTALLED", String.valueOf(install.installed().size()), ACCENT));
        stats.add(new StatTile("READY", String.valueOf(install.alreadyPresent().size()), TEXT));
        stats.add(new StatTile("MISSING", String.valueOf(install.unresolved().size()),
                install.unresolved().isEmpty() ? ACCENT : GOLD));
        body.add(stats, BorderLayout.NORTH);

        Column column = new Column();
        boolean needsAttention = !install.unresolved().isEmpty();
        if (needsAttention) {
            column.add(section("NEEDS ATTENTION",
                    "These channels are required by the server but have no automatic match."));
            for (ServerModInstaller.Unresolved item : install.unresolved()) {
                column.add(unresolvedRow(item));
            }
            column.add(strut(14));
        }

        if (!install.installed().isEmpty()) {
            column.add(section("INSTALLED THIS TIME", null));
            for (ServerModInstaller.InstalledMod mod : install.installed()) {
                column.add(installedRow(mod));
            }
            column.add(strut(14));
        }

        if (!result.warnings().isEmpty()) {
            column.add(section("NOTES", null));
            for (String warning : result.warnings()) {
                column.add(note(warning, GOLD));
            }
            column.add(strut(12));
        }

        if (result.discovered()) {
            column.add(note("The channel list was refreshed with a short discovery join.", MUTED));
            column.add(strut(10));
        }
        if (!needsAttention && install.installed().isEmpty()) {
            column.add(note("Everything the server asks for is already present. You are ready to play.",
                    ACCENT));
        }
        column.add(note("Report: " + result.report(), DIM));
        column.add(strut(8));

        JScrollPane scroll = new JScrollPane(column);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(18);
        scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        body.add(scroll, BorderLayout.CENTER);
        return body;
    }

    private JPanel buildFooter(ServerProfile profile, ServerModSync.Result result,
                               boolean beforeLaunch) {
        boolean missing = !result.installer().unresolved().isEmpty();
        JPanel footer = new JPanel(new BorderLayout(16, 0));
        footer.setBackground(CANVAS);
        footer.setBorder(BorderFactory.createEmptyBorder(14, 30, 24, 30));

        JLabel hint = new JLabel(beforeLaunch && missing
                ? "Minecraft may disconnect if these channels stay missing."
                : "Channels stay cached for seven days. Sync mods forces a fresh check.");
        hint.setFont(font(Font.PLAIN, 11f));
        hint.setForeground(missing && beforeLaunch ? GOLD : DIM);
        footer.add(hint, BorderLayout.CENTER);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        actions.setOpaque(false);
        if (beforeLaunch && missing) {
            actions.add(action("Not now", false, this::cancel));
            actions.add(action("Launch anyway", true, this::approve));
        } else {
            actions.add(action("Done", true, this::approve));
        }
        footer.add(actions, BorderLayout.EAST);
        return footer;
    }

    private void approve() {
        approved = true;
        dialog.dispose();
    }

    private void cancel() {
        approved = false;
        dialog.dispose();
    }

    private JPanel section(String title, String description) {
        JPanel panel = new JPanel();
        panel.setOpaque(false);
        panel.setLayout(new StackLayout(0));
        panel.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.setBorder(BorderFactory.createEmptyBorder(0, 2, 8, 2));
        JLabel heading = new JLabel(title);
        heading.setFont(font(Font.BOLD, 9.5f));
        heading.setForeground(DIM);
        heading.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(heading);
        if (description != null) {
            JLabel sub = new JLabel("<html>" + escape(description) + "</html>");
            sub.setFont(font(Font.PLAIN, 11f));
            sub.setForeground(MUTED);
            sub.setAlignmentX(Component.LEFT_ALIGNMENT);
            panel.add(strut(3));
            panel.add(sub);
        }
        return panel;
    }

    private JPanel unresolvedRow(ServerModInstaller.Unresolved item) {
        JPanel row = new JPanel(new BorderLayout(12, 0));
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, STROKE_SOFT),
                BorderFactory.createEmptyBorder(9, 2, 9, 2)));

        JLabel name = new JLabel(item.namespace());
        name.setFont(new Font(MONO_FONT, Font.BOLD, 12));
        name.setForeground(TEXT);
        name.setPreferredSize(new Dimension(190, 20));
        row.add(name, BorderLayout.WEST);

        JTextArea reason = new JTextArea(item.reason());
        reason.setEditable(false);
        reason.setLineWrap(true);
        reason.setWrapStyleWord(true);
        reason.setOpaque(false);
        reason.setForeground(MUTED);
        reason.setFont(font(Font.PLAIN, 11f));
        reason.setBorder(null);
        reason.setRows(1);
        row.add(reason, BorderLayout.CENTER);

        JLabel badge = new JLabel("MANUAL");
        badge.setFont(font(Font.BOLD, 8.5f));
        badge.setForeground(GOLD);
        badge.setBorder(BorderFactory.createEmptyBorder(2, 0, 2, 4));
        row.add(badge, BorderLayout.EAST);
        return row;
    }

    private JPanel installedRow(ServerModInstaller.InstalledMod mod) {
        JPanel row = new JPanel(new BorderLayout(12, 0));
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, STROKE_SOFT),
                BorderFactory.createEmptyBorder(7, 2, 7, 2)));

        JLabel title = new JLabel(mod.title());
        title.setFont(font(Font.BOLD, 12f));
        title.setForeground(TEXT);
        title.setPreferredSize(new Dimension(230, 20));
        row.add(title, BorderLayout.WEST);

        String detail = mod.version() + (mod.dependencyOf().isBlank()
                ? "" : "   ·   dependency of " + mod.dependencyOf());
        JLabel version = new JLabel(detail);
        version.setFont(font(Font.PLAIN, 11f));
        version.setForeground(MUTED);
        row.add(version, BorderLayout.CENTER);

        JLabel file = new JLabel(mod.fileName());
        file.setFont(font(Font.PLAIN, 10f));
        file.setForeground(DIM);
        file.setHorizontalAlignment(SwingConstants.RIGHT);
        file.setToolTipText(mod.fileName());
        row.add(file, BorderLayout.EAST);
        return row;
    }

    private JPanel note(String text, Color color) {
        JLabel label = new JLabel("<html>" + escape(text) + "</html>");
        label.setFont(font(Font.PLAIN, 10.5f));
        label.setForeground(color);
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        JPanel wrap = new JPanel(new BorderLayout());
        wrap.setOpaque(false);
        wrap.setAlignmentX(Component.LEFT_ALIGNMENT);
        wrap.setBorder(BorderFactory.createEmptyBorder(0, 2, 0, 2));
        wrap.add(label, BorderLayout.CENTER);
        return wrap;
    }

    private JButton action(String text, boolean primary, Runnable action) {
        JButton button = new JButton(text) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                        RenderingHints.VALUE_ANTIALIAS_ON);
                int width = getWidth();
                int height = getHeight();
                float arc = 8f;
                if (primary) {
                    g2.setColor(!isEnabled() ? new Color(0x2F3A2C)
                            : getModel().isPressed() ? ACCENT_PRESS
                            : getModel().isRollover() ? ACCENT_HOVER : ACCENT);
                    g2.fill(new RoundRectangle2D.Float(0, 0, width, height, arc, arc));
                    setForeground(isEnabled() ? ON_ACCENT : new Color(0x7D8B78));
                } else {
                    g2.setColor(!isEnabled() ? new Color(0x242529)
                            : getModel().isPressed() ? new Color(0x33353A)
                            : getModel().isRollover() ? new Color(0x303237) : CARD_RAISED);
                    g2.fill(new RoundRectangle2D.Float(0, 0, width, height, arc, arc));
                    g2.setColor(getModel().isRollover() && isEnabled()
                            ? new Color(0x4A4C52) : STROKE);
                    g2.setStroke(new BasicStroke(1f));
                    g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, width - 1f, height - 1f, arc, arc));
                    setForeground(isEnabled() ? TEXT : DIM);
                }
                g2.dispose();
                super.paintComponent(g);
            }
        };
        button.setFont(font(Font.BOLD, 12f));
        button.setFocusPainted(false);
        button.setBorderPainted(false);
        button.setContentAreaFilled(false);
        button.setOpaque(false);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        button.setBorder(BorderFactory.createEmptyBorder(9, 18, 9, 18));
        button.setPreferredSize(new Dimension(primary ? 132 : 104, 38));
        button.addActionListener(event -> action.run());
        return button;
    }

    private static final class StatTile extends JPanel {
        private final String caption;
        private final String value;
        private final Color valueColor;

        StatTile(String caption, String value, Color valueColor) {
            this.caption = caption;
            this.value = value;
            this.valueColor = valueColor;
            setOpaque(false);
            setPreferredSize(new Dimension(0, 74));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(CARD);
            g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 10, 10));
            g2.setColor(STROKE);
            g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1f, getHeight() - 1f, 10, 10));
            g2.setFont(font(Font.BOLD, 8.5f));
            g2.setColor(DIM);
            g2.drawString(caption, 14, 20);
            g2.setFont(display(22f));
            g2.setColor(valueColor);
            g2.drawString(value, 14, 52);
            g2.dispose();
        }
    }

    private static final class Column extends JPanel implements Scrollable {
        Column() {
            setOpaque(false);
            setLayout(new StackLayout(0));
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
            return 18;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
            return Math.max(18, visibleRect.height - 24);
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }

    private static final class Stack extends JPanel {
        Stack(int gap) {
            setOpaque(false);
            setLayout(new StackLayout(gap));
        }
    }

    /** Stretches children to the full width, like the main launcher's stack. */
    private static final class StackLayout implements LayoutManager {
        private final int gap;

        StackLayout(int gap) {
            this.gap = gap;
        }

        @Override
        public void addLayoutComponent(String name, Component component) {
        }

        @Override
        public void removeLayoutComponent(Component component) {
        }

        @Override
        public Dimension preferredLayoutSize(java.awt.Container parent) {
            synchronized (parent.getTreeLock()) {
                Insets insets = parent.getInsets();
                int width = 0;
                int height = 0;
                boolean first = true;
                for (Component child : parent.getComponents()) {
                    if (!child.isVisible()) continue;
                    Dimension size = child.getPreferredSize();
                    width = Math.max(width, size.width);
                    if (!first) height += gap;
                    height += size.height;
                    first = false;
                }
                return new Dimension(width + insets.left + insets.right,
                        height + insets.top + insets.bottom);
            }
        }

        @Override
        public Dimension minimumLayoutSize(java.awt.Container parent) {
            return preferredLayoutSize(parent);
        }

        @Override
        public void layoutContainer(java.awt.Container parent) {
            synchronized (parent.getTreeLock()) {
                Insets insets = parent.getInsets();
                int width = parent.getWidth() - insets.left - insets.right;
                int y = insets.top;
                boolean first = true;
                for (Component child : parent.getComponents()) {
                    if (!child.isVisible()) continue;
                    if (!first) y += gap;
                    int height = child.getPreferredSize().height;
                    child.setBounds(insets.left, y, width, height);
                    y += height;
                    first = false;
                }
            }
        }
    }

    private static JComponent strut(int height) {
        JComponent strut = new JComponent() {
            @Override
            public Dimension getPreferredSize() {
                return new Dimension(0, height);
            }

            @Override
            public Dimension getMinimumSize() {
                return getPreferredSize();
            }

            @Override
            public Dimension getMaximumSize() {
                return getPreferredSize();
            }
        };
        strut.setOpaque(false);
        return strut;
    }

    private static String escape(String text) {
        return text == null ? "" : text.replace("&", "&amp;")
                .replace("<", "&lt;").replace(">", "&gt;");
    }
}
