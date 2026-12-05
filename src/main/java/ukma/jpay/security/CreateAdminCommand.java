package ukma.jpay.security;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.ExitCodeGenerator;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;

/**
 * {@code create-admin}: creates an administrator, or with {@code --reset} sets a new password for one.
 *
 * <p>The password is typed into the terminal without echo, so it never appears in logs, in {@code .env} or in the
 * shell history. Being able to run this on the server is the proof of authority: whoever can do that already
 * controls the system. Run it with {@code ./jpay create-admin}.
 */
@Component
@ConditionalOnProperty(name = "jpay.command", havingValue = "create-admin")
class CreateAdminCommand implements ApplicationRunner, ExitCodeGenerator {

    static final int OK = 0;
    static final int REJECTED = 1;
    static final int NO_TERMINAL = 2;
    static final int NO_SCHEMA = 3;
    static final int NO_DATABASE = 4;

    private static final String DEFAULT_USERNAME = "admin";
    // Shown in the audit log as the author of the change.
    private static final String ACTOR = "console";

    private final UserAccountService accounts;
    private final DataSource dataSource;
    private final Terminal terminal;
    private int exitCode = OK;

    CreateAdminCommand(UserAccountService accounts, DataSource dataSource, ObjectProvider<Terminal> terminal) {
        this.accounts = accounts;
        this.dataSource = dataSource;
        this.terminal = terminal.getIfAvailable(Terminal::system);
    }

    @Override
    public void run(ApplicationArguments args) {
        if (terminal == null) {
            System.err.println("create-admin asks for a password, so it needs an interactive terminal. "
                    + "Run it as: ./jpay create-admin");
            exitCode = NO_TERMINAL;
            return;
        }
        // Checked before asking for a password, so nobody types one only to hit a missing table.
        try {
            if (!schemaExists()) {
                terminal.println("The database has no JPay tables yet: the server creates them on its first start. "
                        + "Start it (docker compose up -d), then run ./jpay create-admin again.");
                exitCode = NO_SCHEMA;
                return;
            }
        } catch (SQLException unreachable) {
            terminal.println("Cannot reach the database: " + unreachable.getMessage());
            exitCode = NO_DATABASE;
            return;
        }
        exitCode = execute(args.containsOption("reset"));
    }

    /**
     * Looks the table up in the database metadata rather than querying it, so a missing table is not an error.
     */
    private boolean schemaExists() throws SQLException {
        try (Connection connection = dataSource.getConnection();
             ResultSet tables = connection.getMetaData().getTables(null, null, "users", new String[]{"TABLE"})) {
            return tables.next();
        }
    }

    int execute(boolean reset) {
        String typed = terminal.readLine("Username [" + DEFAULT_USERNAME + "]: ");
        String username = typed == null || typed.isBlank() ? DEFAULT_USERNAME : typed.strip();
        char[] password = terminal.readPassword("Password (at least " + UserAccountService.MIN_PASSWORD_LENGTH
                + " characters): ");
        char[] repeat = terminal.readPassword("Repeat password: ");
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(ACTOR, null, List.of()));
        try {
            if (password == null || !Arrays.equals(password, repeat)) {
                terminal.println("Passwords do not match. Nothing was changed.");
                return REJECTED;
            }
            if (reset) {
                String name = accounts.setAdminPassword(username, new String(password));
                terminal.println("Password of administrator '" + name + "' changed.");
            } else {
                String name = accounts.createAdmin(username, new String(password));
                terminal.println("Administrator '" + name + "' created. Log in at /login.");
            }
            return OK;
        } catch (AccountOperationException rejected) {
            terminal.println(rejected.getMessage() + ". Nothing was changed.");
            return REJECTED;
        } finally {
            SecurityContextHolder.clearContext();
            if (password != null) {
                Arrays.fill(password, '\0');
            }
            if (repeat != null) {
                Arrays.fill(repeat, '\0');
            }
        }
    }

    @Override
    public int getExitCode() {
        return exitCode;
    }
}
