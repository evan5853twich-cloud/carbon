package dev.carbon.launcher.settings;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.nio.file.Files;
import java.nio.file.Path;

/** Small persisted configuration for the desktop launcher. */
public final class LauncherSettings {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private String installDir = defaultInstallDir();
    private int memoryMb = 4096;
    private int windowWidth = 1000;
    private int windowHeight = 600;
    private String version = "1.21.1";

    public static Path file() {
        return Path.of(System.getProperty("user.home"), ".carbon", "launcher-settings.json");
    }

    public static LauncherSettings load() {
        try {
            Path file = file();
            if (Files.isRegularFile(file)) {
                LauncherSettings loaded = GSON.fromJson(Files.readString(file), LauncherSettings.class);
                if (loaded != null) {
                    if (loaded.installDir == null || loaded.installDir.isBlank()) {
                        loaded.installDir = defaultInstallDir();
                    }
                    if (loaded.memoryMb < 1024) loaded.memoryMb = 4096;
                    if (loaded.windowWidth < 640) loaded.windowWidth = 1000;
                    if (loaded.windowHeight < 480) loaded.windowHeight = 600;
                    return loaded;
                }
            }
        } catch (Exception ignored) {
            // A corrupt settings file falls back to defaults rather than blocking play.
        }
        return new LauncherSettings();
    }

    public void save() {
        try {
            Path file = file();
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(this));
        } catch (Exception ignored) {
            // Settings are a convenience; the game must still launch without them.
        }
    }

    public Path installPath() {
        return Path.of(installDir).toAbsolutePath().normalize();
    }

    public Path sessionFile() {
        return Path.of(System.getProperty("user.home"), ".carbon", "session.json");
    }

    public String installDir() {
        return installDir;
    }

    public void installDir(String installDir) {
        this.installDir = installDir;
    }

    public int memoryMb() {
        return memoryMb;
    }

    public void memoryMb(int memoryMb) {
        this.memoryMb = memoryMb;
    }

    public int windowWidth() {
        return windowWidth;
    }

    public void windowWidth(int windowWidth) {
        this.windowWidth = windowWidth;
    }

    public int windowHeight() {
        return windowHeight;
    }

    public void windowHeight(int windowHeight) {
        this.windowHeight = windowHeight;
    }

    public String version() {
        return version;
    }

    public void version(String version) {
        this.version = version;
    }

    private static String defaultInstallDir() {
        if (System.getProperty("os.name", "").toLowerCase().contains("win")) {
            String local = System.getenv("LOCALAPPDATA");
            if (local != null && !local.isBlank()) return Path.of(local, "Carbon", "game").toString();
        }
        return Path.of(System.getProperty("user.home"), ".carbon", "game").toString();
    }
}
