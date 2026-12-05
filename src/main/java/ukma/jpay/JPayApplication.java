package ukma.jpay;

import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.scheduling.annotation.EnableAsync;

import java.util.Arrays;
import java.util.stream.Stream;

@EnableAsync
@SpringBootApplication
public class JPayApplication {

    /**
     * One-off console commands: {@code java -jar app.jar create-admin}, or {@code ./jpay create-admin} with Docker.
     */
    public static final String CREATE_ADMIN = "create-admin";

    public static void main(String[] args) {
        if (args.length > 0 && CREATE_ADMIN.equals(args[0])) {
            try {
                System.exit(SpringApplication.exit(runCommand(args)));
            } catch (RuntimeException failure) {
                // Spring has already logged the details; end with the one line a person needs.
                System.err.println(args[0] + " failed: " + NestedExceptionUtils.getMostSpecificCause(failure).getMessage());
                System.exit(1);
            }
        }
        SpringApplication.run(JPayApplication.class, args);
    }

    /**
     * Starts the application as a one-off command instead of a server: no web server, no background jobs and no
     * schema changes, with quiet logs so the command's own prompts stay readable. The command is the bean that
     * matches {@code jpay.command}; it runs once the context is up, and its exit code becomes the process's.
     *
     * <p>The overrides are passed as command-line arguments so they win over environment variables: a server
     * configured with {@code ddl-auto=create-drop} must not have its tables dropped by a command.
     */
    public static ConfigurableApplicationContext runCommand(String[] args,
                                                            ApplicationContextInitializer<?>... initializers) {
        String[] withOverrides = Stream.concat(Arrays.stream(args), Stream.of(
                "--jpay.command=" + args[0],
                "--spring.jpa.hibernate.ddl-auto=none",
                "--spring.sql.init.mode=never",
                "--spring.jpa.show-sql=false",
                // Don't connect while starting: the command's own first query reports an unreachable database
                // in one clear line instead of a Hibernate boot failure.
                "--spring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=false",
                "--spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
                "--logging.level.com.zaxxer.hikari=OFF",
                // Without metadata access the dialect has to be named; Hibernate's advice to drop it doesn't apply.
                "--logging.level.org.hibernate.orm.deprecation=ERROR",
                "--spring.main.log-startup-info=false",
                "--logging.level.root=WARN"
        )).toArray(String[]::new);
        return new SpringApplicationBuilder(JPayApplication.class)
                .web(WebApplicationType.NONE)
                .bannerMode(Banner.Mode.OFF)
                .initializers(initializers)
                .run(withOverrides);
    }
}
