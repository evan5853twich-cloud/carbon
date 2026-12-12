package dev.carbon.launcher.ui;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;
import dev.carbon.api.ModuleMetadata;
import dev.carbon.auth.MicrosoftAuth;
import dev.carbon.compat.fabric.FabricModAdapter;
import dev.carbon.compat.neoforge.NeoForgeModAdapter;
import dev.carbon.installer.MinecraftInstaller;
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

/** Card-based desktop launcher for Carbon, built on FlatLaf. */
public final class LauncherApp {
    private static final Color CANVAS = new Color(0x0E1013);
    private static final Color SIDEBAR = new Color(0x121519);
    private static final Color CARD = new Color(0x191D23);
    private static final Color FIELD = new Color(0x20252C);
    private static final Color STROKE = new Color(0x2A313A);
    private static final Color STROKE_SOFT = new Color(0x222831);
    private static final Color TEXT = new Color(0xECEFF2);
    private static final Color MUTED = new Color(0x98A2AE);
    private static final Color DIM = new Color(0x6A7480);
    private static final Color ACCENT = new Color(0x4FBF7B);
    private static final Color ACCENT_HOVER = new Color(0x62D18D);
    private static final Color ACCENT_PRESS = new Color(0x3FA266);
    private static final Color ACCENT_TINT = new Color(79, 191, 123, 32);
    private static final Color ON_ACCENT = new Color(0x0B1A11);

