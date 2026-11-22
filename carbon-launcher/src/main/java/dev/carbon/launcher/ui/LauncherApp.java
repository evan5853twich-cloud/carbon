package dev.carbon.launcher.ui;

import dev.carbon.api.ModuleMetadata;
import dev.carbon.auth.MicrosoftAuth;
import dev.carbon.compat.fabric.FabricModAdapter;
import dev.carbon.compat.neoforge.NeoForgeModAdapter;
import dev.carbon.installer.MinecraftInstaller;
import dev.carbon.launcher.settings.LauncherSettings;
import dev.carbon.version.VersionProfile;
import dev.carbon.version.VersionRegistry;

import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDesktopPane;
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
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/** Classic Minecraft-style desktop launcher for Carbon. */
public final class LauncherApp {
    private static final Color BACKGROUND = new Color(36, 36, 40);
    private static final Color PANEL = new Color(48, 48, 54);
    private static final Color DARK = new Color(28, 28, 32);
    private static final Color GREEN = new Color(91, 163, 74);
    private static final Color GREEN_DARK = new Color(67, 124, 54);
    private static final Color TEXT = new Color(232, 232, 232);
    private static final Color MUTED = new Color(160, 160, 168);

    private final LauncherSettings settings = LauncherSettings.load();
    private final MicrosoftAuth auth = new MicrosoftAuth();
    private final AtomicBoolean busy = new AtomicBoolean();

    private JFrame frame;
    private CardLayout cards;
    private JPanel content;
    private JButton playButton;
    private JButton accountButton;
    private JLabel accountLabel;
    private JComboBox<String> versionCombo;
    private JLabel versionDescription;
    private JProgressBar progressBar;
    private JTextArea statusArea;
    private DefaultListModel<ModEntry> modsModel;
    private JList<ModEntry> modsList;
    private JTextField installDirField;
    private JSpinner memoryField;
    private JSpinner widthField;
    private JSpinner heightField;
    private MicrosoftAuth.Session session;

