package ukma.jpay.security;

import java.io.Console;

/**
 * Where a console command talks to the person running it. Tests replace it with scripted answers.
 */
interface Terminal {

    String readLine(String prompt);

    /**
     * Reads without echoing what is typed. The caller should wipe the returned array after use.
     */
    char[] readPassword(String prompt);

    void println(String line);

    /**
     * The JVM's interactive console, or {@code null} when there is none (no TTY, or input is redirected).
     */
    static Terminal system() {
        Console console = System.console();
        if (console == null || !console.isTerminal()) {
            return null;
        }
        return new Terminal() {
            @Override
            public String readLine(String prompt) {
                return console.readLine("%s", prompt);
            }

            @Override
            public char[] readPassword(String prompt) {
                return console.readPassword("%s", prompt);
            }

            @Override
            public void println(String line) {
                console.printf("%s%n", line);
            }
        };
    }
}