    private static final String UI_FONT = pickFont("Segoe UI Variable Text", "Segoe UI", "Inter", "Dialog");
    private static final String MONO_FONT = pickFont("Cascadia Mono", "Consolas", "JetBrains Mono", "Monospaced");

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
        UIManager.put("Component.arc", 10);
        UIManager.put("Button.arc", 10);
        UIManager.put("TextComponent.arc", 10);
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
        UIManager.put("ScrollBar.thumb", new Color(0x39414C));
        UIManager.put("ScrollBar.hoverThumbColor", new Color(0x46505D));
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
        frame.setVisible(true);
    }

    private void buildUi() {
        frame = new JFrame("Carbon Launcher");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setSize(1120, 700);
        frame.setMinimumSize(new Dimension(980, 650));
        frame.setLocationRelativeTo(null);
        frame.setResizable(true);
        frame.setBackground(CANVAS);

        cards = new CardLayout();
        content = new JPanel(cards);
        content.setOpaque(false);
        content.add(buildPlayPanel(), "play");
        content.add(buildModsPanel(), "mods");
        content.add(buildSettingsPanel(), "settings");

        JPanel main = new JPanel(new BorderLayout());
        main.setBackground(CANVAS);
        main.add(content, BorderLayout.CENTER);
        main.add(buildFooter(), BorderLayout.SOUTH);

        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(CANVAS);
        root.add(buildSidebar(), BorderLayout.WEST);
        root.add(main, BorderLayout.CENTER);
        frame.setContentPane(root);
        frame.setIconImages(windowIcons());
        frame.getRootPane().putClientProperty("JRootPane.titleBarBackground", SIDEBAR);
        frame.getRootPane().putClientProperty("JRootPane.titleBarForeground", TEXT);
        frame.getRootPane().putClientProperty("JRootPane.titleBarInactiveBackground", SIDEBAR);
        frame.getRootPane().putClientProperty("JRootPane.titleBarInactiveForeground", MUTED);
        showCard("play");
    }

    private JPanel buildSidebar() {
        JPanel sidebar = new JPanel(new BorderLayout());
        sidebar.setBackground(SIDEBAR);
        sidebar.setPreferredSize(new Dimension(236, 0));
        sidebar.setBorder(new MatteBorder(0, 0, 0, 1, STROKE_SOFT));

        JPanel top = new Stack(0);
        top.add(buildBrand());

        JPanel nav = new Stack(4);
        nav.setBorder(BorderFactory.createEmptyBorder(4, 16, 0, 16));
        nav.add(new NavButton("Play", "play", Glyph.PLAY));
        nav.add(new NavButton("Mods", "mods", Glyph.MODS));
        nav.add(new NavButton("Settings", "settings", Glyph.SETTINGS));
        top.add(nav);
        sidebar.add(top, BorderLayout.NORTH);

        JLabel version = new JLabel("Carbon 1.0  ·  Fabric + NeoForge", SwingConstants.CENTER);
        version.setFont(font(Font.PLAIN, 9.5f));
        version.setForeground(DIM);
        version.setBorder(BorderFactory.createEmptyBorder(4, 0, 14, 0));

        JPanel bottom = new Stack(0);
        bottom.add(buildAccountCard());
        bottom.add(version);
        sidebar.add(bottom, BorderLayout.SOUTH);
        return sidebar;
    }

    private JPanel buildBrand() {
        JPanel brand = new JPanel();
        brand.setOpaque(false);
        brand.setLayout(new BoxLayout(brand, BoxLayout.X_AXIS));
        brand.setBorder(BorderFactory.createEmptyBorder(24, 22, 24, 20));
        brand.setAlignmentX(Component.LEFT_ALIGNMENT);
        brand.setMaximumSize(new Dimension(Short.MAX_VALUE, 92));

        brand.add(new Monogram(38));
        brand.add(Box.createHorizontalStrut(12));

        JPanel names = new JPanel();
        names.setOpaque(false);
        names.setLayout(new StackLayout(0));
        names.setAlignmentY(Component.CENTER_ALIGNMENT);
        JLabel name = new JLabel("CARBON");
        name.setFont(font(Font.BOLD, 17f));
        name.setForeground(TEXT);
        name.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel sub = new JLabel("LAUNCHER");
        sub.setFont(font(Font.BOLD, 9.5f));
        sub.setForeground(DIM);
        sub.setAlignmentX(Component.LEFT_ALIGNMENT);
        names.add(name);
        names.add(strut(1));
        names.add(sub);
        brand.add(names);
        brand.add(Box.createHorizontalGlue());
        return brand;
    }

    private JPanel buildAccountCard() {
        Card card = new Card(new BorderLayout(0, 10), 12);
        card.setBackground(new Color(0x171B20));
        card.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        JPanel row = new JPanel(new BorderLayout(10, 0));
        row.setOpaque(false);
        avatar = new Avatar();
        row.add(avatar, BorderLayout.WEST);

        JPanel names = new JPanel();
        names.setOpaque(false);
        names.setLayout(new StackLayout(0));
        accountLabel = new JLabel("Not signed in");
        accountLabel.setFont(font(Font.BOLD, 12.5f));
        accountLabel.setForeground(TEXT);
        accountLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        accountSub = new JLabel("Sign in to play");
        accountSub.setFont(font(Font.PLAIN, 10.5f));
        accountSub.setForeground(MUTED);
        accountSub.setAlignmentX(Component.LEFT_ALIGNMENT);
        names.add(accountLabel);
        names.add(strut(2));
        names.add(accountSub);
        row.add(names, BorderLayout.CENTER);
        card.add(row, BorderLayout.NORTH);

        accountButton = new LauncherButton("Sign in", false);
        accountButton.setFont(font(Font.BOLD, 11.5f));
        accountButton.setBorder(BorderFactory.createEmptyBorder(6, 12, 6, 12));
        accountButton.addActionListener(event -> startLogin());
        card.add(accountButton, BorderLayout.SOUTH);

        JPanel wrap = new JPanel(new BorderLayout());
        wrap.setOpaque(false);
        wrap.setBorder(BorderFactory.createEmptyBorder(0, 16, 4, 16));
        wrap.setAlignmentX(Component.CENTER_ALIGNMENT);
        wrap.setMaximumSize(new Dimension(Short.MAX_VALUE, 124));
        wrap.add(card);
        return wrap;
    }

    private JPanel buildFooter() {
        JPanel footer = new JPanel(new BorderLayout(12, 0));
        footer.setBackground(SIDEBAR);
        footer.setBorder(new javax.swing.border.CompoundBorder(
                new MatteBorder(1, 0, 0, 0, STROKE_SOFT),
                BorderFactory.createEmptyBorder(7, 16, 7, 16)));

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        left.setOpaque(false);
        left.add(new Dot(8, ACCENT));
        statusLine = new JLabel("Ready");
        statusLine.setFont(font(Font.PLAIN, 11.5f));
        statusLine.setForeground(MUTED);
        left.add(statusLine);
        footer.add(left, BorderLayout.WEST);

        JLabel right = new JLabel("Fabric + NeoForge support  ·  Java 21 bundled");
        right.setFont(font(Font.PLAIN, 11f));
        right.setForeground(DIM);
        footer.add(right, BorderLayout.EAST);
        return footer;
    }
    private JPanel buildPlayPanel() {
        JPanel page = new JPanel(new BorderLayout());
        page.setOpaque(false);
        page.setBorder(BorderFactory.createEmptyBorder(26, 32, 16, 32));
        page.add(header("Play", "Start Minecraft with Carbon's live mod runtime"), BorderLayout.NORTH);

        JPanel top = new JPanel();
        top.setOpaque(false);
        top.setLayout(new StackLayout(0));
        top.add(buildVersionCard());
        top.add(strut(16));

        playButton = new LauncherButton("PLAY", true);
        playButton.setFont(font(Font.BOLD, 19f));
        playButton.setPreferredSize(new Dimension(0, 62));
        playButton.setMaximumSize(new Dimension(Short.MAX_VALUE, 62));
        playButton.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 0));
        playButton.addActionListener(event -> startGame());

        JPanel center = new JPanel(new BorderLayout(0, 16));
        center.setOpaque(false);
        center.add(playButton, BorderLayout.NORTH);
        center.add(buildActivityCard(), BorderLayout.CENTER);

        JPanel body = new JPanel(new BorderLayout(0, 16));
        body.setOpaque(false);
        body.add(top, BorderLayout.NORTH);
        body.add(center, BorderLayout.CENTER);
        page.add(body, BorderLayout.CENTER);
        return page;
    }

    private JPanel buildVersionCard() {
        Card card = new Card(14);
        card.setLayout(new StackLayout(0));
        card.setBackground(CARD);
        card.setBorder(BorderFactory.createEmptyBorder(18, 20, 18, 20));

        JLabel caption = new JLabel("MINECRAFT VERSION");
        caption.setFont(font(Font.BOLD, 9.5f));
        caption.setForeground(DIM);
        caption.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.add(caption);
        card.add(strut(8));

        versionCombo = new JComboBox<>();
        versionCombo.setFont(font(Font.PLAIN, 13.5f));
        versionCombo.setAlignmentX(Component.LEFT_ALIGNMENT);
        versionCombo.setPreferredSize(new Dimension(420, 40));
        versionCombo.setMaximumSize(new Dimension(Short.MAX_VALUE, 40));
        versionCombo.putClientProperty("JComponent.roundRect", Boolean.TRUE);
        versionCombo.addActionListener(event -> updateVersionDescription());
        card.add(versionCombo);
        card.add(strut(9));

        versionDescription = new JLabel(" ");
        versionDescription.setFont(font(Font.PLAIN, 11.5f));
        versionDescription.setForeground(MUTED);
        versionDescription.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.add(versionDescription);
        card.add(strut(16));

        memoryStatValue = new JLabel(memoryText());
        JPanel stats = new JPanel(new GridLayout(1, 3, 18, 0));
        stats.setOpaque(false);
        stats.setAlignmentX(Component.LEFT_ALIGNMENT);
        stats.setMaximumSize(new Dimension(Short.MAX_VALUE, 46));
        stats.add(stat("LOADER", new JLabel("Fabric + NeoForge")));
        stats.add(stat("MEMORY", memoryStatValue));
        stats.add(stat("RUNTIME", new JLabel("Java 21 · bundled")));
        card.add(stats);

        return card;
    }

    private JPanel buildActivityCard() {
        Card card = new Card(new BorderLayout(0, 14));
        card.setBorder(BorderFactory.createEmptyBorder(18, 20, 16, 20));

        JPanel top = new JPanel();
        top.setOpaque(false);
        top.setLayout(new StackLayout(0));

        JPanel row = new JPanel(new BorderLayout());
        row.setOpaque(false);
        JLabel title = new JLabel("Activity");
        title.setFont(font(Font.BOLD, 13f));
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
                + "Carbon downloads Minecraft and its libraries on first launch, then caches them locally.");
        statusArea.setEditable(false);
        statusArea.setLineWrap(true);
        statusArea.setWrapStyleWord(true);
        statusArea.setOpaque(false);
        statusArea.setForeground(new Color(0xAAB4BF));
        statusArea.setFont(new Font(MONO_FONT, Font.PLAIN, 12));
        statusArea.setBorder(null);
        card.add(scroll(statusArea), BorderLayout.CENTER);
        return card;
    }

    private JPanel buildModsPanel() {
        JPanel page = new JPanel(new BorderLayout(0, 16));
        page.setOpaque(false);
        page.setBorder(BorderFactory.createEmptyBorder(26, 32, 18, 32));

        JPanel top = new JPanel(new BorderLayout(12, 0));
        top.setOpaque(false);
        top.add(header("Mods", "Jars in the Carbon mods folder"), BorderLayout.CENTER);
        JPanel countWrap = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 2));
        countWrap.setOpaque(false);
        modsCount = new PillLabel();
        countWrap.add(modsCount);
        top.add(countWrap, BorderLayout.EAST);
        page.add(top, BorderLayout.NORTH);

        Card card = new Card(new BorderLayout());
        card.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        modsModel = new DefaultListModel<>();
        modsList = new JList<>(modsModel);
        modsList.setCellRenderer(new ModRow());
        modsList.setFixedCellHeight(56);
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

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        actions.setOpaque(false);
        actions.add(button("Add JAR", false, this::addMod));
        actions.add(button("Enable / Disable", false, this::toggleMod));
        actions.add(button("Remove", false, this::removeMod));
        actions.add(button("Open folder", false, () -> openFolder(modsDirectory())));
        actions.add(button("Refresh", false, this::refreshMods));
        page.add(actions, BorderLayout.SOUTH);
        return page;
    }

    private JPanel buildModsEmpty() {
        JPanel outer = new JPanel(new java.awt.GridBagLayout());
        outer.setOpaque(false);
        JPanel inner = new JPanel();
        inner.setOpaque(false);
        inner.setLayout(new BoxLayout(inner, BoxLayout.Y_AXIS));

        GlyphIcon icon = new GlyphIcon(Glyph.MODS, 64);
        icon.setAlignmentX(Component.CENTER_ALIGNMENT);
        JLabel title = new JLabel("No mods installed");
        title.setFont(font(Font.BOLD, 14f));
        title.setForeground(TEXT);
        title.setAlignmentX(Component.CENTER_ALIGNMENT);
        JLabel hint = new JLabel("Add Fabric or NeoForge jars to get started.");
        hint.setFont(font(Font.PLAIN, 11.5f));
        hint.setForeground(MUTED);
        hint.setAlignmentX(Component.CENTER_ALIGNMENT);
        inner.add(icon);
        inner.add(strut(14));
        inner.add(title);
        inner.add(strut(4));
        inner.add(hint);
        outer.add(inner);
        return outer;
    }

    private JPanel buildSettingsPanel() {
        JPanel page = new JPanel(new BorderLayout(0, 16));
        page.setOpaque(false);
        page.setBorder(BorderFactory.createEmptyBorder(26, 32, 18, 32));

        JPanel top = new JPanel(new BorderLayout(12, 0));
        top.setOpaque(false);
        top.add(header("Settings", "Launcher preferences"), BorderLayout.CENTER);
        JPanel saveWrap = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 2));
        saveWrap.setOpaque(false);
        saveWrap.add(button("Save settings", true, this::saveSettings));
        top.add(saveWrap, BorderLayout.EAST);
        page.add(top, BorderLayout.NORTH);

        Column column = new Column();
        column.add(buildInstallationCard());
        column.add(strut(14));
        column.add(buildWindowCard());
        column.add(strut(14));
        column.add(buildAboutCard());
        page.add(scroll(column), BorderLayout.CENTER);
        return page;
    }

    private JPanel buildInstallationCard() {
        Card card = new Card(14);
        card.setLayout(new StackLayout(0));
        card.setBorder(BorderFactory.createEmptyBorder(18, 20, 18, 20));

        card.add(caption("GAME INSTALLATION"));
        card.add(strut(4));
        card.add(hint("Minecraft files are downloaded here on first play and cached locally."));
        card.add(strut(12));

        installDirField = new JTextField(settings.installDir(), 30);
        installDirField.setFont(font(Font.PLAIN, 12.5f));
        installDirField.setPreferredSize(new Dimension(0, 38));
        installDirField.setMargin(new Insets(0, 10, 0, 10));
        installDirField.putClientProperty("JComponent.roundRect", Boolean.TRUE);

        JButton browse = button("Browse", false, this::chooseInstallDir);
        browse.setPreferredSize(new Dimension(104, 38));

        JPanel row = new JPanel(new BorderLayout(10, 0));
        row.setOpaque(false);
        row.add(installDirField, BorderLayout.CENTER);
        row.add(browse, BorderLayout.EAST);
        card.add(row);

        return card;
    }

    private JPanel buildWindowCard() {
        Card card = new Card(14);
        card.setLayout(new StackLayout(0));
        card.setBorder(BorderFactory.createEmptyBorder(18, 20, 18, 20));

        card.add(caption("GAME WINDOW"));
        card.add(strut(4));
        card.add(hint("Memory allocation and the initial size of the Minecraft window."));
        card.add(strut(12));

        memoryField = styledSpinner(new SpinnerNumberModel(settings.memoryMb(), 1024, 16384, 512));
        widthField = styledSpinner(new SpinnerNumberModel(settings.windowWidth(), 640, 3840, 10));
        heightField = styledSpinner(new SpinnerNumberModel(settings.windowHeight(), 480, 2160, 10));

        JPanel row = new JPanel(new GridLayout(1, 3, 18, 0));
        row.setOpaque(false);
        row.add(labeled("Memory (MB)", memoryField));
        row.add(labeled("Window width", widthField));
        row.add(labeled("Window height", heightField));
        card.add(row);

        return card;
    }

    private JPanel buildAboutCard() {
        Card card = new Card(14);
        card.setLayout(new StackLayout(0));
        card.setBorder(BorderFactory.createEmptyBorder(18, 20, 18, 20));
        card.add(caption("ABOUT"));
        card.add(strut(6));

        JTextArea note = new JTextArea("Java 21 is bundled with the Windows build, so no system Java is "
                + "required. Mods installed from the in-game Fiber store live in the mods folder next to "
                + "this installation.\n\nCarbon runs Fabric mods and NeoForge-aware mods through its own "
                + "compatibility adapters.");
        note.setEditable(false);
        note.setLineWrap(true);
        note.setWrapStyleWord(true);
        note.setForeground(MUTED);
        note.setFont(font(Font.PLAIN, 12f));
        note.setRows(3);
        note.setOpaque(false);
        note.setBorder(null);
        card.add(note);

        return card;
    }

    private JPanel header(String title, String subtitle) {
        JPanel panel = new JPanel();
        panel.setOpaque(false);
        panel.setLayout(new StackLayout(0));
        panel.setBorder(BorderFactory.createEmptyBorder(0, 0, 20, 0));
        JLabel heading = new JLabel(title);
        heading.setFont(font(Font.BOLD, 25f));
        heading.setForeground(TEXT);
        heading.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel sub = new JLabel(subtitle);
        sub.setFont(font(Font.PLAIN, 12.5f));
        sub.setForeground(MUTED);
        sub.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(heading);
        panel.add(strut(4));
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
        if (!busy.compareAndSet(false, true)) return;
        saveSettingsSilently();
        playButton.setEnabled(false);
        accountButton.setEnabled(false);
        playButton.setText("LAUNCHING…");
        progressBar.setValue(0);
        markActivity("Preparing", ACCENT);
        setStatus("Checking Minecraft files…");

        new SwingWorker<Void, String>() {
            @Override
            protected Void doInBackground() throws Exception {
                String version = versionCombo.getSelectedItem().toString();
                Path installRoot = settings.installPath();
                MinecraftInstaller installer = new MinecraftInstaller(installRoot,
                        (stage, percent) -> publish("PROGRESS|" + percent + "|" + stage));
                MinecraftInstaller.Result game = installer.install(version);

                if (session == null || !auth.valid(session)) {
                    publish("STATUS|Microsoft sign-in required — device code follows");
                    session = auth.login(message -> publish("STATUS|" + message));
                    auth.save(session, settings.sessionFile());
                    SwingUtilities.invokeLater(LauncherApp.this::refreshAccount);
                }

                publish("STATUS|Launching Minecraft " + version + "…");
                List<String> command = gameCommand(game, version);
                Path log = installRoot.resolve("logs").resolve("minecraft-latest.log");
                Files.createDirectories(log.getParent());
                Process process = new ProcessBuilder(command)
                        .directory(game.gameDir().toFile())
                        .redirectErrorStream(true)
                        .redirectOutput(ProcessBuilder.Redirect.appendTo(log.toFile()))
                        .start();
                SwingUtilities.invokeLater(() -> {
                    frame.setVisible(false);
                    progressBar.setValue(100);
                });
                int exit = process.waitFor();
                publish("STATUS|Minecraft exited (code " + exit + "). Log: " + log);
                SwingUtilities.invokeLater(() -> frame.setVisible(true));
                return null;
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
                try {
                    get();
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
                }
            }
        }.execute();
    }

    private List<String> gameCommand(MinecraftInstaller.Result game, String version) {
        List<String> command = new ArrayList<>();
        command.add(javaBinary());
        command.add("-Xmx" + settings.memoryMb() + "M");
        command.add("-Dcarbon.app.dir=" + System.getProperty("carbon.app.dir", "."));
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
        command.add(game.modsDir().toString());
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
        command.add(game.gameDir().toString());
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

    private static Font font(int style, float size) {
        return new Font(UI_FONT, style, 12).deriveFont(size);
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
        PLAY, MODS, SETTINGS;

        void paint(Graphics2D g2, float size) {
            switch (this) {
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
            float arc = 10f;
            if (primary) {
                Color fill = !isEnabled() ? new Color(0x2C3A32)
                        : getModel().isPressed() ? ACCENT_PRESS
                        : getModel().isRollover() ? ACCENT_HOVER : ACCENT;
                g2.setColor(fill);
                g2.fill(new RoundRectangle2D.Float(0, 0, width, height, arc, arc));
                setForegroundQuietly(isEnabled() ? ON_ACCENT : new Color(0x7E8C84));
            } else {
                Color fill = !isEnabled() ? new Color(0x1A1F25)
                        : getModel().isPressed() ? new Color(0x262D36)
                        : getModel().isRollover() ? new Color(0x232A32) : new Color(0x1D2229);
                g2.setColor(fill);
                g2.fill(new RoundRectangle2D.Float(0, 0, width, height, arc, arc));
                g2.setColor(getModel().isRollover() && isEnabled()
                        ? new Color(0x3A434E) : STROKE);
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
            setFont(font(Font.BOLD, 13.5f));
            setFocusPainted(false);
            setBorderPainted(false);
            setContentAreaFilled(false);
            setOpaque(false);
            setRolloverEnabled(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setBorder(BorderFactory.createEmptyBorder(0, 46, 0, 14));
            setPreferredSize(new Dimension(204, 42));
            setMaximumSize(new Dimension(Short.MAX_VALUE, 42));
            setAlignmentX(Component.LEFT_ALIGNMENT);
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
            if (selected || hover) {
                g2.setColor(selected ? ACCENT_TINT : new Color(0x1B2027));
                g2.fill(new RoundRectangle2D.Float(6, 3, width - 12, height - 6, 10, 10));
            }
            if (selected) {
                g2.setColor(ACCENT);
                g2.fill(new RoundRectangle2D.Float(9, (height - 18) / 2f, 3, 18, 3, 3));
            }
            Color foreground = selected ? ACCENT : hover ? TEXT : MUTED;
            g2.setColor(foreground);
            g2.translate(24, (height - 16) / 2f);
            glyph.paint(g2, 16);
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
            g2.setColor(new Color(0x232A32));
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
        private final JLabel badge = new JLabel();
        private boolean selected;

        ModRow() {
            super(new BorderLayout(12, 0));
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(10, 16, 10, 16));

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
            text.add(strut(2));
            text.add(detail);
            add(text, BorderLayout.CENTER);

            badge.setFont(font(Font.BOLD, 9.5f));
            badge.setForeground(ACCENT);
            badge.setHorizontalAlignment(SwingConstants.RIGHT);
            add(badge, BorderLayout.EAST);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends ModEntry> list, ModEntry entry,
                                                      int index, boolean isSelected, boolean cellHasFocus) {
            name.setText(entry.name());
            name.setForeground(entry.enabled() ? TEXT : DIM);
            detail.setText(entry.detail());
            badge.setText(entry.enabled() ? "ENABLED" : "DISABLED");
            badge.setForeground(entry.enabled() ? ACCENT : DIM);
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
                g2.fill(new RoundRectangle2D.Float(6, 3, width - 12, height - 6, 10, 10));
                g2.setColor(ACCENT);
                g2.fill(new RoundRectangle2D.Float(6, (height - 20) / 2f, 3, 20, 3, 3));
            } else {
                g2.setColor(STROKE_SOFT);
                g2.drawLine(16, height - 1, width - 16, height - 1);
            }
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
            g2.setColor(new Color(0x232A32));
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
}
