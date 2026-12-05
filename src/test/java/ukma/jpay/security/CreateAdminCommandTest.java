package ukma.jpay.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.security.core.context.SecurityContextHolder;

import javax.sql.DataSource;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CreateAdminCommandTest {

    private static final String PASSWORD = "correct-horse-battery";

    private final UserAccountService accounts = mock(UserAccountService.class);

    @Test
    void createsAdministratorNamedAdminByDefault() {
        var terminal = new ScriptedTerminal("", PASSWORD, PASSWORD);
        when(accounts.createAdmin("admin", PASSWORD)).thenReturn("admin");

        assertThat(command(terminal).execute(false)).isEqualTo(CreateAdminCommand.OK);

        assertThat(terminal.prompts()).containsExactly(
                "Username [admin]: ", "Password (at least 12 characters): ", "Repeat password: ");
        assertThat(terminal.output()).containsExactly("Administrator 'admin' created. Log in at /login.");
    }

    @Test
    void mismatchedPasswordsChangeNothing() {
        var terminal = new ScriptedTerminal("boss", PASSWORD, PASSWORD + "x");

        assertThat(command(terminal).execute(false)).isEqualTo(CreateAdminCommand.REJECTED);

        assertThat(terminal.output()).containsExactly("Passwords do not match. Nothing was changed.");
        verifyNoInteractions(accounts);
    }

    @Test
    void rejectionFromTheRulesIsShownAndFailsTheCommand() {
        var terminal = new ScriptedTerminal("admin", "short", "short");
        when(accounts.createAdmin("admin", "short"))
                .thenThrow(new AccountOperationException("newPassword", "Use 12 to 72 characters for the password"));

        assertThat(command(terminal).execute(false)).isEqualTo(CreateAdminCommand.REJECTED);

        assertThat(terminal.output()).containsExactly(
                "Use 12 to 72 characters for the password. Nothing was changed.");
    }

    @Test
    void resetSetsNewPasswordForExistingAdministrator() {
        var terminal = new ScriptedTerminal(" Boss ", PASSWORD, PASSWORD);
        when(accounts.setAdminPassword("Boss", PASSWORD)).thenReturn("boss");

        assertThat(command(terminal).execute(true)).isEqualTo(CreateAdminCommand.OK);

        assertThat(terminal.output()).containsExactly("Password of administrator 'boss' changed.");
    }

    @Test
    void auditSeesTheConsoleAsTheActorAndTypedPasswordsAreWiped() {
        var terminal = new ScriptedTerminal("admin", PASSWORD, PASSWORD);
        AtomicReference<String> actor = new AtomicReference<>();
        when(accounts.createAdmin("admin", PASSWORD)).thenAnswer(invocation -> {
            actor.set(SecurityContextHolder.getContext().getAuthentication().getName());
            return "admin";
        });

        command(terminal).execute(false);

        assertThat(actor.get()).isEqualTo("console");
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(terminal.passwordsHandedOut()).hasSize(2)
                .allSatisfy(typed -> assertThat(new String(typed)).isEqualTo("\0".repeat(PASSWORD.length())));
    }

    @Test
    void withoutInteractiveTerminalTheCommandRefusesToRun() throws Exception {
        // Under the test runner standard input is not a terminal, so Terminal.system() finds none.
        var command = new CreateAdminCommand(accounts, mock(DataSource.class),
                new StaticListableBeanFactory().getBeanProvider(Terminal.class));

        command.run(new DefaultApplicationArguments("create-admin"));

        assertThat(command.getExitCode()).isEqualTo(CreateAdminCommand.NO_TERMINAL);
        verifyNoInteractions(accounts);
    }

    private CreateAdminCommand command(Terminal terminal) {
        return new CreateAdminCommand(accounts, mock(DataSource.class),
                new StaticListableBeanFactory(Map.of("terminal", terminal)).getBeanProvider(Terminal.class));
    }
}
