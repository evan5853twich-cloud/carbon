package dev.carbon.launcher.ui;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.carbon.api.ModuleMetadata;
import dev.carbon.auth.MicrosoftAuth;
import dev.carbon.compat.fabric.FabricModAdapter;
import dev.carbon.compat.neoforge.NeoForgeModAdapter;
import dev.carbon.installer.FabricInstaller;
import dev.carbon.installer.MinecraftInstaller;
import dev.carbon.installer.NeoForgeInstaller;
import dev.carbon.launcher.FabricLauncher;
import dev.carbon.launcher.NeoForgeLauncher;
import dev.carbon.launcher.profile.ModpackImporter;
import dev.carbon.launcher.profile.ProfileStore;
import dev.carbon.launcher.profile.ServerProfile;
import dev.carbon.launcher.profile.modsync.ChannelCatalog;
import dev.carbon.launcher.profile.modsync.ServerModSync;
import dev.carbon.launcher.settings.LauncherSettings;
import dev.carbon.version.VersionProfile;
import dev.carbon.version.VersionRegistry;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.Scrollable;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import javax.swing.border.MatteBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.GridLayout;
import java.awt.Image;
import java.awt.Insets;
import java.awt.LayoutManager;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
import static dev.carbon.launcher.ui.Theme.SIDEBAR;
import static dev.carbon.launcher.ui.Theme.STROKE;
import static dev.carbon.launcher.ui.Theme.STROKE_SOFT;
import static dev.carbon.launcher.ui.Theme.TEXT;
import static dev.carbon.launcher.ui.Theme.UI_FONT;
import static dev.carbon.launcher.ui.Theme.display;
import static dev.carbon.launcher.ui.Theme.font;

/** Card-based desktop launcher for Carbon, built on FlatLaf. */
public final class LauncherApp {
    private final LauncherSettings settings = LauncherSettings.load();
    private final MicrosoftAuth auth = new MicrosoftAuth();
    private final AtomicBoolean busy = new AtomicBoolean();
    private final List<NavButton> navButtons = new ArrayList<>();

    private JFrame frame;
    private CardLayout cards;
    private JPanel content;
    private JButton playButton;
    private JButton accountButton;
    private JLabel accountLabel;
    private JLabel accountSub;
    private Avatar avatar;
    private JComboBox<String> versionCombo;
    private JLabel versionDescription;
    private JLabel memoryStatValue;
    private JProgressBar progressBar;
    private JTextArea statusArea;
    private JLabel statusLine;
    private JLabel activityState;
    private DefaultListModel<ModEntry> modsModel;
    private JList<ModEntry> modsList;
    private JLabel modsCount;
    private CardLayout modsViews;
    private JPanel modsDeck;
    private DefaultListModel<ServerProfile> serverModel;
    private JList<ServerProfile> serverList;
    private JLabel serverCount;
    private CardLayout serverViews;
    private JPanel serverDeck;
    private JButton serverPlayButton;
    private JButton serverSyncButton;
    private JLabel serverDetail;
    private JTextField installDirField;
    private JSpinner memoryField;
    private JSpinner widthField;
    private JSpinner heightField;
    private MicrosoftAuth.Session session;

    public static void main(String[] args) {
        System.setProperty("awt.useSystemAAFontSettings", "on");
        System.setProperty("swing.aatext", "true");
        System.setProperty("flatlaf.useWindowDecorations", "true");
        FlatLaf.setup(new FlatDarkLaf());
        configureUiDefaults();
        JFrame.setDefaultLookAndFeelDecorated(true);
        JDialog.setDefaultLookAndFeelDecorated(true);
        SwingUtilities.invokeLater(() -> new LauncherApp().show());
    }

    private static void configureUiDefaults() {
        UIManager.put("defaultFont", font(Font.PLAIN, 13f));
        UIManager.put("Panel.background", CANVAS);
        UIManager.put("Label.foreground", TEXT);
        UIManager.put("Label.disabledForeground", DIM);
        UIManager.put("Button.foreground", TEXT);
        UIManager.put("Component.arc", 8);
        UIManager.put("Button.arc", 8);
        UIManager.put("TextComponent.arc", 8);
        UIManager.put("Component.focusWidth", 0);
        UIManager.put("Component.innerFocusWidth", 0);
        UIManager.put("Component.accentColor", ACCENT);
        UIManager.put("Component.focusColor", ACCENT);
        UIManager.put("Component.borderColor", STROKE);
        UIManager.put("Component.disabledBorderColor", STROKE_SOFT);
        UIManager.put("ScrollBar.width", 10);
        UIManager.put("ScrollBar.thumbArc", 10);
        UIManager.put("ScrollBar.thumbInsets", new Insets(2, 2, 2, 2));
        UIManager.put("ScrollBar.track", CANVAS);
        UIManager.put("ScrollBar.thumb", new Color(0x3D3F44));
        UIManager.put("ScrollBar.hoverThumbColor", new Color(0x4C4E54));
        UIManager.put("ComboBox.background", FIELD);
        UIManager.put("ComboBox.foreground", TEXT);
        UIManager.put("ComboBox.selectionBackground", ACCENT_TINT);
        UIManager.put("ComboBox.selectionForeground", TEXT);
        UIManager.put("TextField.background", FIELD);
        UIManager.put("TextField.foreground", TEXT);
        UIManager.put("TextField.caretForeground", TEXT);
        UIManager.put("Spinner.background", FIELD);
        UIManager.put("Spinner.foreground", TEXT);
        UIManager.put("List.background", CARD);
        UIManager.put("List.foreground", TEXT);
        UIManager.put("List.selectionBackground", ACCENT_TINT);
        UIManager.put("TextArea.background", CARD);
        UIManager.put("TextArea.foreground", TEXT);
        UIManager.put("OptionPane.background", CARD);
        UIManager.put("OptionPane.messageForeground", TEXT);
        UIManager.put("ToolTip.background", FIELD);
        UIManager.put("ToolTip.foreground", TEXT);
        UIManager.put("ProgressBar.background", FIELD);
        UIManager.put("ProgressBar.foreground", ACCENT);
    }

    private void show() {
        session = auth.load(settings.sessionFile());
        buildUi();
        refreshAccount();
        refreshVersions();
        refreshMods();
        refreshServers();
        frame.setVisible(true);
    }

    private void buildUi() {
        frame = new JFrame("Carbon Launcher");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setSize(1180, 764);
        frame.setMinimumSize(new Dimension(1020, 700));
        frame.setLocationRelativeTo(null);
        frame.setResizable(true);
        frame.setBackground(CANVAS);

        cards = new CardLayout();
        content = new JPanel(cards);
        content.setOpaque(false);
        content.add(buildServersPanel(), "servers");
        content.add(buildPlayPanel(), "play");
        content.add(buildModsPanel(), "mods");
        content.add(buildSettingsPanel(), "settings");

        JPanel main = new JPanel(new BorderLayout());
        main.setBackground(CANVAS);
        main.add(buildTopNav(), BorderLayout.NORTH);
        main.add(content, BorderLayout.CENTER);
        main.add(buildFooter(), BorderLayout.SOUTH);

        frame.setContentPane(main);
        frame.setIconImages(windowIcons());
        frame.getRootPane().putClientProperty("JRootPane.titleBarBackground", SIDEBAR);
        frame.getRootPane().putClientProperty("JRootPane.titleBarForeground", TEXT);
        frame.getRootPane().putClientProperty("JRootPane.titleBarInactiveBackground", SIDEBAR);
        frame.getRootPane().putClientProperty("JRootPane.titleBarInactiveForeground", MUTED);
        showCard("servers");
    }

    private JPanel buildTopNav() {
        JPanel bar = new JPanel(new BorderLayout(24, 0));
        bar.setBackground(SIDEBAR);
        bar.setPreferredSize(new Dimension(0, 68));
        bar.setBorder(new javax.swing.border.CompoundBorder(
                new MatteBorder(0, 0, 1, 0, STROKE_SOFT),
                BorderFactory.createEmptyBorder(0, 20, 0, 16)));

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        left.setOpaque(false);
        left.add(buildBrand());

        JPanel nav = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
        nav.setOpaque(false);
        nav.setBorder(BorderFactory.createEmptyBorder(0, 26, 0, 0));
        nav.add(new NavButton("Servers", "servers", Glyph.SERVERS));
        nav.add(new NavButton("Play", "play", Glyph.PLAY));
        nav.add(new NavButton("Mods", "mods", Glyph.MODS));
        nav.add(new NavButton("Settings", "settings", Glyph.SETTINGS));
        left.add(nav);
        bar.add(left, BorderLayout.WEST);
        bar.add(buildAccountChip(), BorderLayout.EAST);
        return bar;
    }

    private JPanel buildBrand() {
        JPanel brand = new JPanel();
        brand.setOpaque(false);
        brand.setLayout(new BoxLayout(brand, BoxLayout.X_AXIS));
        brand.setBorder(BorderFactory.createEmptyBorder(0, 2, 0, 0));
        brand.setAlignmentY(Component.CENTER_ALIGNMENT);

        brand.add(new Monogram(34));
        brand.add(Box.createHorizontalStrut(11));

        JPanel names = new JPanel();
        names.setOpaque(false);
        names.setLayout(new StackLayout(0));
        names.setAlignmentY(Component.CENTER_ALIGNMENT);
        JLabel name = new JLabel("CARBON");
        name.setFont(display(16f));
        name.setForeground(TEXT);
        name.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel sub = new JLabel("MINECRAFT LAUNCHER");
        sub.setFont(font(Font.BOLD, 8f));
        sub.setForeground(DIM);
        sub.setAlignmentX(Component.LEFT_ALIGNMENT);
        names.add(name);
        names.add(strut(1));
        names.add(sub);
        brand.add(names);
        brand.add(Box.createHorizontalStrut(14));
        return brand;
    }

