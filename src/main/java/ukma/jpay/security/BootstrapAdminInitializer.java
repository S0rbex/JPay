package ukma.jpay.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Deals with a database that has no enabled administrator when the server starts.
 *
 * <p>In production the first administrator is created on the server with {@code ./jpay create-admin}, which asks
 * for the password in the terminal. Here the server only reminds about that; the login page shows the same hint.
 * No password is ever generated or written to the log.
 *
 * <p>Tests and local demos set {@code jpay.security.bootstrap-admin.password} to get a ready administrator
 * instead. Production leaves it empty.
 */
@Component
@ConditionalOnWebApplication
class BootstrapAdminInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(BootstrapAdminInitializer.class);

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final String username;
    private final String fixedPassword;

    BootstrapAdminInitializer(UserRepository users,
                              PasswordEncoder passwordEncoder,
                              @Value("${jpay.security.bootstrap-admin.username:admin}") String username,
                              @Value("${jpay.security.bootstrap-admin.password:}") String fixedPassword) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.username = username.trim().toLowerCase(Locale.ROOT);
        this.fixedPassword = fixedPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (users.countByRoleAndEnabledTrue(Role.ROLE_ADMIN) > 0) {
            return;
        }
        if (fixedPassword.isBlank()) {
            log.warn("No administrator yet. Create one on the server with: ./jpay create-admin");
            return;
        }
        if (users.existsByUsername(username)) {
            log.error("No enabled administrator exists and the username '{}' is already taken. "
                    + "Set jpay.security.bootstrap-admin.username to a free name, or use ./jpay create-admin.", username);
            return;
        }
        try {
            users.save(new UserEntity(username, passwordEncoder.encode(fixedPassword), Role.ROLE_ADMIN));
            log.warn("Created administrator '{}' with the fixed password from configuration "
                    + "(jpay.security.bootstrap-admin.password); for tests and demos only.", username);
        } catch (DataIntegrityViolationException alreadyCreated) {
            // Another instance sharing the database created the administrator at the same moment.
            log.info("Administrator '{}' was created by another instance", username);
        }
    }
}