    public static void main(String[] args) {
        try {
            UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName());
        } catch (Exception ignored) {
            // The custom colours below work with any installed look and feel.
        }
        configureUiDefaults();
        SwingUtilities.invokeLater(() -> new LauncherApp().show());
    }

    private static void configureUiDefaults() {
        UIManager.put("Panel.background", BACKGROUND);
        UIManager.put("OptionPane.background", BACKGROUND);
        UIManager.put("OptionPane.messageForeground", TEXT);
        UIManager.put("Label.foreground", TEXT);
        UIManager.put("Button.background", PANEL);
        UIManager.put("Button.foreground", TEXT);
        UIManager.put("TextField.background", DARK);
        UIManager.put("TextField.foreground", TEXT);
        UIManager.put("TextField.caretForeground", TEXT);
        UIManager.put("ComboBox.background", DARK);
        UIManager.put("ComboBox.foreground", TEXT);
        UIManager.put("List.background", DARK);
        UIManager.put("List.foreground", TEXT);
        UIManager.put("Spinner.background", DARK);
        UIManager.put("Spinner.foreground", TEXT);
        UIManager.put("TextArea.background", DARK);
        UIManager.put("TextArea.foreground", TEXT);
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
        frame.setSize(920, 580);
        frame.setMinimumSize(new Dimension(820, 520));
        frame.setLocationRelativeTo(null);
        frame.setResizable(true);
        frame.setLayout(new BorderLayout());

        JPanel sidebar = new JPanel();
        sidebar.setBackground(DARK);
        sidebar.setPreferredSize(new Dimension(190, 0));
        sidebar.setLayout(new GridBagLayout());
        GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridx = 0;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        constraints.weightx = 1;
        constraints.insets = new Insets(0, 12, 8, 12);
        constraints.gridy = 0;
        JLabel logo = new JLabel("CARBON", JLabel.CENTER);
        logo.setFont(new Font(Font.MONOSPACED, Font.BOLD, 26));
        logo.setForeground(GREEN);
        logo.setBorder(BorderFactory.createEmptyBorder(22, 0, 18, 0));
        constraints.fill = GridBagConstraints.BOTH;
        sidebar.add(logo, constraints);
        constraints.fill = GridBagConstraints.HORIZONTAL;

        cards = new CardLayout();
        content = new JPanel(cards);
        content.setBackground(BACKGROUND);
        addSidebarButton(sidebar, constraints, "Play", "play");
        addSidebarButton(sidebar, constraints, "Mods", "mods");
        addSidebarButton(sidebar, constraints, "Settings", "settings");
        constraints.gridy++;
        constraints.weighty = 1;
        sidebar.add(new JPanel() {{ setOpaque(false); }}, constraints);

        content.add(buildPlayPanel(), "play");
        content.add(buildModsPanel(), "mods");
        content.add(buildSettingsPanel(), "settings");

        frame.add(sidebar, BorderLayout.WEST);
        frame.add(content, BorderLayout.CENTER);
        frame.add(buildFooter(), BorderLayout.SOUTH);
    }

    private void addSidebarButton(JPanel sidebar, GridBagConstraints constraints,
                                  String label, String card) {
        JButton button = new JButton(label);
        button.setFont(button.getFont().deriveFont(Font.BOLD, 15f));
        button.setBorderPainted(false);
        button.setFocusPainted(false);
        button.setHorizontalAlignment(JButton.LEFT);
        button.setBorder(BorderFactory.createEmptyBorder(12, 16, 12, 16));
        button.addActionListener(event -> {
            cards.show(content, card);
            if (card.equals("mods")) refreshMods();
        });
        button.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent event) { button.setBackground(GREEN_DARK); }

            @Override
            public void mouseExited(MouseEvent event) { button.setBackground(PANEL); }
        });
        constraints.gridy++;
        sidebar.add(button, constraints);
    }

    private JPanel buildPlayPanel() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBackground(BACKGROUND);
        GridBagConstraints g = new GridBagConstraints();
        g.gridx = 0;
        g.gridy = 0;
        g.anchor = GridBagConstraints.WEST;
        g.insets = new Insets(28, 34, 0, 24);

        JLabel title = new JLabel("Minecraft: Java Edition");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 24f));
        panel.add(title, g);

        g.gridy++;
        g.insets = new Insets(18, 34, 0, 24);
        panel.add(sectionLabel("Version"), g);

        g.gridy++;
        g.insets = new Insets(6, 34, 0, 24);
        versionCombo = new JComboBox<>();
        versionCombo.setPreferredSize(new Dimension(300, 32));
        versionCombo.addActionListener(event -> updateVersionDescription());
        panel.add(versionCombo, g);

        g.gridy++;
        g.insets = new Insets(8, 34, 0, 24);
        versionDescription = new JLabel(" ");
        versionDescription.setFont(versionDescription.getFont().deriveFont(12f));
        versionDescription.setForeground(MUTED);
        panel.add(versionDescription, g);

        g.gridy++;
        g.insets = new Insets(22, 34, 0, 24);
        panel.add(sectionLabel("Account"), g);

        g.gridy++;
        g.insets = new Insets(6, 34, 0, 24);
        JPanel accountRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        accountRow.setOpaque(false);
        accountLabel = new JLabel("Not signed in");
        accountLabel.setPreferredSize(new Dimension(220, 28));
        accountButton = smallButton("Sign in with Microsoft");
        accountButton.addActionListener(event -> startLogin());
        accountRow.add(accountLabel);
        accountRow.add(accountButton);
        panel.add(accountRow, g);

        g.gridy++;
        g.insets = new Insets(24, 34, 0, 24);
        playButton = new JButton("PLAY");
        playButton.setFont(playButton.getFont().deriveFont(Font.BOLD, 20f));
        playButton.setBackground(GREEN);
        playButton.setForeground(Color.WHITE);
        playButton.setFocusPainted(false);
        playButton.setBorder(BorderFactory.createEmptyBorder(14, 34, 14, 34));
        playButton.addActionListener(event -> startGame());
        panel.add(playButton, g);

        g.gridy++;
        g.insets = new Insets(18, 34, 0, 24);
        progressBar = new JProgressBar(0, 100);
        progressBar.setPreferredSize(new Dimension(430, 16));
        progressBar.setForeground(GREEN);
        panel.add(progressBar, g);

        g.gridy++;
        g.weighty = 1;
        g.fill = GridBagConstraints.BOTH;
        g.insets = new Insets(14, 34, 20, 24);
        statusArea = new JTextArea("Ready.");
        statusArea.setEditable(false);
        statusArea.setLineWrap(true);
        statusArea.setWrapStyleWord(true);
        statusArea.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        panel.add(new JScrollPane(statusArea), g);
        return panel;
    }

    private JPanel buildModsPanel() {
        JPanel panel = new JPanel(new BorderLayout(12, 12));
        panel.setBackground(BACKGROUND);
        panel.setBorder(BorderFactory.createEmptyBorder(26, 30, 24, 24));

        JLabel title = new JLabel("Mods");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 24f));
        panel.add(title, BorderLayout.NORTH);

        modsModel = new DefaultListModel<>();
        modsList = new JList<>(modsModel);
        modsList.setCellRenderer(new ModRenderer());
        modsList.setFixedCellHeight(46);
        modsList.setSelectionBackground(GREEN_DARK);
        panel.add(new JScrollPane(modsList), BorderLayout.CENTER);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        buttons.setOpaque(false);
        JButton add = smallButton("Add JAR");
        add.addActionListener(event -> addMod());
        JButton toggle = smallButton("Enable / Disable");
        toggle.addActionListener(event -> toggleMod());
        JButton remove = smallButton("Remove");
        remove.addActionListener(event -> removeMod());
        JButton open = smallButton("Open folder");
        open.addActionListener(event -> openFolder(modsDirectory()));
        JButton refresh = smallButton("Refresh");
        refresh.addActionListener(event -> refreshMods());
        buttons.add(add);
        buttons.add(toggle);
        buttons.add(remove);
        buttons.add(open);
        buttons.add(refresh);
        panel.add(buttons, BorderLayout.SOUTH);
        return panel;
    }

    private JPanel buildSettingsPanel() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBackground(BACKGROUND);
        GridBagConstraints g = new GridBagConstraints();
        g.gridx = 0;
        g.gridy = 0;
        g.anchor = GridBagConstraints.WEST;
        g.insets = new Insets(28, 34, 0, 24);

        JLabel title = new JLabel("Settings");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 24f));
        panel.add(title, g);

        g.gridy++;
        g.insets = new Insets(22, 34, 0, 24);
        panel.add(sectionLabel("Game installation"), g);

        g.gridy++;
        g.insets = new Insets(8, 34, 0, 24);
        installDirField = new JTextField(settings.installDir(), 30);
        installDirField.setPreferredSize(new Dimension(360, 30));
        JPanel installRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        installRow.setOpaque(false);
        installRow.add(installDirField);
        JButton browse = smallButton("Browse");
        browse.addActionListener(event -> chooseInstallDir());
        installRow.add(browse);
        panel.add(installRow, g);

        g.gridy++;
        g.insets = new Insets(18, 34, 0, 24);
        panel.add(sectionLabel("Game window"), g);

        g.gridy++;
        g.insets = new Insets(8, 34, 0, 24);
        memoryField = new JSpinner(new SpinnerNumberModel(settings.memoryMb(), 1024, 16384, 512));
        widthField = new JSpinner(new SpinnerNumberModel(settings.windowWidth(), 640, 3840, 10));
        heightField = new JSpinner(new SpinnerNumberModel(settings.windowHeight(), 480, 2160, 10));
        JPanel numbers = new JPanel(new FlowLayout(FlowLayout.LEFT, 14, 0));
        numbers.setOpaque(false);
        numbers.add(labeled("Memory (MB)", memoryField));
        numbers.add(labeled("Width", widthField));
        numbers.add(labeled("Height", heightField));
        panel.add(numbers, g);

        g.gridy++;
        g.insets = new Insets(26, 34, 0, 24);
        JButton save = new JButton("Save settings");
        save.setBackground(GREEN);
        save.setForeground(Color.WHITE);
        save.setFocusPainted(false);
        save.setBorder(BorderFactory.createEmptyBorder(10, 20, 10, 20));
        save.addActionListener(event -> saveSettings());
        panel.add(save, g);

        g.gridy++;
        g.weighty = 1;
        g.fill = GridBagConstraints.BOTH;
        g.insets = new Insets(18, 34, 20, 24);
        JTextArea note = new JTextArea(
                "Minecraft files are downloaded from Mojang on first play and cached here. "
                        + "Java 21 is bundled with the Windows build; no system Java is required.\n\n"
                        + "Mods installed from the in-game Fiber store live in the mods folder "
                        + "next to this installation.");
        note.setEditable(false);
        note.setLineWrap(true);
        note.setWrapStyleWord(true);
        note.setForeground(MUTED);
        note.setOpaque(false);
        panel.add(note, g);
        return panel;
    }

    private JPanel buildFooter() {
        JPanel footer = new JPanel(new BorderLayout());
        footer.setBackground(DARK);
        footer.setBorder(BorderFactory.createEmptyBorder(8, 14, 8, 14));
        JLabel hint = new JLabel("Carbon — live Minecraft mods, no restarts");
        hint.setForeground(MUTED);
        hint.setFont(hint.getFont().deriveFont(11f));
        footer.add(hint, BorderLayout.WEST);
        return footer;
    }

    private JLabel sectionLabel(String text) {
        JLabel label = new JLabel(text);
        label.setFont(label.getFont().deriveFont(Font.BOLD, 13f));
        label.setForeground(GREEN);
        return label;
    }

    private JPanel labeled(String text, JSpinner spinner) {
        JPanel wrapper = new JPanel(new BorderLayout(4, 4));
        wrapper.setOpaque(false);
        wrapper.add(new JLabel(text), BorderLayout.NORTH);
        spinner.setPreferredSize(new Dimension(95, 28));
        wrapper.add(spinner, BorderLayout.SOUTH);
        return wrapper;
    }

    private JButton smallButton(String text) {
        JButton button = new JButton(text);
        button.setFocusPainted(false);
        button.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));
        return button;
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
            return;
        }
        versionDescription.setText(profile.displayName() + " — " + String.join(" · ", profile.notes()));
    }

    private void refreshAccount() {
        if (session != null) {
            accountLabel.setText("Signed in as " + session.username());
            accountButton.setText("Change");
        } else {
            accountLabel.setText("Not signed in");
            accountButton.setText("Sign in with Microsoft");
        }
    }

    private void setStatus(String message) {
        statusArea.setText(message);
    }

    private void startLogin() {
        if (!busy.compareAndSet(false, true)) return;
        playButton.setEnabled(false);
        accountButton.setEnabled(false);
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
                }
            }
        }.execute();
    }

    private void startGame() {
        if (!busy.compareAndSet(false, true)) return;
        saveSettingsSilently();
        playButton.setEnabled(false);
        accountButton.setEnabled(false);
        progressBar.setValue(0);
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
                    setStatus("Could not start Carbon: " + rootMessage(e));
                    JOptionPane.showMessageDialog(frame, rootMessage(e), "Carbon launch failed",
                            JOptionPane.ERROR_MESSAGE);
                } finally {
                    busy.set(false);
                    playButton.setEnabled(true);
                    accountButton.setEnabled(true);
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
                        .reduce((a, b) -> a + java.io.File.pathSeparator + b)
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
    }

    private Path modsDirectory() {
        return settings.installPath().resolve("mods");
    }

    private void refreshMods() {
        modsModel.clear();
        Path directory = modsDirectory();
        if (!Files.isDirectory(directory)) return;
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

    private record ModEntry(Path path, String name, String detail, boolean enabled) {}

    private static final class ModRenderer extends DefaultListCellRenderer {
        @Override
        public java.awt.Component getListCellRendererComponent(JList<?> list, Object value,
                                                               int index, boolean selected,
                                                               boolean focused) {
            super.getListCellRendererComponent(list, value, index, selected, focused);
            if (value instanceof ModEntry entry) {
                setText("<html><b>" + escape(entry.name()) + "</b><br><small>"
                        + escape(entry.detail()) + "</small></html>");
                setForeground(entry.enabled() ? TEXT : MUTED);
            }
            setBorder(BorderFactory.createEmptyBorder(6, 12, 6, 12));
            return this;
        }

        private static String escape(String text) {
            return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        }
    }
}