    private JPanel buildAccountChip() {
        Card card = new Card(new BorderLayout(10, 0), 10);
        card.setBackground(CARD_RAISED);
        card.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));

        avatar = new Avatar();
        card.add(avatar, BorderLayout.WEST);

        JPanel names = new JPanel();
        names.setOpaque(false);
        names.setLayout(new StackLayout(0));
        JLabel caption = new JLabel("MICROSOFT ACCOUNT");
        caption.setFont(font(Font.BOLD, 7.8f));
        caption.setForeground(DIM);
        caption.setAlignmentX(Component.LEFT_ALIGNMENT);
        accountLabel = new JLabel("Not signed in");
        accountLabel.setFont(font(Font.BOLD, 11.5f));
        accountLabel.setForeground(TEXT);
        accountLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        accountSub = new JLabel("Sign in to play");
        accountSub.setFont(font(Font.PLAIN, 9.5f));
        accountSub.setForeground(MUTED);
        accountSub.setAlignmentX(Component.LEFT_ALIGNMENT);
        names.add(caption);
        names.add(strut(2));
        names.add(accountLabel);
        names.add(strut(1));
        names.add(accountSub);
        card.add(names, BorderLayout.CENTER);

        accountButton = new LauncherButton("Sign in", false);
        accountButton.setFont(font(Font.BOLD, 10.5f));
        accountButton.setBorder(BorderFactory.createEmptyBorder(6, 11, 6, 11));
        accountButton.setPreferredSize(new Dimension(74, 28));
        accountButton.addActionListener(event -> startLogin());
        card.add(accountButton, BorderLayout.EAST);
        return card;
    }

    private JPanel buildFooter() {
        JPanel footer = new JPanel(new BorderLayout(12, 0));
        footer.setBackground(SIDEBAR);
        footer.setBorder(new javax.swing.border.CompoundBorder(
                new MatteBorder(1, 0, 0, 0, STROKE_SOFT),
                BorderFactory.createEmptyBorder(7, 18, 7, 18)));

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        left.setOpaque(false);
        left.add(new Dot(7, ACCENT));
        statusLine = new JLabel("Ready");
        statusLine.setFont(font(Font.PLAIN, 11.5f));
        statusLine.setForeground(MUTED);
        left.add(statusLine);
        footer.add(left, BorderLayout.WEST);

        JLabel right = new JLabel("Fabric + NeoForge  ·  Java 21 bundled");
        right.setFont(font(Font.PLAIN, 11f));
        right.setForeground(DIM);
        footer.add(right, BorderLayout.EAST);
        return footer;
    }
    private JPanel buildServersPanel() {
        JPanel page = new JPanel(new BorderLayout(0, 0));
        page.setOpaque(false);

        page.add(buildServersHero(), BorderLayout.NORTH);

        JPanel body = new JPanel(new BorderLayout(0, 12));
        body.setOpaque(false);
        body.setBorder(BorderFactory.createEmptyBorder(18, 34, 18, 34));

        Card card = new Card(new BorderLayout());
        card.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        serverModel = new DefaultListModel<>();
        serverList = new JList<>(serverModel);
        serverList.setCellRenderer(new ServerRow());
        serverList.setFixedCellHeight(76);
        serverList.setOpaque(false);
        serverList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        serverList.setBackground(CARD);
        serverList.addListSelectionListener(event -> updateServerSelection());
        serverList.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent event) {
                if (event.getClickCount() == 2 && serverList.getSelectedValue() != null) {
                    startProfile(serverList.getSelectedValue());
                }
            }
        });

        serverViews = new CardLayout();
        serverDeck = new JPanel(serverViews);
        serverDeck.setOpaque(false);
        serverDeck.add(scroll(serverList), "list");
        serverDeck.add(buildServersEmpty(), "empty");
        card.add(serverDeck, BorderLayout.CENTER);
        body.add(card, BorderLayout.CENTER);

        JPanel bottom = new JPanel(new BorderLayout(0, 10));
        bottom.setOpaque(false);
        serverDetail = new JLabel(" ");
        serverDetail.setFont(font(Font.PLAIN, 11.5f));
        serverDetail.setForeground(MUTED);
        serverDetail.setBorder(BorderFactory.createEmptyBorder(0, 4, 0, 0));
        bottom.add(serverDetail, BorderLayout.NORTH);

        JPanel actions = new JPanel(new BorderLayout());
        actions.setOpaque(false);
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        left.setOpaque(false);
        serverPlayButton = button("Play", true, this::playSelectedServer);
        serverPlayButton.setPreferredSize(new Dimension(132, 38));
        left.add(serverPlayButton);
        serverSyncButton = button("Sync mods", false, this::syncSelectedMods);
        left.add(serverSyncButton);
        left.add(button("Import pack", false, this::importPackForSelected));
        left.add(button("Open mods", false, this::openSelectedMods));
        actions.add(left, BorderLayout.WEST);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        right.setOpaque(false);
        right.add(button("Remove", false, this::removeSelectedServer));
        right.add(button("Refresh", false, this::refreshServers));
        actions.add(right, BorderLayout.EAST);
        bottom.add(actions, BorderLayout.CENTER);
        body.add(bottom, BorderLayout.SOUTH);
        page.add(body, BorderLayout.CENTER);
        return page;
    }

    private JPanel buildServersHero() {
        HeroArt hero = new HeroArt();
        hero.setLayout(new BorderLayout());
        hero.setBorder(BorderFactory.createEmptyBorder(24, 34, 22, 34));
        hero.setPreferredSize(new Dimension(0, 234));

        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        JLabel kicker = new JLabel("MINECRAFT: JAVA EDITION");
        kicker.setFont(font(Font.BOLD, 10f));
        kicker.setForeground(new Color(255, 255, 255, 180));
        top.add(kicker, BorderLayout.WEST);
        JLabel edition = new JLabel("SERVER LIBRARY");
        edition.setFont(font(Font.BOLD, 9.5f));
        edition.setForeground(new Color(255, 255, 255, 165));
        edition.setBorder(BorderFactory.createLineBorder(new Color(255, 255, 255, 70), 1, true));
        edition.setHorizontalAlignment(SwingConstants.CENTER);
        edition.setPreferredSize(new Dimension(112, 24));
        top.add(edition, BorderLayout.EAST);
        hero.add(top, BorderLayout.NORTH);

        JPanel bottom = new JPanel();
        bottom.setOpaque(false);
        bottom.setLayout(new StackLayout(0));
        HeroTitle title = new HeroTitle("Servers");
        title.setFont(display(40f));
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        HeroTitle subtitle = new HeroTitle(
                "Every server gets its own loader, mods, configs and saves.");
        subtitle.setFont(font(Font.PLAIN, 13f));
        subtitle.setSubtitle(true);
        subtitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        bottom.add(title);
        bottom.add(strut(2));
        bottom.add(subtitle);
        bottom.add(strut(14));

        GlassBar bar = new GlassBar();
        bar.setLayout(new BorderLayout(12, 0));
        bar.setBorder(BorderFactory.createEmptyBorder(9, 14, 9, 10));
        bar.setAlignmentX(Component.LEFT_ALIGNMENT);
        serverCount = new PillLabel();
        serverCount.setForeground(new Color(255, 255, 255, 205));
        bar.add(serverCount, BorderLayout.WEST);
        JButton add = button("Add server", true, this::addServerDialog);
        add.setPreferredSize(new Dimension(124, 34));
        bar.add(add, BorderLayout.EAST);
        bottom.add(bar);
        hero.add(bottom, BorderLayout.SOUTH);
        return hero;
    }

    private JPanel buildServersEmpty() {
        JPanel outer = new JPanel(new java.awt.GridBagLayout());
        outer.setOpaque(false);
        JPanel inner = new JPanel();
        inner.setOpaque(false);
        inner.setLayout(new BoxLayout(inner, BoxLayout.Y_AXIS));

        GlyphIcon icon = new GlyphIcon(Glyph.SERVERS, 68);
        icon.setAlignmentX(Component.CENTER_ALIGNMENT);
        JLabel title = new JLabel("Add your first server");
        title.setFont(display(17f));
        title.setForeground(TEXT);
        title.setAlignmentX(Component.CENTER_ALIGNMENT);
        JLabel hint = new JLabel("Carbon installs the exact mods the server asks for, on the first join.");
        hint.setFont(font(Font.PLAIN, 12f));
        hint.setForeground(MUTED);
        hint.setAlignmentX(Component.CENTER_ALIGNMENT);
        inner.add(icon);
        inner.add(strut(16));
        inner.add(title);
        inner.add(strut(6));
        inner.add(hint);
        inner.add(strut(18));
        JButton add = button("Add server", true, this::addServerDialog);
        add.setAlignmentX(Component.CENTER_ALIGNMENT);
        add.setMaximumSize(new Dimension(150, 38));
        inner.add(add);
        outer.add(inner);
        return outer;
    }

    private JPanel buildPlayPanel() {
        JPanel page = new JPanel(new BorderLayout(0, 16));
        page.setOpaque(false);
        page.setBorder(BorderFactory.createEmptyBorder(28, 34, 18, 34));
        page.add(header("Play", "Start Minecraft with Carbon's live mod runtime"), BorderLayout.NORTH);

        HeroArt hero = new HeroArt();
        hero.setLayout(new BorderLayout());
        hero.setBorder(BorderFactory.createEmptyBorder(22, 28, 20, 28));
        hero.setPreferredSize(new Dimension(0, 324));

        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        JLabel kicker = new JLabel("MINECRAFT: JAVA EDITION");
        kicker.setFont(font(Font.BOLD, 10f));
        kicker.setForeground(new Color(255, 255, 255, 180));
        top.add(kicker, BorderLayout.WEST);
        JLabel edition = new JLabel("CARBON 1.0");
        edition.setFont(font(Font.BOLD, 9.5f));
        edition.setForeground(new Color(255, 255, 255, 165));
        edition.setBorder(BorderFactory.createLineBorder(new Color(255, 255, 255, 70), 1, true));
        edition.setHorizontalAlignment(SwingConstants.CENTER);
        edition.setPreferredSize(new Dimension(92, 24));
        top.add(edition, BorderLayout.EAST);
        hero.add(top, BorderLayout.NORTH);

        JPanel bottom = new JPanel();
        bottom.setOpaque(false);
        bottom.setLayout(new StackLayout(0));

        HeroTitle title = new HeroTitle("Carbon");
        title.setFont(display(38f));
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        HeroTitle subtitle = new HeroTitle("Minecraft 1.21.1  ·  Fabric + NeoForge  ·  Java 21");
        subtitle.setFont(font(Font.PLAIN, 13f));
        subtitle.setSubtitle(true);
        subtitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        bottom.add(title);
        bottom.add(strut(2));
        bottom.add(subtitle);
        bottom.add(strut(16));
        bottom.add(buildPlayControlBar());
        hero.add(bottom, BorderLayout.SOUTH);

        JPanel body = new JPanel(new BorderLayout(0, 16));
        body.setOpaque(false);
        body.add(hero, BorderLayout.NORTH);
        body.add(buildActivityCard(), BorderLayout.CENTER);
        page.add(body, BorderLayout.CENTER);
        return page;
    }

    private JPanel buildPlayControlBar() {
        GlassBar bar = new GlassBar();
        bar.setLayout(new BorderLayout(16, 0));
        bar.setBorder(BorderFactory.createEmptyBorder(12, 16, 12, 16));
        bar.setAlignmentX(Component.LEFT_ALIGNMENT);

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 14, 0));
        left.setOpaque(false);

        JPanel version = new JPanel();
        version.setOpaque(false);
        version.setLayout(new StackLayout(0));
        JLabel versionCaption = new JLabel("VERSION");
        versionCaption.setFont(font(Font.BOLD, 8.5f));
        versionCaption.setForeground(new Color(255, 255, 255, 150));
        versionCaption.setAlignmentX(Component.LEFT_ALIGNMENT);
        versionCombo = new JComboBox<>();
        versionCombo.setFont(font(Font.PLAIN, 13f));
        versionCombo.setPreferredSize(new Dimension(214, 36));
        versionCombo.setMaximumSize(new Dimension(214, 36));
        versionCombo.putClientProperty("JComponent.roundRect", Boolean.TRUE);
        versionCombo.addActionListener(event -> updateVersionDescription());
        versionCombo.setAlignmentX(Component.LEFT_ALIGNMENT);
        version.add(versionCaption);
        version.add(strut(4));
        version.add(versionCombo);
        versionDescription = new JLabel(" ");
        versionDescription.setVisible(false);
        left.add(version);

        JPanel memory = new JPanel();
        memory.setOpaque(false);
        memory.setLayout(new StackLayout(0));
        JLabel memoryCaption = new JLabel("MEMORY");
        memoryCaption.setFont(font(Font.BOLD, 8.5f));
        memoryCaption.setForeground(new Color(255, 255, 255, 150));
        memoryCaption.setAlignmentX(Component.LEFT_ALIGNMENT);
        memoryStatValue = new JLabel(memoryText());
        memoryStatValue.setFont(font(Font.BOLD, 13f));
        memoryStatValue.setForeground(Color.WHITE);
        memoryStatValue.setAlignmentX(Component.LEFT_ALIGNMENT);
        memory.add(memoryCaption);
        memory.add(strut(6));
        memory.add(memoryStatValue);
        left.add(memory);
        bar.add(left, BorderLayout.WEST);

        playButton = new LauncherButton("PLAY", true);
        playButton.setFont(font(Font.BOLD, 17f));
        playButton.setPreferredSize(new Dimension(224, 52));
        playButton.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 0));
        playButton.putClientProperty("JComponent.roundRect", Boolean.TRUE);
        playButton.addActionListener(event -> startGame());
        bar.add(playButton, BorderLayout.EAST);
        return bar;
    }

    private JPanel buildActivityCard() {
        Card card = new Card(new BorderLayout(0, 14));
        card.setBorder(BorderFactory.createEmptyBorder(20, 22, 18, 22));

        JPanel top = new JPanel();
        top.setOpaque(false);
        top.setLayout(new StackLayout(0));

        JPanel row = new JPanel(new BorderLayout());
        row.setOpaque(false);
        JLabel title = new JLabel("Activity");
        title.setFont(display(15f));
        title.setForeground(TEXT);
        row.add(title, BorderLayout.WEST);
        activityState = new JLabel();
        activityState.setFont(font(Font.BOLD, 10.5f));
        markActivity("Ready", DIM);
        row.add(activityState, BorderLayout.EAST);
        top.add(row);
        top.add(strut(12));

        progressBar = new ProgressStrip();
        progressBar.setAlignmentX(Component.LEFT_ALIGNMENT);
        progressBar.setMaximumSize(new Dimension(Short.MAX_VALUE, 6));
        top.add(progressBar);
        card.add(top, BorderLayout.NORTH);

        statusArea = new JTextArea("Ready. Choose a version and press Play.\n\n"
                + "The first launch downloads Minecraft and its libraries. After that Carbon reuses "
                + "the local cache, so later launches start much faster.");
        statusArea.setEditable(false);
        statusArea.setLineWrap(true);
        statusArea.setWrapStyleWord(true);
        statusArea.setOpaque(false);
        statusArea.setForeground(new Color(0xB9BABD));
        statusArea.setFont(new Font(MONO_FONT, Font.PLAIN, 12));
        statusArea.setBorder(null);
        card.add(scroll(statusArea), BorderLayout.CENTER);
        return card;
    }

    private JPanel buildModsPanel() {
        JPanel page = new JPanel(new BorderLayout(0, 14));
        page.setOpaque(false);
        page.setBorder(BorderFactory.createEmptyBorder(28, 34, 18, 34));

        JPanel top = new JPanel(new BorderLayout(12, 0));
        top.setOpaque(false);
        top.add(header("Mods", "Manage the jars used by the local Carbon installation."),
                BorderLayout.CENTER);
        JPanel topActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 4));
        topActions.setOpaque(false);
        modsCount = new PillLabel();
        topActions.add(modsCount);
        JButton add = button("Add JAR", true, this::addMod);
        add.setPreferredSize(new Dimension(112, 38));
        topActions.add(add);
        top.add(topActions, BorderLayout.EAST);
        page.add(top, BorderLayout.NORTH);

        Card card = new Card(new BorderLayout());
        card.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        modsModel = new DefaultListModel<>();
        modsList = new JList<>(modsModel);
        modsList.setCellRenderer(new ModRow());
        modsList.setFixedCellHeight(64);
        modsList.setOpaque(false);
        modsList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        modsList.setBackground(CARD);

        modsViews = new CardLayout();
        modsDeck = new JPanel(modsViews);
        modsDeck.setOpaque(false);
        modsDeck.add(scroll(modsList), "list");
        modsDeck.add(buildModsEmpty(), "empty");
        card.add(modsDeck, BorderLayout.CENTER);
        page.add(card, BorderLayout.CENTER);

        JPanel actions = new JPanel(new BorderLayout());
        actions.setOpaque(false);
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        left.setOpaque(false);
        left.add(button("Enable / Disable", false, this::toggleMod));
        left.add(button("Remove", false, this::removeMod));
        left.add(button("Open folder", false, () -> openFolder(modsDirectory())));
        actions.add(left, BorderLayout.WEST);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        right.setOpaque(false);
        right.add(button("Refresh", false, this::refreshMods));
        actions.add(right, BorderLayout.EAST);
        page.add(actions, BorderLayout.SOUTH);
        return page;
    }

    private JPanel buildModsEmpty() {
        JPanel outer = new JPanel(new java.awt.GridBagLayout());
        outer.setOpaque(false);
        JPanel inner = new JPanel();
        inner.setOpaque(false);
        inner.setLayout(new BoxLayout(inner, BoxLayout.Y_AXIS));

        GlyphIcon icon = new GlyphIcon(Glyph.MODS, 68);
        icon.setAlignmentX(Component.CENTER_ALIGNMENT);
        JLabel title = new JLabel("No mods in this installation");
        title.setFont(display(17f));
        title.setForeground(TEXT);
        title.setAlignmentX(Component.CENTER_ALIGNMENT);
        JLabel hint = new JLabel("Drop in a jar, or add a server profile to sync its mods automatically.");
        hint.setFont(font(Font.PLAIN, 12f));
        hint.setForeground(MUTED);
        hint.setAlignmentX(Component.CENTER_ALIGNMENT);
        inner.add(icon);
        inner.add(strut(16));
        inner.add(title);
        inner.add(strut(6));
        inner.add(hint);
        inner.add(strut(18));
        JButton add = button("Add JAR", true, this::addMod);
        add.setAlignmentX(Component.CENTER_ALIGNMENT);
        add.setMaximumSize(new Dimension(140, 38));
        inner.add(add);
        outer.add(inner);
        return outer;
    }

    private JPanel buildSettingsPanel() {
        JPanel page = new JPanel(new BorderLayout(0, 14));
        page.setOpaque(false);
        page.setBorder(BorderFactory.createEmptyBorder(28, 34, 18, 34));

        JPanel top = new JPanel(new BorderLayout(12, 0));
        top.setOpaque(false);
        top.add(header("Settings", "Launcher preferences for this computer."), BorderLayout.CENTER);
        JPanel saveWrap = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 4));
        saveWrap.setOpaque(false);
        JButton save = button("Save settings", true, this::saveSettings);
        save.setPreferredSize(new Dimension(132, 38));
        saveWrap.add(save);
        top.add(saveWrap, BorderLayout.EAST);
        page.add(top, BorderLayout.NORTH);

        Column column = new Column();
        column.add(buildInstallationCard());
        column.add(strut(14));
        column.add(buildWindowCard());
        column.add(strut(14));
        column.add(buildServerSyncCard());
        column.add(strut(14));
        column.add(buildAboutCard());
        page.add(scroll(column), BorderLayout.CENTER);
        return page;
    }

    private JPanel buildInstallationCard() {
        Card card = new Card(14);
        card.setLayout(new StackLayout(0));
        card.setBorder(BorderFactory.createEmptyBorder(20, 22, 20, 22));

        card.add(sectionTitle("Game installation",
                "Minecraft files are downloaded here on first play and cached locally."));
        card.add(strut(14));

        installDirField = new JTextField(settings.installDir(), 30);
        installDirField.setFont(font(Font.PLAIN, 12.5f));
        installDirField.setPreferredSize(new Dimension(0, 38));
        installDirField.setMargin(new Insets(0, 10, 0, 10));
        installDirField.putClientProperty("JComponent.roundRect", Boolean.TRUE);

        JButton browse = button("Browse", false, this::chooseInstallDir);
        browse.setPreferredSize(new Dimension(104, 38));
        JButton open = button("Open", false,
                () -> openFolder(Path.of(installDirField.getText())));
        open.setPreferredSize(new Dimension(84, 38));

        JPanel row = new JPanel(new BorderLayout(10, 0));
        row.setOpaque(false);
        row.add(installDirField, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        buttons.add(open);
        buttons.add(browse);
        row.add(buttons, BorderLayout.EAST);
        card.add(row);

        return card;
    }

    private JPanel buildWindowCard() {
        Card card = new Card(14);
        card.setLayout(new StackLayout(0));
        card.setBorder(BorderFactory.createEmptyBorder(20, 22, 20, 22));

        card.add(sectionTitle("Game window",
                "Memory allocation and the initial size of the Minecraft window."));
        card.add(strut(14));

        memoryField = styledSpinner(new SpinnerNumberModel(settings.memoryMb(), 1024, 16384, 512));
        widthField = styledSpinner(new SpinnerNumberModel(settings.windowWidth(), 640, 3840, 10));
        heightField = styledSpinner(new SpinnerNumberModel(settings.windowHeight(), 480, 2160, 10));

        JPanel row = new JPanel(new GridLayout(1, 3, 20, 0));
        row.setOpaque(false);
        row.add(labeled("Memory (MB)", memoryField));
        row.add(labeled("Window width", widthField));
        row.add(labeled("Window height", heightField));
        card.add(row);

        return card;
    }

    private JPanel buildServerSyncCard() {
        Card card = new Card(14);
        card.setLayout(new StackLayout(0));
        card.setBorder(BorderFactory.createEmptyBorder(20, 22, 20, 22));

        card.add(sectionTitle("Server mod sync",
                "Carbon learns every mod channel a NeoForge server requires and installs matching "
                        + "Modrinth projects automatically."));
        card.add(strut(12));

        JLabel detail = hint("The first Play on a new server performs a short discovery join. Later "
                + "launches reuse the saved channel list for seven days. Use Sync mods on the Servers "
                + "page to force a fresh check. Mods that are not published on Modrinth are listed in "
                + "the sync report so you can add their jars manually.");
        card.add(detail);
        return card;
    }

    private JPanel buildAboutCard() {
        Card card = new Card(14);
        card.setLayout(new StackLayout(0));
        card.setBorder(BorderFactory.createEmptyBorder(20, 22, 20, 22));
        card.add(sectionTitle("About Carbon",
                "A clean, independent Minecraft launcher with live mod support."));
        card.add(strut(10));

        JTextArea note = new JTextArea("Java 21 is bundled with the Windows build, so no system Java is "
                + "required. Fabric and NeoForge mods are isolated per server profile, and each profile "
                + "keeps its own configs and world saves.\n\nCarbon is not affiliated with Mojang or "
                + "Microsoft. Minecraft is a trademark of Mojang Synergies AB.");
        note.setEditable(false);
        note.setLineWrap(true);
        note.setWrapStyleWord(true);
        note.setForeground(MUTED);
        note.setFont(font(Font.PLAIN, 12f));
        note.setRows(4);
        note.setOpaque(false);
        note.setBorder(null);
        card.add(note);
        card.add(strut(10));

        JLabel link = new JLabel("<html><a style=\"color:#8fd06f\" href=\"\">github.com/evan5853twich-cloud/carbon</a></html>");
        link.setFont(font(Font.PLAIN, 11.5f));
        link.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        link.setAlignmentX(Component.LEFT_ALIGNMENT);
        link.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent event) {
                try {
                    Desktop.getDesktop().browse(java.net.URI.create(
                            "https://github.com/evan5853twich-cloud/carbon"));
                } catch (Exception ignored) {
                    // A missing browser must not break the launcher.
                }
            }
        });
        card.add(link);
        return card;
    }

    private JPanel sectionTitle(String title, String description) {
        JPanel panel = new JPanel();
        panel.setOpaque(false);
        panel.setLayout(new StackLayout(0));
        JLabel heading = new JLabel(title);
        heading.setFont(display(15f));
        heading.setForeground(TEXT);
        heading.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel sub = new JLabel("<html>" + escapeHtml(description) + "</html>");
        sub.setFont(font(Font.PLAIN, 11.5f));
        sub.setForeground(MUTED);
        sub.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(heading);
        panel.add(strut(4));
        panel.add(sub);
        return panel;
    }

    private JPanel header(String title, String subtitle) {
        JPanel panel = new JPanel();
        panel.setOpaque(false);
        panel.setLayout(new StackLayout(0));
        panel.setBorder(BorderFactory.createEmptyBorder(0, 0, 20, 0));
        JLabel heading = new JLabel(title);
        heading.setFont(display(26f));
        heading.setForeground(TEXT);
        heading.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel sub = new JLabel(subtitle);
        sub.setFont(font(Font.PLAIN, 12.5f));
        sub.setForeground(MUTED);
        sub.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(heading);
        panel.add(strut(5));
        panel.add(sub);
        return panel;
    }

    private JPanel stat(String caption, JLabel value) {
        JPanel panel = new JPanel();
        panel.setOpaque(false);
        panel.setLayout(new StackLayout(0));
        JLabel label = new JLabel(caption);
        label.setFont(font(Font.BOLD, 9.5f));
        label.setForeground(DIM);
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        value.setFont(font(Font.BOLD, 12.5f));
        value.setForeground(TEXT);
        value.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(label);
        panel.add(strut(3));
        panel.add(value);
        return panel;
    }

    private JLabel caption(String text) {
        JLabel label = new JLabel(text);
        label.setFont(font(Font.BOLD, 10f));
        label.setForeground(DIM);
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        return label;
    }

    private JLabel hint(String text) {
        JLabel label = new JLabel("<html>" + escapeHtml(text) + "</html>");
        label.setFont(font(Font.PLAIN, 11.5f));
        label.setForeground(MUTED);
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        return label;
    }

    private JPanel labeled(String text, JSpinner spinner) {
        JPanel panel = new JPanel();
        panel.setOpaque(false);
        panel.setLayout(new StackLayout(0));
        JLabel label = new JLabel(text);
        label.setFont(font(Font.BOLD, 10.5f));
        label.setForeground(MUTED);
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        spinner.setAlignmentX(Component.LEFT_ALIGNMENT);
        spinner.setMaximumSize(new Dimension(Short.MAX_VALUE, 36));
        panel.add(label);
        panel.add(strut(6));
        panel.add(spinner);
        return panel;
    }

    private JButton button(String text, boolean primary, Runnable action) {
        LauncherButton button = new LauncherButton(text, primary);
        button.addActionListener(event -> action.run());
        return button;
    }

    private JSpinner styledSpinner(SpinnerNumberModel model) {
        JSpinner spinner = new JSpinner(model);
        spinner.setFont(font(Font.PLAIN, 12.5f));
        spinner.setPreferredSize(new Dimension(0, 36));
        spinner.putClientProperty("JComponent.roundRect", Boolean.TRUE);
        if (spinner.getEditor() instanceof JSpinner.DefaultEditor editor) {
            editor.getTextField().setBackground(FIELD);
            editor.getTextField().setForeground(TEXT);
            editor.getTextField().setCaretColor(TEXT);
        }
        return spinner;
    }

    private void showCard(String card) {
        cards.show(content, card);
        for (NavButton nav : navButtons) {
            nav.setNavSelected(nav.card.equals(card));
        }
        if ("mods".equals(card)) refreshMods();
        if ("servers".equals(card)) refreshServers();
    }

    private void refreshVersions() {
        Map<String, VersionProfile> versions = VersionRegistry.all();
        versionCombo.removeAllItems();
        versions.values().forEach(profile -> versionCombo.addItem(profile.id()));
        String preferred = settings.version();
        if (!versions.containsKey(preferred)) preferred = VersionRegistry.defaultVersion();
        versionCombo.setSelectedItem(preferred);
        updateVersionDescription();
    }

    private void updateVersionDescription() {
        Object selected = versionCombo == null ? null : versionCombo.getSelectedItem();
        if (selected == null) {
            versionDescription.setText(" ");
            return;
        }
        VersionProfile profile = VersionRegistry.get(selected.toString()).orElse(null);
        if (profile == null) {
            versionDescription.setText(" Unsupported version");
            versionDescription.setToolTipText(null);
            return;
        }
        String text = profile.displayName() + " — " + String.join(" · ", profile.notes());
        versionDescription.setText(text);
        versionDescription.setToolTipText(text);
    }

    private void refreshAccount() {
        if (session != null) {
            accountLabel.setText(session.username());
            accountLabel.setToolTipText(session.username());
            accountSub.setText("Microsoft account");
            accountButton.setText("Switch");
            avatar.setInitial(session.username());
        } else {
            accountLabel.setText("Not signed in");
            accountLabel.setToolTipText(null);
            accountSub.setText("Sign in to play");
            accountButton.setText("Sign in");
            avatar.setInitial("?");
        }
    }

    private void markActivity(String text, Color color) {
        if (activityState == null) return;
        activityState.setText("●  " + text);
        activityState.setForeground(color);
    }

    private void setStatus(String message) {
        if (statusArea != null) {
            statusArea.setText(message == null ? "" : message);
            statusArea.setCaretPosition(0);
        }
        if (statusLine != null) {
            String first = message == null ? "" : message.strip().split("\\R", 2)[0];
            if (first.length() > 110) first = first.substring(0, 107) + "…";
            statusLine.setText(first);
        }
    }

    private void startLogin() {
        if (!busy.compareAndSet(false, true)) return;
        playButton.setEnabled(false);
        accountButton.setEnabled(false);
        markActivity("Signing in", ACCENT);
        setStatus("Starting Microsoft sign-in…");
        new SwingWorker<MicrosoftAuth.Session, String>() {
            @Override
            protected MicrosoftAuth.Session doInBackground() throws Exception {
                return auth.login(message -> publish(message));
            }

            @Override
            protected void process(List<String> chunks) {
                setStatus(chunks.get(chunks.size() - 1));
            }

            @Override
            protected void done() {
                try {
                    session = get();
                    auth.save(session, settings.sessionFile());
                    refreshAccount();
                    setStatus("Signed in as " + session.username() + ".");
                } catch (Exception e) {
                    setStatus("Sign-in failed: " + rootMessage(e));
                    JOptionPane.showMessageDialog(frame, rootMessage(e), "Microsoft sign-in failed",
                            JOptionPane.ERROR_MESSAGE);
                } finally {
                    busy.set(false);
                    playButton.setEnabled(true);
                    accountButton.setEnabled(true);
                    markActivity("Ready", DIM);
                }
            }
        }.execute();
    }

    private void startGame() {
        launch(null);
    }

    private void startProfile(ServerProfile profile) {
        launch(profile);
    }

    private void launch(ServerProfile profile) {
        if (!busy.compareAndSet(false, true)) return;
        saveSettingsSilently();
        playButton.setEnabled(false);
        accountButton.setEnabled(false);
        if (serverPlayButton != null) serverPlayButton.setEnabled(false);
        playButton.setText("LAUNCHING…");
        progressBar.setValue(0);
        markActivity("Preparing", ACCENT);
        setStatus("Checking Minecraft files…");

        final Path installRoot = settings.installPath();
        final String version = profile == null
                ? versionCombo.getSelectedItem().toString() : profile.minecraftVersion;

        new SwingWorker<LaunchOutcome, String>() {
            @Override
            protected LaunchOutcome doInBackground() throws Exception {
                MinecraftInstaller installer = new MinecraftInstaller(installRoot,
                        (stage, percent) -> publish("PROGRESS|" + percent + "|" + stage));
                MinecraftInstaller.Result game = installer.install(version);
                ensureSession(message -> publish("STATUS|" + message));

                Path log;
                Path workDir;
                Process process;
                ServerModSync.Result syncResult = null;
                if (profile != null && profile.isNeoForge()) {
                    publish("PROGRESS|20|Installing NeoForge " + profile.loaderVersion);
                    NeoForgeInstaller neo = new NeoForgeInstaller(installRoot,
                            (stage, percent) -> publish("PROGRESS|" + percent + "|" + stage));
                    neo.install(profile.loaderVersion, profile.minecraftVersion);
                    publish("PROGRESS|28|Matching server mods");
                    syncResult = ServerModSync.sync(profile, installRoot, game, session,
                            new ServerModSync.Options(false, settings.memoryMb(), 900, 600,
                                    settings.sessionFile()),
                            message -> publish("STATUS|" + message));
                    if (!syncResult.installer().unresolved().isEmpty()
                            && !confirmLaunchDespiteUnresolved(profile, syncResult)) {
                        return new LaunchOutcome(null, syncResult, List.of(), true);
                    }
                    publish("STATUS|Launching NeoForge " + profile.loaderVersion + "…");
                    NeoForgeLauncher.Command launch = new NeoForgeLauncher(installRoot, profile)
                            .build(session, settings.memoryMb(),
                                    settings.windowWidth(), settings.windowHeight());
                    log = launch.logFile();
                    workDir = launch.gameDir();
                    Files.createDirectories(log.getParent());
                    process = new ProcessBuilder(launch.command())
                            .directory(workDir.toFile())
                            .redirectErrorStream(true)
                            .redirectOutput(ProcessBuilder.Redirect.appendTo(log.toFile()))
                            .start();
                } else if (profile != null && profile.isFabric()) {
                    publish("PROGRESS|20|Installing Fabric " + profile.loaderVersion);
                    FabricInstaller fabric = new FabricInstaller(installRoot,
                            (stage, percent) -> publish("PROGRESS|" + percent + "|" + stage));
                    fabric.install(profile.loaderVersion, profile.minecraftVersion);
                    publish("STATUS|Launching Fabric " + profile.loaderVersion + "…");
                    NeoForgeLauncher.Command launch = new FabricLauncher(installRoot, profile)
                            .build(session, settings.memoryMb(),
                                    settings.windowWidth(), settings.windowHeight());
                    log = launch.logFile();
                    workDir = launch.gameDir();
                    Files.createDirectories(log.getParent());
                    process = new ProcessBuilder(launch.command())
                            .directory(workDir.toFile())
                            .redirectErrorStream(true)
                            .redirectOutput(ProcessBuilder.Redirect.appendTo(log.toFile()))
                            .start();
                } else {
                    publish("STATUS|Launching Minecraft " + version + "…");
                    List<String> command = gameCommand(game, version, profile);
                    log = installRoot.resolve("logs").resolve(profile == null
                            ? "minecraft-latest.log" : profile.id + "-latest.log");
                    workDir = profile == null ? game.gameDir() : profile.gameDir(installRoot);
                    Files.createDirectories(log.getParent());
                    Files.createDirectories(workDir);
                    process = new ProcessBuilder(command)
                            .directory(workDir.toFile())
                            .redirectErrorStream(true)
                            .redirectOutput(ProcessBuilder.Redirect.appendTo(log.toFile()))
                            .start();
                }

                SwingUtilities.invokeLater(() -> {
                    frame.setVisible(false);
                    progressBar.setValue(100);
                });
                int exit = process.waitFor();
                if (profile != null) {
                    profile.touch();
                    new ProfileStore(installRoot).save(profile);
                }
                List<String> missingChannels = detectMissingChannels(log);
                if (!missingChannels.isEmpty() && profile != null && profile.isNeoForge()) {
                    try {
                        ChannelCatalog.mergeMissing(
                                ChannelCatalog.cacheFile(profile, installRoot), missingChannels);
                        publish("STATUS|Saved " + missingChannels.size()
                                + " extra server channel(s) for the next sync.");
                    } catch (Exception mergeError) {
                        publish("STATUS|Could not save extra channels: "
                                + rootMessage(mergeError));
                    }
                }
                publish("STATUS|Minecraft exited (code " + exit + "). Log: " + log);
                return new LaunchOutcome(detectJoinFailure(log), syncResult,
                        missingChannels, false);
            }

            @Override
            protected void process(List<String> chunks) {
                for (String chunk : chunks) {
                    if (chunk.startsWith("PROGRESS|")) {
                        String[] parts = chunk.split("\\|", 3);
                        try {
                            progressBar.setValue(Integer.parseInt(parts[1]));
                        } catch (NumberFormatException ignored) {
                            // Ignore malformed progress; status still updates below.
                        }
                        markActivity("Working", ACCENT);
                        setStatus(parts[2]);
                    } else if (chunk.startsWith("STATUS|")) {
                        setStatus(chunk.substring("STATUS|".length()));
                    }
                }
            }

            @Override
            protected void done() {
                LaunchOutcome outcome = null;
                try {
                    outcome = get();
                } catch (Exception e) {
                    progressBar.setValue(0);
                    setStatus("Could not start Carbon: " + rootMessage(e));
                    JOptionPane.showMessageDialog(frame, rootMessage(e), "Carbon launch failed",
                            JOptionPane.ERROR_MESSAGE);
                } finally {
                    busy.set(false);
                    playButton.setText("PLAY");
                    playButton.setEnabled(true);
                    accountButton.setEnabled(true);
                    markActivity("Ready", DIM);
                    frame.setVisible(true);
                    refreshServers();
                    if (outcome != null && !outcome.aborted()) {
                        if (outcome.failure() != null) {
                            offerNeoForgeProfile(outcome.failure(), profile);
                        }
                        if (!outcome.missingChannels().isEmpty()) {
                            showExtraChannels(outcome.missingChannels());
                        }
                    }
                }
                // The in-game Carbon menu can ask for a different saved server.
                // Consume that request only after the game has fully exited, then
                // reuse the normal install/sync/launch path.
                ServerProfile requested = consumeLaunchRequest(installRoot);
                if (requested != null) {
                    setStatus("Restarting into " + requested.displayName() + "…");
                    SwingUtilities.invokeLater(() -> startProfile(requested));
                }
            }
        }.execute();
    }

    /** Reads and removes a launch request written by the in-game Carbon menu. */
    private static ServerProfile consumeLaunchRequest(Path installRoot) {
        Path file = Path.of(System.getProperty("user.home"), ".carbon", "launch-request.json");
        if (!Files.isRegularFile(file)) return null;
        try {
            JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            Files.deleteIfExists(file);
            String requestedAt = json.has("requestedAt")
                    ? json.get("requestedAt").getAsString() : "";
            if (!requestedAt.isBlank()) {
                try {
                    if (java.time.Instant.parse(requestedAt)
                            .isBefore(java.time.Instant.now().minusSeconds(180))) {
                        return null;
                    }
                } catch (Exception ignored) {
                    // A malformed timestamp should not block a recent request.
                }
            }
            String id = json.has("profileId") ? json.get("profileId").getAsString() : "";
            if (id.isBlank()) return null;
            return new ProfileStore(installRoot).loadAll().stream()
                    .filter(profile -> profile.id.equals(id))
                    .findFirst().orElse(null);
        } catch (Exception ignored) {
            try {
                Files.deleteIfExists(file);
            } catch (IOException ignoredAgain) {
                // Nothing else to do; the normal launcher screen is still usable.
            }
            return null;
        }
    }

    private MicrosoftAuth.Session ensureSession(Consumer<String> status) throws Exception {
        if (session == null || !auth.valid(session)) {
            status.accept("Microsoft sign-in required — device code follows");
            session = auth.login(status);
            auth.save(session, settings.sessionFile());
            SwingUtilities.invokeLater(LauncherApp.this::refreshAccount);
        }
        return session;
    }

    private List<String> gameCommand(MinecraftInstaller.Result game, String version,
                                     ServerProfile profile) {
        Path installRoot = settings.installPath();
        Path gameDir = profile == null ? game.gameDir() : profile.gameDir(installRoot);
        Path modsDir = profile == null ? game.modsDir() : profile.modsDir(installRoot);
        List<String> command = new ArrayList<>();
        command.add(javaBinary());
        command.add("-Xmx" + settings.memoryMb() + "M");
        command.add("-Dcarbon.app.dir=" + System.getProperty("carbon.app.dir", "."));
        command.add("-Dcarbon.installDir=" + installRoot);
        command.add("-Dcarbon.profile.id=" + (profile == null ? "" : profile.id));
        command.add("-Dcarbon.profile.address=" + (profile == null ? "" : profile.address));
        command.add("-cp");
        command.add(carbonClasspath());
        command.add("dev.carbon.launcher.CarbonLauncher");
        command.add("--version");
        command.add(version);
        command.add("--game-jar");
        command.add(game.namedJar().toString());
        command.add("--classpath-file");
        command.add(game.classpathFile().toString());
        command.add("--mods");
        command.add(modsDir.toString());
        command.add("--api-dir");
        command.add(game.apiDir().toString());
        command.add("--bridge-dir");
        command.add(game.bridgeDir().toString());
        command.add("--login");
        command.add("--session-file");
        command.add(settings.sessionFile().toString());
        command.add("--");
        command.add("--username");
        command.add("CarbonPlayer");
        command.add("--version");
        command.add(version);
        command.add("--gameDir");
        command.add(gameDir.toString());
        command.add("--assetsDir");
        command.add(game.assetsDir().toString());
        command.add("--assetIndex");
        command.add(game.assetIndex());
        command.add("--uuid");
        command.add("00000000-0000-0000-0000-000000000000");
        command.add("--accessToken");
        command.add("0");
        command.add("--userType");
        command.add("legacy");
        command.add("--versionType");
        command.add("release");
        if (profile != null && profile.address != null && !profile.address.isBlank()) {
            command.add("--quickPlayMultiplayer");
            command.add(profile.address);
        }
        command.add("--width");
        command.add(String.valueOf(settings.windowWidth()));
        command.add("--height");
        command.add(String.valueOf(settings.windowHeight()));
        return command;
    }

    private static String javaBinary() {
        String home = System.getProperty("carbon.java.home", System.getProperty("java.home", ""));
        String executable = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")
                ? "java.exe" : "java";
        Path binary = Path.of(home, "bin", executable);
        return Files.isRegularFile(binary) ? binary.toAbsolutePath().toString() : executable;
    }

    private static String carbonClasspath() {
        // The wrapped Windows executable passes its absolute install directory
        // through -Dcarbon.app.dir=%EXEDIR%. Build an absolute classpath from it:
        // java.class.path may contain a relative "lib/*" entry that would break
        // once the child JVM starts in Minecraft's run directory.
        String appDir = System.getProperty("carbon.app.dir");
        if (appDir != null && !appDir.isBlank()) {
            Path lib = Path.of(appDir).toAbsolutePath().resolve("lib");
            try (var files = Files.list(lib)) {
                String fromAppDir = files.filter(path -> path.toString().endsWith(".jar"))
                        .map(path -> path.toAbsolutePath().normalize().toString())
                        .sorted()
                        .reduce((a, b) -> a + File.pathSeparator + b)
                        .orElse("");
                if (!fromAppDir.isBlank()) return fromAppDir;
            } catch (IOException ignored) {
                // Fall through to the current JVM classpath.
            }
        }
        return System.getProperty("java.class.path", "");
    }

    private void chooseInstallDir() {
        JFileChooser chooser = new JFileChooser(installDirField.getText());
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (chooser.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) {
            installDirField.setText(chooser.getSelectedFile().getAbsolutePath());
        }
    }

    private void saveSettings() {
        saveSettingsSilently();
        refreshMods();
        refreshServers();
        setStatus("Settings saved.");
    }

    private void saveSettingsSilently() {
        settings.installDir(installDirField.getText().trim());
        settings.memoryMb((Integer) memoryField.getValue());
        settings.windowWidth((Integer) widthField.getValue());
        settings.windowHeight((Integer) heightField.getValue());
        if (versionCombo.getSelectedItem() != null) {
            settings.version(versionCombo.getSelectedItem().toString());
        }
        settings.save();
        if (memoryStatValue != null) memoryStatValue.setText(memoryText());
    }

    private String memoryText() {
        int mb = settings.memoryMb();
        return mb % 1024 == 0 ? (mb / 1024) + " GB" : mb + " MB";
    }

    private Path modsDirectory() {
        return settings.installPath().resolve("mods");
    }

    private ProfileStore profileStore() {
        return new ProfileStore(settings.installPath());
    }

    private void refreshServers() {
        if (serverModel == null) return;
        String selectedId = serverList.getSelectedValue() == null
                ? null : serverList.getSelectedValue().id;
        List<ServerProfile> profiles = profileStore().loadAll();
        serverModel.clear();
        profiles.forEach(serverModel::addElement);
        if (serverCount != null) {
            serverCount.setText(profiles.size() == 1 ? "1 server" : profiles.size() + " servers");
        }
        serverViews.show(serverDeck, profiles.isEmpty() ? "empty" : "list");
        if (profiles.isEmpty()) {
            updateServerSelection();
            return;
        }
        int index = 0;
        if (selectedId != null) {
            for (int i = 0; i < profiles.size(); i++) {
                if (selectedId.equals(profiles.get(i).id)) {
                    index = i;
                    break;
                }
            }
        }
        serverList.setSelectedIndex(index);
        updateServerSelection();
    }

    private void updateServerSelection() {
        ServerProfile profile = serverList == null ? null : serverList.getSelectedValue();
        boolean enabled = profile != null && !busy.get();
        if (serverPlayButton != null) serverPlayButton.setEnabled(enabled);
        if (serverSyncButton != null) serverSyncButton.setEnabled(enabled
                && profile != null && profile.isNeoForge());
        if (serverDetail == null) return;
        if (profile == null) {
            serverDetail.setText(" ");
            return;
        }
        int mods = countJars(profile.modsDir(settings.installPath()));
        String played = profile.lastPlayedAt == null || profile.lastPlayedAt.isBlank()
                ? "never played" : "last played " + profile.lastPlayedAt.substring(0,
                Math.min(10, profile.lastPlayedAt.length()));
        serverDetail.setText(profile.address + "  ·  " + profile.loaderLabel()
                + "  ·  Minecraft " + profile.minecraftVersion + "  ·  " + mods
                + (mods == 1 ? " mod" : " mods") + "  ·  " + played);
    }

    private static int countJars(Path directory) {
        if (!Files.isDirectory(directory)) return 0;
        try (var files = Files.list(directory)) {
            return (int) files.filter(path -> path.getFileName().toString()
                    .toLowerCase(Locale.ROOT).endsWith(".jar")).count();
        } catch (IOException ignored) {
            return 0;
        }
    }

    private void playSelectedServer() {
        ServerProfile profile = serverList.getSelectedValue();
        if (profile == null) {
            setStatus("Add or select a server profile first.");
            return;
        }
        startProfile(profile);
    }

    private void openSelectedMods() {
        ServerProfile profile = serverList.getSelectedValue();
        if (profile == null) {
            setStatus("Select a server profile first.");
            return;
        }
        try {
            Files.createDirectories(profile.modsDir(settings.installPath()));
            openFolder(profile.modsDir(settings.installPath()));
        } catch (IOException e) {
            setStatus("Could not open the profile's mods folder: " + rootMessage(e));
        }
    }

    private void syncSelectedMods() {
        ServerProfile profile = serverList.getSelectedValue();
        if (profile == null) {
            setStatus("Select a server profile first.");
            return;
        }
        if (!profile.isNeoForge()) {
            JOptionPane.showMessageDialog(frame,
                    "Automatic mod sync uses the NeoForge channel handshake.\n"
                            + "This profile uses " + profile.loaderLabel() + ".",
                    "NeoForge only", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (!busy.compareAndSet(false, true)) return;
        saveSettingsSilently();
        playButton.setEnabled(false);
        accountButton.setEnabled(false);
        if (serverPlayButton != null) serverPlayButton.setEnabled(false);
        if (serverSyncButton != null) serverSyncButton.setEnabled(false);
        markActivity("Syncing mods", ACCENT);
        setStatus("Checking Minecraft files…");

        final Path installRoot = settings.installPath();
        new SwingWorker<ServerModSync.Result, String>() {
            @Override
            protected ServerModSync.Result doInBackground() throws Exception {
                MinecraftInstaller installer = new MinecraftInstaller(installRoot,
                        (stage, percent) -> publish("PROGRESS|" + percent + "|" + stage));
                MinecraftInstaller.Result game = installer.install(profile.minecraftVersion);
                ensureSession(message -> publish("STATUS|" + message));
                return ServerModSync.sync(profile, installRoot, game, session,
                        new ServerModSync.Options(true, settings.memoryMb(), 900, 600,
                                settings.sessionFile()),
                        message -> publish("STATUS|" + message));
            }

            @Override
            protected void process(List<String> chunks) {
                for (String chunk : chunks) {
                    if (chunk.startsWith("PROGRESS|")) {
                        String[] parts = chunk.split("\\|", 3);
                        try {
                            progressBar.setValue(Integer.parseInt(parts[1]));
                        } catch (NumberFormatException ignored) {
                            // Status text still updates.
                        }
                        markActivity("Syncing mods", ACCENT);
                        setStatus(parts[2]);
                    } else if (chunk.startsWith("STATUS|")) {
                        setStatus(chunk.substring("STATUS|".length()));
                    }
                }
            }

            @Override
            protected void done() {
                try {
                    ServerModSync.Result result = get();
                    refreshServers();
                    showSyncReport(profile, result);
                } catch (Exception e) {
                    setStatus("Mod sync failed: " + rootMessage(e));
                    JOptionPane.showMessageDialog(frame, rootMessage(e), "Mod sync failed",
                            JOptionPane.ERROR_MESSAGE);
                } finally {
                    busy.set(false);
                    updateServerSelection();
                    playButton.setEnabled(true);
                    accountButton.setEnabled(true);
                    markActivity("Ready", DIM);
                }
            }
        }.execute();
    }

    private boolean confirmLaunchDespiteUnresolved(ServerProfile profile,
                                                   ServerModSync.Result result) {
        return SyncReportDialog.show(frame, profile, result, true);
    }

    private void showSyncReport(ServerProfile profile, ServerModSync.Result result) {
        SyncReportDialog.show(frame, profile, result, false);
    }

    private void showExtraChannels(List<String> channels) {
        Set<String> namespaces = new java.util.TreeSet<>();
        for (String id : channels) {
            int colon = id.indexOf(':');
            if (colon > 0) namespaces.add(id.substring(0, colon));
        }
        String text = "The server reported channels that were still missing from the client:\n\n"
                + String.join(", ", namespaces)
                + "\n\nCarbon saved these channels. Press \"Sync mods\" to try installing "
                + "the matching mods before playing again.";
        JOptionPane.showMessageDialog(frame, reportPane(text), "Extra server channels",
                JOptionPane.WARNING_MESSAGE);
    }

    private static JScrollPane reportPane(String text) {
        JTextArea area = new JTextArea(text);
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setBackground(CARD);
        area.setForeground(TEXT);
        area.setFont(new Font(UI_FONT, Font.PLAIN, 12));
        area.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        JScrollPane pane = new JScrollPane(area);
        pane.setPreferredSize(new Dimension(620, 360));
        pane.setBorder(BorderFactory.createLineBorder(STROKE));
        return pane;
    }

    private void removeSelectedServer() {
        ServerProfile profile = serverList.getSelectedValue();
        if (profile == null) {
            setStatus("Select a server profile first.");
            return;
        }
        int choice = JOptionPane.showConfirmDialog(frame,
                "Remove \"" + profile.displayName() + "\"?\n\n"
                        + "This deletes its mods, configs and world saves in\n"
                        + profile.profileDir(settings.installPath()) + ".",
                "Remove server profile", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (choice != JOptionPane.YES_OPTION) return;
        try {
            profileStore().delete(profile);
            refreshServers();
            setStatus("Removed server profile " + profile.displayName() + ".");
        } catch (IOException e) {
            setStatus("Could not remove profile: " + rootMessage(e));
        }
    }

    private void selectServer(String id) {
        if (id == null || serverModel == null) return;
        for (int i = 0; i < serverModel.size(); i++) {
            if (id.equals(serverModel.get(i).id)) {
                serverList.setSelectedIndex(i);
                return;
            }
        }
    }

    private void addServerDialog() {
        JoinFailure detected = detectJoinFailure(settings.installPath()
                .resolve("logs").resolve("minecraft-latest.log"));

        JTextField nameField = new JTextField(detected != null ? "" : "", 24);
        JTextField addressField = new JTextField(detected == null ? "" : detected.address(), 24);
        JComboBox<String> loaderField = new JComboBox<>(new String[]{"NeoForge", "Fabric", "Vanilla"});
        JTextField loaderVersionField = new JTextField(
                detected == null ? "21.1.268" : detected.neoForgeVersion(), 14);
        JComboBox<String> minecraftField = new JComboBox<>(
                VersionRegistry.all().keySet().toArray(String[]::new));
        minecraftField.setSelectedItem(VersionRegistry.all().containsKey(settings.version())
                ? settings.version() : VersionRegistry.defaultVersion());
        loaderField.setSelectedItem(detected == null ? "NeoForge" : "NeoForge");

        JPanel form = new JPanel();
        form.setOpaque(false);
        form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));
        form.setBorder(BorderFactory.createEmptyBorder(6, 4, 4, 4));
        form.add(dialogLabel("PROFILE NAME (OPTIONAL)"));
        form.add(nameField);
        form.add(strut(10));
        form.add(dialogLabel("SERVER ADDRESS"));
        form.add(addressField);
        form.add(strut(10));
        form.add(dialogLabel("MOD LOADER"));
        form.add(loaderField);
        form.add(strut(10));
        form.add(dialogLabel("LOADER VERSION"));
        form.add(loaderVersionField);
        form.add(strut(10));
        form.add(dialogLabel("MINECRAFT VERSION"));
        form.add(minecraftField);
        if (detected != null) {
            form.add(strut(12));
            JLabel hint = new JLabel("<html>Detected from the last join attempt: this server asked for"
                    + " NeoForge " + detected.neoForgeVersion() + ".</html>");
            hint.setFont(font(Font.PLAIN, 11f));
            hint.setForeground(ACCENT);
            form.add(hint);
        }

        Runnable syncLoader = () -> {
            boolean neo = "NeoForge".equals(loaderField.getSelectedItem());
            boolean fabric = "Fabric".equals(loaderField.getSelectedItem());
            loaderVersionField.setEnabled(neo || fabric);
            if (neo && (loaderVersionField.getText().isBlank()
                    || FabricInstaller.DEFAULT_LOADER.equals(loaderVersionField.getText().trim()))) {
                loaderVersionField.setText("21.1.268");
            }
            if (fabric && (loaderVersionField.getText().isBlank()
                    || "21.1.268".equals(loaderVersionField.getText().trim()))) {
                loaderVersionField.setText(FabricInstaller.DEFAULT_LOADER);
            }
        };
        loaderField.addActionListener(event -> syncLoader.run());
        syncLoader.run();

        int result = JOptionPane.showConfirmDialog(frame, form, "Add server profile",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (result != JOptionPane.OK_OPTION) return;
        String address = addressField.getText().trim();
        if (address.isBlank()) {
            JOptionPane.showMessageDialog(frame, "Enter the server address, for example play.example.net.",
                    "Address required", JOptionPane.WARNING_MESSAGE);
            return;
        }
        String loader = switch ((String) loaderField.getSelectedItem()) {
            case "Fabric" -> "fabric";
            case "Vanilla" -> "vanilla";
            default -> "neoforge";
        };
        String loaderVersion = loaderVersionField.getText().trim();
        if (!"vanilla".equals(loader) && loaderVersion.isBlank()) {
            JOptionPane.showMessageDialog(frame, "Enter the " + loaderField.getSelectedItem()
                            + " version the server uses.",
                    "Loader version required", JOptionPane.WARNING_MESSAGE);
            return;
        }
        try {
            Optional<ServerProfile> existing = profileStore().findByAddress(address);
            if (existing.isPresent()) {
                refreshServers();
                selectServer(existing.get().id);
                setStatus("A profile for " + address + " already exists.");
                return;
            }
            String minecraft = String.valueOf(minecraftField.getSelectedItem());
            ServerProfile profile = profileStore().create(address, nameField.getText(),
                    loader, loaderVersion, minecraft);
            refreshServers();
            selectServer(profile.id);
            setStatus("Created profile for " + profile.address + ". Press Play to install "
                    + profile.loaderLabel() + ".");
        } catch (Exception e) {
            JOptionPane.showMessageDialog(frame, rootMessage(e), "Could not create profile",
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    private JLabel dialogLabel(String text) {
        JLabel label = new JLabel(text);
        label.setFont(font(Font.BOLD, 9.5f));
        label.setForeground(DIM);
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        label.setBorder(BorderFactory.createEmptyBorder(0, 0, 4, 0));
        return label;
    }

    private void importPackForSelected() {
        ServerProfile profile = serverList.getSelectedValue();
        if (profile == null) {
            setStatus("Select a server profile first.");
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Import modpack into " + profile.displayName());
        chooser.setFileFilter(new FileNameExtensionFilter(
                "Modpacks (.mrpack, .zip, .jar)", "mrpack", "zip", "jar"));
        if (chooser.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        Path file = chooser.getSelectedFile().toPath();
        if (!busy.compareAndSet(false, true)) return;
        serverPlayButton.setEnabled(false);
        markActivity("Importing pack", ACCENT);
        setStatus("Reading " + file.getFileName() + "…");
        Path root = settings.installPath();
        new SwingWorker<String, String>() {
            @Override
            protected String doInBackground() throws Exception {
                ModpackImporter.Result result = ModpackImporter.importPack(
                        file, profile.gameDir(root), profile.modsDir(root),
                        message -> publish("STATUS|" + message));
                profile.packName = file.getFileName().toString();
                profile.packSource = file.toAbsolutePath().toString();
                profileStore().save(profile);
                return result.note();
            }

            @Override
            protected void process(List<String> chunks) {
                chunks.forEach(chunk -> setStatus(chunk.substring("STATUS|".length())));
            }

            @Override
            protected void done() {
                try {
                    String note = get();
                    setStatus(note);
                    refreshServers();
                    JOptionPane.showMessageDialog(frame, note, "Modpack imported",
                            JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception e) {
                    setStatus("Pack import failed: " + rootMessage(e));
                    JOptionPane.showMessageDialog(frame, rootMessage(e), "Pack import failed",
                            JOptionPane.ERROR_MESSAGE);
                } finally {
                    busy.set(false);
                    updateServerSelection();
                    markActivity("Ready", DIM);
                }
            }
        }.execute();
    }

    private record JoinFailure(String address, String neoForgeVersion) {}

    private record LaunchOutcome(JoinFailure failure, ServerModSync.Result sync,
                                 List<String> missingChannels, boolean aborted) {}

    private static JoinFailure detectJoinFailure(Path log) {
        if (log == null || !Files.isRegularFile(log)) return null;
        Pattern connecting = Pattern.compile("Connecting to ([^,\\s]+), (\\d+)");
        Pattern requires = Pattern.compile(
                "(?:Incompatible client!\\s*)?Please use NeoForge\\s+([0-9][0-9A-Za-z.\\-]*)");
        String address = null;
        JoinFailure failure = null;
        try {
            for (String line : Files.readAllLines(log, StandardCharsets.UTF_8)) {
                Matcher connection = connecting.matcher(line);
                if (connection.find()) {
                    String port = connection.group(2);
                    address = connection.group(1) + ("25565".equals(port) ? "" : ":" + port);
                }
                Matcher requirement = requires.matcher(line);
                if (requirement.find()) {
                    String version = requirement.group(1).replaceAll("[^0-9A-Za-z.\\-].*$", "");
                    failure = new JoinFailure(address == null ? "" : address, version);
                }
            }
        } catch (Exception ignored) {
            return failure;
        }
        return failure;
    }

    private static List<String> detectMissingChannels(Path log) {
        if (log == null || !Files.isRegularFile(log)) return List.of();
        Pattern failed = Pattern.compile("Channel \\[([^\\]]+)] failed to connect");
        List<String> channels = new ArrayList<>();
        try {
            for (String line : Files.readAllLines(log, StandardCharsets.UTF_8)) {
                if (!line.contains("failed to connect")) continue;
                Matcher matcher = failed.matcher(line);
                if (!matcher.find()) continue;
                String id = matcher.group(1);
                if (id.contains(":") && !channels.contains(id)) channels.add(id);
            }
        } catch (Exception ignored) {
            return channels;
        }
        return channels;
    }

    private void offerNeoForgeProfile(JoinFailure failure, ServerProfile launched) {
        if (failure == null || failure.address() == null || failure.address().isBlank()) return;
        if (launched != null && launched.isNeoForge()
                && failure.neoForgeVersion().equals(launched.loaderVersion)) return;

        String message = "The server " + failure.address() + " requires NeoForge "
                + failure.neoForgeVersion() + ".\n\n"
                + (launched != null && !launched.isNeoForge()
                ? "Carbon can keep the current profile and add a separate NeoForge profile for this server."
                : "Create or update a server profile so Carbon installs that loader?");
        int choice = JOptionPane.showConfirmDialog(frame, message, "NeoForge required",
                JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (choice != JOptionPane.YES_OPTION) return;
        try {
            ProfileStore store = profileStore();
            Optional<ServerProfile> existing = store.findByAddress(failure.address());
            ServerProfile profile;
            if (existing.isPresent() && existing.get().isNeoForge()) {
                profile = existing.get();
            } else if (launched != null && launched.isNeoForge()) {
                profile = launched;
            } else if (existing.isPresent()) {
                profile = null;
            } else {
                profile = null;
            }
            if (profile == null) {
                String mc = launched == null ? settings.version()
                        : launched.minecraftVersion;
                profile = store.create(failure.address(), "", "neoforge",
                        failure.neoForgeVersion(), mc);
            } else {
                profile.loader = "neoforge";
                profile.loaderVersion = failure.neoForgeVersion();
                store.save(profile);
            }
            refreshServers();
            selectServer(profile.id);
            setStatus("NeoForge profile ready for " + profile.address
                    + ". Press Play to install NeoForge " + failure.neoForgeVersion() + ".");
        } catch (Exception e) {
            setStatus("Could not create NeoForge profile: " + rootMessage(e));
        }
    }

    private void refreshMods() {
        modsModel.clear();
        Path directory = modsDirectory();
        if (!Files.isDirectory(directory)) {
            updateModsState();
            return;
        }
        final FabricModAdapter fabric = new FabricModAdapter();
        final NeoForgeModAdapter neoforge = new NeoForgeModAdapter();
        List<Path> jars;
        try (var files = Files.list(directory)) {
            jars = files.filter(path -> {
                String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
                return name.endsWith(".jar") || name.endsWith(".jar.disabled");
            }).sorted(Comparator.comparing(path -> path.getFileName().toString())).toList();
        } catch (IOException e) {
            setStatus("Could not read mods folder: " + e.getMessage());
            updateModsState();
            return;
        }

        for (Path path : jars) {
            String fileName = path.getFileName().toString();
            boolean enabled = fileName.endsWith(".jar");
            Path descriptorSource = enabled ? path
                    : path.resolveSibling(fileName.substring(0, fileName.length() - ".disabled".length()));
            String name = descriptorSource.getFileName().toString();
            String loader = "unknown";
            String version = "";
            Optional<ModuleMetadata> metadata = Optional.empty();
            try {
                metadata = fabric.supports(descriptorSource)
                        ? fabric.readMetadata(descriptorSource)
                        : neoforge.supports(descriptorSource)
                        ? neoforge.readMetadata(descriptorSource)
                        : Optional.empty();
            } catch (Exception ignored) {
                // A jar that cannot be parsed is still shown so it can be removed.
            }
            if (metadata.isPresent()) {
                ModuleMetadata value = metadata.get();
                name = value.name();
                loader = value.sourceLoader().name();
                version = value.version();
            }
            String detail = loader + (version.isBlank() ? "" : "  " + version)
                    + (enabled ? "" : "  (disabled)");
            modsModel.addElement(new ModEntry(path, name, detail, enabled));
        }
        updateModsState();
    }

    private void updateModsState() {
        int count = modsModel == null ? 0 : modsModel.getSize();
        if (modsCount != null) modsCount.setText(count == 1 ? "1 mod" : count + " mods");
        if (modsViews != null) modsViews.show(modsDeck, count == 0 ? "empty" : "list");
    }

    private ModEntry selectedMod() {
        return modsList.getSelectedValue();
    }

    private void toggleMod() {
        ModEntry entry = selectedMod();
        if (entry == null) return;
        String fileName = entry.path().getFileName().toString();
        String targetName = entry.enabled() ? fileName + ".disabled"
                : fileName.substring(0, fileName.length() - ".disabled".length());
        Path target = entry.path().resolveSibling(targetName);
        try {
            Files.move(entry.path(), target, StandardCopyOption.REPLACE_EXISTING);
            refreshMods();
        } catch (IOException e) {
            JOptionPane.showMessageDialog(frame, e.getMessage(), "Could not toggle mod",
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    private void removeMod() {
        ModEntry entry = selectedMod();
        if (entry == null) return;
        int answer = JOptionPane.showConfirmDialog(frame,
                "Delete " + entry.path().getFileName() + "?", "Remove mod",
                JOptionPane.YES_NO_OPTION);
        if (answer != JOptionPane.YES_OPTION) return;
        try {
            Files.delete(entry.path());
            refreshMods();
        } catch (IOException e) {
            JOptionPane.showMessageDialog(frame, e.getMessage(), "Could not remove mod",
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    private void addMod() {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileFilter(new FileNameExtensionFilter("Minecraft mod JAR", "jar"));
        if (chooser.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        Path directory = modsDirectory();
        try {
            Files.createDirectories(directory);
            Path target = directory.resolve(chooser.getSelectedFile().getName());
            Files.copy(chooser.getSelectedFile().toPath(), target, StandardCopyOption.REPLACE_EXISTING);
            refreshMods();
        } catch (IOException e) {
            JOptionPane.showMessageDialog(frame, e.getMessage(), "Could not add mod",
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    private static void openFolder(Path directory) {
        try {
            Files.createDirectories(directory);
            if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(directory.toFile());
            else new ProcessBuilder("xdg-open", directory.toString()).start();
        } catch (Exception e) {
            // Opening a folder is a convenience; the path is visible in Settings.
        }
    }

    private static String rootMessage(Throwable throwable) {
        Throwable root = throwable;
        while (root.getCause() != null) root = root.getCause();
        String message = root.getMessage();
        return message == null || message.isBlank() ? root.getClass().getSimpleName() : message;
    }

    private static JScrollPane scroll(JComponent view) {
        JScrollPane pane = new JScrollPane(view);
        pane.setBorder(null);
        pane.setOpaque(false);
        pane.getViewport().setOpaque(false);
        pane.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        pane.getVerticalScrollBar().setUnitIncrement(18);
        return pane;
    }

    private static String escapeHtml(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static List<Image> windowIcons() {
        List<Image> icons = new ArrayList<>();
        for (int size : new int[]{32, 64, 128, 256}) {
            icons.add(icon(size));
        }
        return icons;
    }

    private static Image icon(int size) {
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = image.createGraphics();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        float arc = size * 0.28f;
        g2.setPaint(new GradientPaint(0, 0, ACCENT_HOVER, size, size, ACCENT_PRESS));
        g2.fill(new RoundRectangle2D.Float(0, 0, size, size, arc, arc));
        g2.setColor(ON_ACCENT);
        g2.setFont(new Font(UI_FONT, Font.BOLD, Math.round(size * 0.54f)));
        FontMetrics metrics = g2.getFontMetrics();
        String letter = "C";
        int x = (size - metrics.stringWidth(letter)) / 2;
        int y = (size - metrics.getHeight()) / 2 + metrics.getAscent();
        g2.drawString(letter, x, y);
        g2.dispose();
        return image;
    }

    private record ModEntry(Path path, String name, String detail, boolean enabled) {}
    private enum Glyph {
        SERVERS, PLAY, MODS, SETTINGS;

        void paint(Graphics2D g2, float size) {
            switch (this) {
                case SERVERS -> {
                    float left = size * 0.18f;
                    float right = size * 0.82f;
                    float height = size * 0.16f;
                    float gap = size * 0.08f;
                    float arc = size * 0.07f;
                    g2.setStroke(new BasicStroke(Math.max(1.4f, size * 0.07f),
                            BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    for (int i = 0; i < 3; i++) {
                        float y = size * 0.18f + i * (height + gap);
                        g2.draw(new RoundRectangle2D.Float(left, y, right - left, height, arc, arc));
                        g2.fill(new Ellipse2D.Float(left + size * 0.06f,
                                y + height / 2f - size * 0.025f,
                                size * 0.05f, size * 0.05f));
                    }
                }
                case PLAY -> {
                    Path2D.Float triangle = new Path2D.Float();
                    triangle.moveTo(size * 0.32f, size * 0.20f);
                    triangle.lineTo(size * 0.82f, size * 0.50f);
                    triangle.lineTo(size * 0.32f, size * 0.80f);
                    triangle.closePath();
                    g2.fill(triangle);
                    g2.setStroke(new BasicStroke(size * 0.08f, BasicStroke.CAP_ROUND,
                            BasicStroke.JOIN_ROUND));
                    g2.draw(triangle);
                }
                case MODS -> {
                    float unit = size * 0.30f;
                    float gap = size * 0.08f;
                    float start = (size - (unit * 2 + gap)) / 2f;
                    float arc = size * 0.10f;
                    g2.fill(new RoundRectangle2D.Float(start, start, unit, unit, arc, arc));
                    g2.fill(new RoundRectangle2D.Float(start + unit + gap, start, unit, unit, arc, arc));
                    g2.fill(new RoundRectangle2D.Float(start, start + unit + gap, unit, unit, arc, arc));
                    g2.fill(new RoundRectangle2D.Float(start + unit + gap, start + unit + gap,
                            unit, unit, arc, arc));
                }
                case SETTINGS -> {
                    float left = size * 0.14f;
                    float right = size * 0.86f;
                    float knobRadius = size * 0.10f;
                    float[] heights = {0.28f, 0.50f, 0.72f};
                    float[] knobs = {0.64f, 0.36f, 0.58f};
                    g2.setStroke(new BasicStroke(Math.max(1.4f, size * 0.09f),
                            BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    for (int i = 0; i < heights.length; i++) {
                        float y = size * heights[i];
                        g2.draw(new java.awt.geom.Line2D.Float(left, y, right, y));
                        float x = left + (right - left) * knobs[i];
                        g2.fill(new Ellipse2D.Float(x - knobRadius, y - knobRadius,
                                knobRadius * 2, knobRadius * 2));
                    }
                }
            }
        }
    }

    private static final class Card extends JPanel {
        private final int arc;

        Card(LayoutManager layout, int arc) {
            super(layout);
            this.arc = arc;
            setOpaque(false);
            setBackground(CARD);
        }

        Card(LayoutManager layout) {
            this(layout, 14);
        }

        Card(int arc) {
            this(new BorderLayout(), arc);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(getBackground());
            g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), arc, arc));
            g2.setColor(STROKE);
            g2.setStroke(new BasicStroke(1f));
            g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1f, getHeight() - 1f, arc, arc));
            g2.dispose();
            super.paintComponent(g);
        }
    }

    private static final class LauncherButton extends JButton {
        private final boolean primary;

        LauncherButton(String text, boolean primary) {
            super(text);
            this.primary = primary;
            setFont(font(Font.BOLD, 12.5f));
            setFocusPainted(false);
            setBorderPainted(false);
            setContentAreaFilled(false);
            setOpaque(false);
            setRolloverEnabled(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setBorder(BorderFactory.createEmptyBorder(9, 16, 9, 16));
            setForeground(primary ? ON_ACCENT : TEXT);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int width = getWidth();
            int height = getHeight();
            float arc = 8f;
            if (primary) {
                Color fill = !isEnabled() ? new Color(0x2F3A2C)
                        : getModel().isPressed() ? ACCENT_PRESS
                        : getModel().isRollover() ? ACCENT_HOVER : ACCENT;
                g2.setColor(fill);
                g2.fill(new RoundRectangle2D.Float(0, 0, width, height, arc, arc));
                setForegroundQuietly(isEnabled() ? ON_ACCENT : new Color(0x7D8B78));
            } else {
                Color fill = !isEnabled() ? new Color(0x242529)
                        : getModel().isPressed() ? new Color(0x33353A)
                        : getModel().isRollover() ? new Color(0x303237) : CARD_RAISED;
                g2.setColor(fill);
                g2.fill(new RoundRectangle2D.Float(0, 0, width, height, arc, arc));
                g2.setColor(getModel().isRollover() && isEnabled()
                        ? new Color(0x4A4C52) : STROKE);
                g2.setStroke(new BasicStroke(1f));
                g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, width - 1f, height - 1f, arc, arc));
                setForegroundQuietly(isEnabled() ? TEXT : DIM);
            }
            g2.dispose();
            super.paintComponent(g);
        }

        private void setForegroundQuietly(Color color) {
            if (!color.equals(getForeground())) setForeground(color);
        }
    }

    private final class NavButton extends JButton {
        private final String card;
        private final Glyph glyph;
        private boolean selected;

        NavButton(String label, String card, Glyph glyph) {
            super(label);
            this.card = card;
            this.glyph = glyph;
            setHorizontalAlignment(SwingConstants.LEFT);
            setFont(font(Font.BOLD, 12.5f));
            setFocusPainted(false);
            setBorderPainted(false);
            setContentAreaFilled(false);
            setOpaque(false);
            setRolloverEnabled(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setBorder(BorderFactory.createEmptyBorder(0, 34, 0, 16));
            int textWidth = getFontMetrics(getFont()).stringWidth(label);
            setPreferredSize(new Dimension(textWidth + 52, 68));
            setMaximumSize(new Dimension(textWidth + 52, 68));
            setAlignmentY(Component.CENTER_ALIGNMENT);
            addActionListener(event -> showCard(card));
            navButtons.add(this);
        }

        void setNavSelected(boolean selected) {
            this.selected = selected;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int width = getWidth();
            int height = getHeight();
            boolean hover = getModel().isRollover();
            if (hover && !selected) {
                g2.setColor(new Color(255, 255, 255, 10));
                g2.fillRect(6, 12, width - 12, height - 24);
            }
            if (selected) {
                g2.setColor(ACCENT);
                g2.fill(new RoundRectangle2D.Float(8, height - 3f, width - 16, 3, 3, 3));
            }
            Color foreground = selected ? TEXT : hover ? TEXT : MUTED;
            g2.setColor(foreground);
            g2.translate(15, (height - 15) / 2f);
            glyph.paint(g2, 15);
            g2.dispose();
            if (!foreground.equals(getForeground())) setForeground(foreground);
            super.paintComponent(g);
        }
    }

    private static final class ProgressStrip extends JProgressBar {
        ProgressStrip() {
            super(0, 100);
            setOpaque(false);
            setBorderPainted(false);
            setStringPainted(false);
            setPreferredSize(new Dimension(0, 6));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int width = getWidth();
            int height = getHeight();
            g2.setColor(new Color(0x2C2D31));
            g2.fill(new RoundRectangle2D.Float(0, 0, width, height, height, height));
            int value = getValue();
            if (value > 0) {
                int filled = Math.max(height, Math.round(width * (value / 100f)));
                g2.setPaint(new GradientPaint(0, 0, ACCENT, width, 0, ACCENT_HOVER));
                g2.fill(new RoundRectangle2D.Float(0, 0, filled, height, height, height));
            }
            g2.dispose();
        }
    }

    private static final class ModRow extends JPanel implements ListCellRenderer<ModEntry> {
        private final JLabel name = new JLabel();
        private final JLabel detail = new JLabel();
        private final TagLabel badge = new TagLabel();
        private boolean selected;
        private boolean enabled = true;

        ModRow() {
            super(new BorderLayout(12, 0));
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(9, 74, 9, 18));

            JPanel text = new JPanel();
            text.setOpaque(false);
            text.setLayout(new StackLayout(0));
            name.setFont(font(Font.BOLD, 13f));
            name.setForeground(TEXT);
            name.setAlignmentX(Component.LEFT_ALIGNMENT);
            detail.setFont(font(Font.PLAIN, 11f));
            detail.setForeground(MUTED);
            detail.setAlignmentX(Component.LEFT_ALIGNMENT);
            text.add(name);
            text.add(strut(3));
            text.add(detail);
            add(text, BorderLayout.CENTER);

            badge.setAlignmentX(Component.RIGHT_ALIGNMENT);
            add(badge, BorderLayout.EAST);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends ModEntry> list, ModEntry entry,
                                                      int index, boolean isSelected, boolean cellHasFocus) {
            enabled = entry.enabled();
            name.setText(entry.name());
            name.setForeground(enabled ? TEXT : DIM);
            detail.setText(entry.detail());
            badge.setText(enabled ? "ENABLED" : "DISABLED");
            if (enabled) {
                badge.setTint(ACCENT_TINT, ACCENT);
            } else {
                badge.setTint(new Color(255, 255, 255, 16), DIM);
            }
            selected = isSelected;
            return this;
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int width = getWidth();
            int height = getHeight();
            if (selected) {
                g2.setColor(ACCENT_TINT);
                g2.fill(new RoundRectangle2D.Float(6, 3, width - 12, height - 6, 12, 12));
                g2.setColor(ACCENT);
                g2.fill(new RoundRectangle2D.Float(6, (height - 22) / 2f, 3, 22, 3, 3));
            } else {
                g2.setColor(STROKE_SOFT);
                g2.drawLine(20, height - 1, width - 20, height - 1);
            }

            int size = 42;
            int x = 18;
            int y = (height - size) / 2;
            g2.setColor(enabled ? new Color(0x2E4B28) : new Color(0x32343A));
            g2.fill(new RoundRectangle2D.Float(x, y, size, size, 10, 10));
            g2.setColor(enabled ? ACCENT : DIM);
            g2.setStroke(new BasicStroke(1.3f));
            g2.draw(new RoundRectangle2D.Float(x + size * 0.30f, y + size * 0.40f,
                    size * 0.40f, size * 0.34f, 3, 3));
            g2.fillRect((int) (x + size * 0.33f), (int) (y + size * 0.28f),
                    (int) (size * 0.34f), (int) (size * 0.09f));
            g2.drawLine((int) (x + size * 0.40f), (int) (y + size * 0.56f),
                    (int) (x + size * 0.60f), (int) (y + size * 0.56f));
            g2.dispose();
            super.paintComponent(g);
        }
    }

    private final class ServerRow extends JPanel implements ListCellRenderer<ServerProfile> {
        private final JLabel name = new JLabel();
        private final JLabel detail = new JLabel();
        private final TagLabel badge = new TagLabel();
        private final JLabel meta = new JLabel();
        private ServerProfile profile;
        private boolean selected;

        ServerRow() {
            super(new BorderLayout(12, 0));
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(10, 78, 10, 18));

            JPanel text = new JPanel();
            text.setOpaque(false);
            text.setLayout(new StackLayout(0));
            name.setFont(font(Font.BOLD, 14f));
            name.setForeground(TEXT);
            name.setAlignmentX(Component.LEFT_ALIGNMENT);
            detail.setFont(font(Font.PLAIN, 11.5f));
            detail.setForeground(MUTED);
            detail.setAlignmentX(Component.LEFT_ALIGNMENT);
            text.add(name);
            text.add(strut(4));
            text.add(detail);
            add(text, BorderLayout.CENTER);

            JPanel right = new JPanel();
            right.setOpaque(false);
            right.setLayout(new StackLayout(3));
            badge.setAlignmentX(Component.RIGHT_ALIGNMENT);
            meta.setFont(font(Font.PLAIN, 10.5f));
            meta.setForeground(DIM);
            meta.setHorizontalAlignment(SwingConstants.RIGHT);
            meta.setAlignmentX(Component.RIGHT_ALIGNMENT);
            right.add(badge);
            right.add(meta);
            add(right, BorderLayout.EAST);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends ServerProfile> list,
                                                      ServerProfile value, int index,
                                                      boolean isSelected, boolean cellHasFocus) {
            profile = value;
            name.setText(value.displayName());
            String played = value.lastPlayedAt == null || value.lastPlayedAt.isBlank()
                    ? "never played" : "played " + value.lastPlayedAt.substring(0,
                    Math.min(10, value.lastPlayedAt.length()));
            detail.setText(value.address + "   ·   " + played);
            badge.setText(value.loader == null ? "VANILLA" : value.loader.toUpperCase(Locale.ROOT));
            if (value.isNeoForge()) {
                badge.setTint(ACCENT_TINT, ACCENT);
            } else if (value.isFabric()) {
                badge.setTint(new Color(216, 163, 60, 42), GOLD);
            } else {
                badge.setTint(new Color(255, 255, 255, 18), MUTED);
            }
            int mods = countJars(value.modsDir(settings.installPath()));
            meta.setText("MC " + value.minecraftVersion + "  ·  " + mods
                    + (mods == 1 ? " mod" : " mods"));
            selected = isSelected;
            return this;
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int width = getWidth();
            int height = getHeight();
            if (selected) {
                g2.setColor(ACCENT_TINT);
                g2.fill(new RoundRectangle2D.Float(6, 3, width - 12, height - 6, 12, 12));
                g2.setColor(ACCENT);
                g2.fill(new RoundRectangle2D.Float(6, (height - 24) / 2f, 3, 24, 3, 3));
            } else {
                g2.setColor(STROKE_SOFT);
                g2.drawLine(20, height - 1, width - 20, height - 1);
            }

            int size = 48;
            int x = 18;
            int y = (height - size) / 2;
            Color top = ACCENT_HOVER;
            Color bottom = ACCENT_PRESS;
            if (profile != null && profile.isFabric()) {
                top = new Color(0xE0B25C);
                bottom = new Color(0xB07F28);
            } else if (profile != null && !profile.isNeoForge()) {
                top = new Color(0x50535A);
                bottom = new Color(0x35373C);
            }
            g2.setPaint(new GradientPaint(x, y, top, x + size, y + size, bottom));
            g2.fill(new RoundRectangle2D.Float(x, y, size, size, 12, 12));
            g2.setColor(new Color(255, 255, 255, 30));
            g2.draw(new RoundRectangle2D.Float(x + 0.5f, y + 0.5f, size - 1f, size - 1f, 12, 12));
            g2.setColor(Color.WHITE);
            g2.setFont(display(20f));
            String letter = profile == null || profile.displayName().isBlank()
                    ? "?" : profile.displayName().substring(0, 1).toUpperCase(Locale.ROOT);
            FontMetrics metrics = g2.getFontMetrics();
            g2.drawString(letter, x + (size - metrics.stringWidth(letter)) / 2f,
                    y + (size - metrics.getHeight()) / 2f + metrics.getAscent());
            g2.dispose();
            super.paintComponent(g);
        }
    }

    private static final class TagLabel extends JLabel {
        private Color tint = ACCENT_TINT;
        private Color textColor = ACCENT;

        TagLabel() {
            setOpaque(false);
            setFont(font(Font.BOLD, 9f));
            setBorder(BorderFactory.createEmptyBorder(3, 9, 3, 9));
            setHorizontalAlignment(SwingConstants.CENTER);
            setForeground(textColor);
        }

        void setTint(Color tint, Color textColor) {
            this.tint = tint;
            this.textColor = textColor;
            setForeground(textColor);
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(tint);
            g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 9, 9));
            g2.dispose();
            super.paintComponent(g);
        }
    }

    /** Vertical stack that always stretches children to the full available width. */
    private static final class Stack extends JPanel {
        Stack(int gap) {
            setOpaque(false);
            setLayout(new StackLayout(gap));
        }
    }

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
        public Dimension preferredLayoutSize(Container parent) {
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
        public Dimension minimumLayoutSize(Container parent) {
            return preferredLayoutSize(parent);
        }

        @Override
        public void layoutContainer(Container parent) {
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
        public int getScrollableUnitIncrement(java.awt.Rectangle visibleRect, int orientation, int direction) {
            return 18;
        }

        @Override
        public int getScrollableBlockIncrement(java.awt.Rectangle visibleRect, int orientation, int direction) {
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

    private static final class Monogram extends JComponent {
        private final int size;

        Monogram(int size) {
            this.size = size;
            setPreferredSize(new Dimension(size, size));
            setMinimumSize(new Dimension(size, size));
            setMaximumSize(new Dimension(size, size));
            setAlignmentY(Component.CENTER_ALIGNMENT);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setPaint(new GradientPaint(0, 0, ACCENT_HOVER, size, size, ACCENT_PRESS));
            g2.fill(new RoundRectangle2D.Float(0, 0, size, size, size * 0.28f, size * 0.28f));
            g2.setColor(ON_ACCENT);
            g2.setFont(new Font(UI_FONT, Font.BOLD, Math.round(size * 0.54f)));
            FontMetrics metrics = g2.getFontMetrics();
            String letter = "C";
            int x = (size - metrics.stringWidth(letter)) / 2;
            int y = (size - metrics.getHeight()) / 2 + metrics.getAscent();
            g2.drawString(letter, x, y);
            g2.dispose();
        }
    }

    private static final class Avatar extends JComponent {
        private String initial = "?";

        Avatar() {
            setPreferredSize(new Dimension(34, 34));
            setMinimumSize(new Dimension(34, 34));
            setMaximumSize(new Dimension(34, 34));
        }

        void setInitial(String value) {
            initial = value == null || value.isBlank()
                    ? "?" : value.substring(0, 1).toUpperCase(Locale.ROOT);
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int size = Math.min(getWidth(), getHeight());
            g2.setColor(FIELD);
            g2.fill(new Ellipse2D.Float(0, 0, size, size));
            g2.setColor(STROKE);
            g2.setStroke(new BasicStroke(1f));
            g2.draw(new Ellipse2D.Float(0.5f, 0.5f, size - 1f, size - 1f));
            g2.setColor(ACCENT);
            g2.setFont(font(Font.BOLD, 12.5f));
            FontMetrics metrics = g2.getFontMetrics();
            int x = (size - metrics.stringWidth(initial)) / 2;
            int y = (size - metrics.getHeight()) / 2 + metrics.getAscent();
            g2.drawString(initial, x, y);
            g2.dispose();
        }
    }

    private static final class Dot extends JComponent {
        private Color color;

        Dot(int size, Color color) {
            this.color = color;
            setPreferredSize(new Dimension(size, size));
            setMinimumSize(new Dimension(size, size));
            setMaximumSize(new Dimension(size, size));
        }

        void setColor(Color color) {
            this.color = color;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(color);
            g2.fill(new Ellipse2D.Float(0, 0, getWidth(), getHeight()));
            g2.dispose();
        }
    }

    private static final class PillLabel extends JLabel {
        PillLabel() {
            setOpaque(false);
            setFont(font(Font.BOLD, 10.5f));
            setForeground(MUTED);
            setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(new Color(0x2B2C31));
            int height = getHeight();
            g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), height, height, height));
            g2.dispose();
            super.paintComponent(g);
        }
    }

    private static final class GlyphIcon extends JComponent {
        private final Glyph glyph;
        private final int size;

        GlyphIcon(Glyph glyph, int size) {
            this.glyph = glyph;
            this.size = size;
            setPreferredSize(new Dimension(size, size));
            setMinimumSize(new Dimension(size, size));
            setMaximumSize(new Dimension(size, size));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(FIELD);
            g2.fill(new Ellipse2D.Float(0, 0, size, size));
            g2.setColor(STROKE_SOFT);
            g2.setStroke(new BasicStroke(1f));
            g2.draw(new Ellipse2D.Float(0.5f, 0.5f, size - 1f, size - 1f));
            float iconSize = size * 0.42f;
            g2.setColor(DIM);
            g2.translate((size - iconSize) / 2f, (size - iconSize) / 2f);
            glyph.paint(g2, iconSize);
            g2.dispose();
        }
    }

    /**
     * A small blocky panorama painted in code: dusk sky, square sun, clouds,
     * stepped hills and a grass horizon. No game assets are redistributed, but
     * the silhouette is instantly recognisable as Minecraft.
     */
    private static final class HeroArt extends JPanel {
        private static final Color SKY_TOP = new Color(0x21384F);
        private static final Color SKY_MID = new Color(0x3D6484);
        private static final Color SKY_LOW = new Color(0x7E9C9E);
        private static final Color SUN = new Color(0xF6E9BD);

        HeroArt() {
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int width = getWidth();
            int height = getHeight();
            RoundRectangle2D clip = new RoundRectangle2D.Float(0, 0, width, height, 16, 16);
            g2.clip(clip);

            g2.setPaint(new GradientPaint(0, 0, SKY_TOP, 0, height * 0.82f, SKY_LOW));
            g2.fillRect(0, 0, width, height);

            int sun = Math.max(30, height / 9);
            int sunX = (int) (width * 0.79);
            int sunY = (int) (height * 0.15);
            g2.setColor(new Color(246, 233, 189, 26));
            g2.fillRect(sunX - sun / 2, sunY - sun / 2, sun * 2, sun * 2);
            g2.setColor(new Color(246, 233, 189, 46));
            g2.fillRect(sunX - sun / 4, sunY - sun / 4, sun + sun / 2, sun + sun / 2);
            g2.setColor(SUN);
            g2.fillRect(sunX, sunY, sun, sun);

            java.util.Random stars = new java.util.Random(41);
            g2.setColor(new Color(255, 255, 255, 55));
            for (int i = 0; i < 46; i++) {
                int x = stars.nextInt(Math.max(1, width));
                int y = stars.nextInt(Math.max(1, (int) (height * 0.46)));
                int size = stars.nextInt(3) == 0 ? 2 : 1;
                g2.fillRect(x, y, size, size);
            }

            paintCloud(g2, width * 0.08, height * 0.18, height * 0.036, 3);
            paintCloud(g2, width * 0.38, height * 0.10, height * 0.030, 8);
            paintCloud(g2, width * 0.62, height * 0.24, height * 0.026, 15);

            paintRidge(g2, width, height, 0.64, 0.075, new Color(0x3A5866), 18, 5);
            paintRidge(g2, width, height, 0.72, 0.095, new Color(0x2C4852), 13, 11);

            int ground = (int) (height * 0.79);
            paintTree(g2, (int) (width * 0.055), ground, height);
            paintTree(g2, (int) (width * 0.93), ground, height);
            g2.setColor(new Color(0x4F7C3C));
            g2.fillRect(0, ground, width, Math.max(8, height / 40));
            g2.setColor(new Color(0x3A5C2E));
            g2.fillRect(0, ground + Math.max(8, height / 40), width, Math.max(5, height / 64));
            g2.setColor(new Color(0x3A2F24));
            g2.fillRect(0, ground + Math.max(13, height / 40 + height / 64),
                    width, height - ground);

            java.util.Random blocks = new java.util.Random(7);
            for (int i = 0; i < 110; i++) {
                int x = blocks.nextInt(Math.max(1, width));
                int y = ground + blocks.nextInt(Math.max(1, height - ground));
                int size = 2 + blocks.nextInt(5);
                g2.setColor(blocks.nextBoolean()
                        ? new Color(0, 0, 0, 22) : new Color(255, 255, 255, 10));
                g2.fillRect(x, y, size, size);
            }

            g2.setPaint(new GradientPaint(0, height * 0.30f, new Color(7, 9, 11, 0),
                    0, height, new Color(7, 9, 11, 234)));
            g2.fillRect(0, 0, width, height);
            g2.setPaint(new GradientPaint(0, 0, new Color(0, 0, 0, 52),
                    width * 0.26f, 0, new Color(0, 0, 0, 0)));
            g2.fillRect(0, 0, width, height);

            g2.setColor(STROKE);
            g2.setStroke(new BasicStroke(1f));
            g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, width - 1f, height - 1f, 16, 16));
            g2.dispose();
            super.paintComponent(g);
        }

        private static void paintCloud(Graphics2D g2, double x, double y, double unit, int seed) {
            java.util.Random random = new java.util.Random(seed);
            int size = Math.max(4, (int) unit);
            int baseX = (int) x;
            int baseY = (int) y;
            g2.setColor(new Color(255, 255, 255, 54));
            int blocks = 4 + random.nextInt(4);
            for (int i = 0; i < blocks; i++) {
                int w = size * (2 + random.nextInt(3));
                int h = size * (1 + random.nextInt(2));
                int bx = baseX + random.nextInt(size * 5);
                int by = baseY + random.nextInt(size * 2);
                g2.fillRect(bx, by, w, h);
            }
            g2.setColor(new Color(255, 255, 255, 22));
            g2.fillRect(baseX, baseY + size * 3, size * 7, size);
        }

        private static void paintRidge(Graphics2D g2, int width, int height, double base,
                                       double amplitude, Color color, int step, int seed) {
            java.util.Random random = new java.util.Random(seed);
            int baseline = (int) (height * base);
            Path2D.Double path = new Path2D.Double();
            path.moveTo(0, height);
            for (int x = 0; x <= width + step; x += step) {
                double wave = Math.sin(x / (width * 0.105) + seed) * amplitude * height;
                int y = (int) (baseline - wave - random.nextInt(Math.max(1, (int) (height * 0.02))));
                path.lineTo(x, y);
                path.lineTo(x + step, y);
            }
            path.lineTo(width, height);
            path.closePath();
            g2.setColor(color);
            g2.fill(path);
        }

        private static void paintTree(Graphics2D g2, int x, int ground, int height) {
            int unit = Math.max(3, height / 78);
            g2.setColor(new Color(0x2A241C));
            g2.fillRect(x, ground - unit * 9, unit * 2, unit * 10);
            g2.setColor(new Color(0x2F5630));
            g2.fillRect(x - unit * 4, ground - unit * 27, unit * 10, unit * 5);
            g2.fillRect(x - unit * 5, ground - unit * 32, unit * 12, unit * 6);
            g2.fillRect(x - unit * 3, ground - unit * 37, unit * 8, unit * 6);
        }
    }

    private static final class HeroTitle extends JLabel {
        private boolean subtitle;

        HeroTitle(String text) {
            super(text);
            setOpaque(false);
            setForeground(Color.WHITE);
        }

        void setSubtitle(boolean subtitle) {
            this.subtitle = subtitle;
            setForeground(new Color(255, 255, 255, subtitle ? 200 : 255));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                    RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2.setFont(getFont());
            FontMetrics metrics = g2.getFontMetrics();
            String text = getText();
            int y = (getHeight() - metrics.getHeight()) / 2 + metrics.getAscent();
            if (!subtitle) {
                g2.setColor(new Color(0, 0, 0, 120));
                g2.drawString(text, 1, y + 1);
            }
            g2.setColor(getForeground());
            g2.drawString(text, 0, y);
            g2.dispose();
        }
    }

    private static final class GlassBar extends JPanel {
        GlassBar() {
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(new Color(10, 12, 14, 155));
            g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 12, 12));
            g2.setColor(new Color(255, 255, 255, 28));
            g2.setStroke(new BasicStroke(1f));
            g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1f, getHeight() - 1f, 12, 12));
            g2.dispose();
            super.paintComponent(g);
        }
    }
}
