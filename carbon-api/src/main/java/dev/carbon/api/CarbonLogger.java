package dev.carbon.api;

/** Minimal logging facade so native modules never depend on a logging library. */
public interface CarbonLogger {
    void info(String message);

    void warn(String message);

    void error(String message);

    void error(String message, Throwable throwable);

    /** Returns a logger whose messages are tagged with an extra prefix. */
    default CarbonLogger withPrefix(String prefix) {
        CarbonLogger delegate = this;
        return new CarbonLogger() {
            private String tag(String message) {
                return "[" + prefix + "] " + message;
            }

            @Override
            public void info(String message) { delegate.info(tag(message)); }

            @Override
            public void warn(String message) { delegate.warn(tag(message)); }

            @Override
            public void error(String message) { delegate.error(tag(message)); }

            @Override
            public void error(String message, Throwable throwable) {
                delegate.error(tag(message), throwable);
            }
        };
    }

    static CarbonLogger of(String name) {
        return new CarbonLogger() {
            private String tag() {
                return "[Carbon/" + name + "] ";
            }

            @Override
            public void info(String message) {
                System.out.println(tag() + message);
            }

            @Override
            public void warn(String message) {
                System.err.println(tag() + "WARN " + message);
            }

            @Override
            public void error(String message) {
                System.err.println(tag() + "ERROR " + message);
            }

            @Override
            public void error(String message, Throwable throwable) {
                System.err.println(tag() + "ERROR " + message);
                throwable.printStackTrace(System.err);
            }
        };
    }
}
