package ukma.jpay.security;

import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import ukma.jpay.JPayApplication;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code create-admin} the way it runs on a server: the real {@link JPayApplication#runCommand} against a real
 * PostgreSQL that a real server created the schema in.
 */
@Testcontainers
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class CreateAdminCommandIT {

    @Container
    static final PostgreSQLContainer DB = new PostgreSQLContainer("postgres:17-alpine");

    private static final String FIRST_PASSWORD = "first-long-password";
    private static final String NEW_PASSWORD = "second-long-password";

    @Test
    @Order(0)
    void beforeTheServerEverRanTheCommandStopsBeforeAskingForAPassword() {
        // No answers scripted: a prompt would fail the test.
        var terminal = new ScriptedTerminal();

        assertThat(SpringApplication.exit(runCommand(terminal, "create-admin"))).isEqualTo(CreateAdminCommand.NO_SCHEMA);

        assertThat(terminal.prompts()).isEmpty();
        assertThat(terminal.output()).singleElement().asString()
                .startsWith("The database has no JPay tables yet");
    }

    @Test
    @Order(1)
    void withoutAdministratorTheLoginPageSaysHowToCreateOne() throws Exception {
        try (var server = startServer()) {
            assertThat(get(server, "/login")).contains("No administrator yet").contains("./jpay create-admin");
        }
    }

    @Test
    @Order(2)
    void commandCreatesAdministratorWithoutStartingServerJobsOrTouchingSchema() throws Exception {
        var terminal = new ScriptedTerminal("", FIRST_PASSWORD, FIRST_PASSWORD);
        ConfigurableApplicationContext command = runCommand(terminal, "create-admin");

        assertThat(command).isNotInstanceOf(WebServerApplicationContext.class);
        assertThat(command.getBeansOfType(ScheduledAnnotationBeanPostProcessor.class)).isEmpty();
        assertThat(SpringApplication.exit(command)).isZero();
        assertThat(terminal.output()).containsExactly("Administrator 'admin' created. Log in at /login.");

        // The default configuration says ddl-auto=create-drop; a command must leave the tables alone.
        assertThat(storedPasswordOf("admin")).satisfies(hash ->
                assertThat(new BCryptPasswordEncoder().matches(FIRST_PASSWORD, hash)).isTrue());
        assertThat(rowCount("payment_providers")).isEqualTo(2);
    }

    @Test
    @Order(3)
    void secondCreateIsRejectedAndResetSetsNewPassword() throws Exception {
        var duplicate = new ScriptedTerminal("admin", NEW_PASSWORD, NEW_PASSWORD);
        assertThat(SpringApplication.exit(runCommand(duplicate, "create-admin"))).isEqualTo(CreateAdminCommand.REJECTED);
        assertThat(duplicate.output()).singleElement().asString().contains("already exists");

        var reset = new ScriptedTerminal("admin", NEW_PASSWORD, NEW_PASSWORD);
        assertThat(SpringApplication.exit(runCommand(reset, "create-admin", "--reset"))).isZero();

        String hash = storedPasswordOf("admin");
        assertThat(new BCryptPasswordEncoder().matches(NEW_PASSWORD, hash)).isTrue();
        assertThat(new BCryptPasswordEncoder().matches(FIRST_PASSWORD, hash)).isFalse();
    }

    @Test
    @Order(4)
    void serverAcceptsTheAdministratorCreatedOnTheConsole() throws Exception {
        try (var server = startServer()) {
            assertThat(get(server, "/login")).doesNotContain("No administrator yet");
            HttpResponse<String> login = HttpClient.newHttpClient().send(
                    HttpRequest.newBuilder(uri(server, "/api/v1/auth/login"))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(
                                    "{\"username\": \"admin\", \"password\": \"" + NEW_PASSWORD + "\"}"))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(login.statusCode()).isEqualTo(200);
            assertThat(login.body()).contains("token");
        }
    }

    private static ConfigurableApplicationContext startServer() {
        return new SpringApplicationBuilder(JPayApplication.class)
                .run(withDatabase("--server.port=0", "--spring.jpa.hibernate.ddl-auto=update",
                        "--spring.jpa.show-sql=false", "--jpay.scheduling.initial-delay=PT1H"));
    }

    private static ConfigurableApplicationContext runCommand(Terminal terminal, String... args) {
        ApplicationContextInitializer<ConfigurableApplicationContext> scriptedTerminal =
                context -> context.getBeanFactory().registerSingleton("terminal", terminal);
        return JPayApplication.runCommand(withDatabase(args), scriptedTerminal);
    }

    private static String[] withDatabase(String... args) {
        return Stream.concat(Stream.of(args), Stream.of(
                "--spring.datasource.url=" + DB.getJdbcUrl(),
                "--spring.datasource.username=" + DB.getUsername(),
                "--spring.datasource.password=" + DB.getPassword())).toArray(String[]::new);
    }

    private static String get(ConfigurableApplicationContext server, String path) throws Exception {
        return HttpClient.newHttpClient()
                .send(HttpRequest.newBuilder(uri(server, path)).build(), HttpResponse.BodyHandlers.ofString())
                .body();
    }

    private static URI uri(ConfigurableApplicationContext server, String path) {
        int port = ((WebServerApplicationContext) server).getWebServer().getPort();
        return URI.create("http://localhost:" + port + path);
    }

    private static String storedPasswordOf(String username) throws Exception {
        try (var connection = DriverManager.getConnection(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword());
             var statement = connection.prepareStatement(
                     "SELECT password FROM users WHERE username = ? AND role = 'ROLE_ADMIN' AND enabled")) {
            statement.setString(1, username);
            try (ResultSet rows = statement.executeQuery()) {
                assertThat(rows.next()).as("administrator %s exists", username).isTrue();
                return rows.getString(1);
            }
        }
    }

    private static long rowCount(String table) throws Exception {
        try (var connection = DriverManager.getConnection(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword());
             var rows = connection.createStatement().executeQuery("SELECT count(*) FROM " + table)) {
            rows.next();
            return rows.getLong(1);
        }
    }
}
