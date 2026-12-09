package ukma.jpay.support;

import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.crypto.password.PasswordEncoder;
import ukma.jpay.security.Role;
import ukma.jpay.security.UserEntity;
import ukma.jpay.security.UserRepository;

/**
 * Staff accounts for tests. The administrator comes from the application's bootstrap with a fixed password set in
 * {@link IntegrationTest}; the operator is created here, the way an administrator would.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestUsers {

    public static final String ADMIN_PASSWORD = "admin123";
    public static final String OPERATOR_PASSWORD = "operator123";

    @Bean
    ApplicationRunner testUsersRunner(UserRepository users, PasswordEncoder passwordEncoder) {
        return args -> {
            if (!users.existsByUsername("operator")) {
                users.save(new UserEntity("operator", passwordEncoder.encode(OPERATOR_PASSWORD), Role.ROLE_OPERATOR));
            }
        };
    }
}
