package dev.carbon.installer;

/** Receives coarse progress updates from a first-play installation. */
@FunctionalInterface
public interface InstallProgress {
    void update(String stage, int percent);

    static InstallProgress silent() {
        return (stage, percent) -> { };
    }
}
