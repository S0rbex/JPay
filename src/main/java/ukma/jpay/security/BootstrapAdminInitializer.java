package ukma.jpay.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Makes sure the system can always be administered, without keeping an administrator password in configuration.
 *
 * <p>When the database has no enabled administrator (first start), this creates one. By default it gets a random
 * one-time password, written once to the startup log; it works only for setting a new password at
 * {@code /password/change}. All other accounts are then created by that administrator in the web interface.
 *
 * <p>{@code jpay.security.bootstrap-admin.password} sets a fixed password instead. It is meant for tests and local
 * demos only; production leaves it empty.
 */
@Component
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
        if (users.existsByUsername(username)) {
            log.error("No enabled administrator exists and the username '{}' is already taken. "
                    + "Set jpay.security.bootstrap-admin.username to a free name and restart.", username);
            return;
        }
        try {
            if (fixedPassword.isBlank()) {
                String oneTime = TemporaryPasswords.generate();
                users.save(UserEntity.withTemporaryPassword(username, passwordEncoder.encode(oneTime), Role.ROLE_ADMIN));
                log.warn("No administrator found. Created '{}' with one-time sign-in code {} - "
                        + "it only lets you choose a new one at /password/change.", username, oneTime);
            } else {
                users.save(new UserEntity(username, passwordEncoder.encode(fixedPassword), Role.ROLE_ADMIN));
                log.warn("Created administrator '{}' with the fixed password from configuration "
                        + "(jpay.security.bootstrap-admin.password); do not use this in production.", username);
            }
        } catch (DataIntegrityViolationException alreadyCreated) {
            // Another instance sharing the database created the administrator at the same moment.
            log.info("Administrator '{}' was created by another instance", username);
        }
    }
}
