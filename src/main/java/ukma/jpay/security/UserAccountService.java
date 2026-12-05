package ukma.jpay.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ukma.jpay.audit.AuditAction;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Staff accounts: an administrator creates them, resets their passwords and switches them off; every user changes
 * their own password. New and reset accounts get a generated temporary password that must be replaced at first
 * sign-in, so the administrator never knows a password that is actually in use.
 */
@Service
public class UserAccountService {

    public static final int MIN_PASSWORD_LENGTH = 12;
    // BCrypt ignores everything after 72 bytes.
    public static final int MAX_PASSWORD_LENGTH = 72;

    private static final Pattern USERNAME = Pattern.compile("[a-z0-9][a-z0-9._-]{2,49}");
    private static final Logger log = LoggerFactory.getLogger(UserAccountService.class);

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final SessionRegistry sessionRegistry;

    UserAccountService(UserRepository users, PasswordEncoder passwordEncoder, SessionRegistry sessionRegistry) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.sessionRegistry = sessionRegistry;
    }

    public record UserAccount(UUID id, String username, Role role, boolean enabled, boolean passwordChangeRequired) {
    }

    /**
     * A temporary password to hand over to the account owner. It is shown once and never stored in clear text.
     */
    public record IssuedPassword(String username, String temporaryPassword) {
    }

    @Transactional(readOnly = true)
    public List<UserAccount> list() {
        return users.findAllByOrderByUsernameAsc().stream().map(UserAccountService::toAccount).toList();
    }

    @Transactional
    @AuditAction(value = "USER_CREATE", recordResult = false)
    public IssuedPassword create(String username, Role role) {
        String name = requireValidUsername(username);
        if (role == null) {
            throw new AccountOperationException("role", "Choose a role");
        }
        if (users.existsByUsername(name)) {
            throw new AccountOperationException("username", "This username is already taken");
        }
        String temporary = TemporaryPasswords.generate();
        try {
            users.saveAndFlush(UserEntity.withTemporaryPassword(name, passwordEncoder.encode(temporary), role));
        } catch (DataIntegrityViolationException race) {
            throw new AccountOperationException("username", "This username is already taken");
        }
        log.info("Created user '{}' with role {}", name, role);
        return new IssuedPassword(name, temporary);
    }

    @Transactional
    @AuditAction(value = "USER_PASSWORD_RESET", recordResult = false)
    public IssuedPassword resetPassword(UUID userId, String actingUsername) {
        UserEntity user = find(userId);
        if (user.getUsername().equals(actingUsername)) {
            throw new AccountOperationException(null, "Use \"Change password\" for your own account");
        }
        String temporary = TemporaryPasswords.generate();
        user.issueTemporaryPassword(passwordEncoder.encode(temporary));
        expireSessions(user.getUsername());
        log.info("Reset the password of user '{}'", user.getUsername());
        return new IssuedPassword(user.getUsername(), temporary);
    }

    @Transactional
    @AuditAction("USER_SET_ENABLED")
    public void setEnabled(UUID userId, boolean enabled, String actingUsername) {
        UserEntity user = find(userId);
        if (user.getUsername().equals(actingUsername)) {
            throw new AccountOperationException(null, "You cannot disable or enable your own account");
        }
        if (!enabled && user.isEnabled() && user.getRole() == Role.ROLE_ADMIN
                && users.countByRoleAndEnabledTrue(Role.ROLE_ADMIN) <= 1) {
            throw new AccountOperationException(null, "The last active administrator cannot be disabled");
        }
        user.setEnabled(enabled);
        if (!enabled) {
            expireSessions(user.getUsername());
        }
        log.info("{} user '{}'", enabled ? "Enabled" : "Disabled", user.getUsername());
    }

    /**
     * Replaces the password of an account. Works both for a signed-in user and for one whose temporary password
     * only lets them reach this step, so it always checks the current password. The answer for an unknown user,
     * a disabled one and a wrong password is the same.
     */
    @Transactional
    @AuditAction(value = "USER_PASSWORD_CHANGE", recordArguments = false)
    public void changePassword(String username, String currentPassword, String newPassword) {
        UserEntity user = users.findByUsername(normalize(username))
                .filter(UserEntity::isEnabled)
                .filter(candidate -> passwordEncoder.matches(currentPassword, candidate.getPassword()))
                .orElseThrow(() -> new AccountOperationException("currentPassword",
                        "Username or current password is incorrect"));
        requireValidPassword(newPassword);
        if (newPassword.equals(currentPassword)) {
            throw new AccountOperationException("newPassword", "The new password must differ from the current one");
        }
        user.changePassword(passwordEncoder.encode(newPassword));
        expireSessions(user.getUsername());
        log.info("User '{}' changed their password", user.getUsername());
    }

    /**
     * Creates an administrator with a password chosen by the person at the console ({@code create-admin}).
     * There is no temporary password here: the person typing it is the administrator.
     *
     * @return the stored (normalized) username
     */
    @Transactional
    @AuditAction(value = "ADMIN_CREATE", recordArguments = false)
    public String createAdmin(String username, String password) {
        String name = requireValidUsername(username);
        requireValidPassword(password);
        if (users.existsByUsername(name)) {
            throw new AccountOperationException("username",
                    "User '" + name + "' already exists; use --reset to set a new password for an administrator");
        }
        try {
            users.saveAndFlush(new UserEntity(name, passwordEncoder.encode(password), Role.ROLE_ADMIN));
        } catch (DataIntegrityViolationException race) {
            throw new AccountOperationException("username", "User '" + name + "' already exists");
        }
        log.info("Created administrator '{}' from the console", name);
        return name;
    }

    /**
     * Sets a new password for an administrator from the console ({@code create-admin --reset}), for example when
     * it was forgotten, and re-enables the account. The console runs in its own process, so web sessions and API
     * tokens already open on the server stay valid until they expire.
     *
     * @return the stored (normalized) username
     */
    @Transactional
    @AuditAction(value = "ADMIN_SET_PASSWORD", recordArguments = false)
    public String setAdminPassword(String username, String password) {
        String name = normalize(username);
        UserEntity user = users.findByUsername(name)
                .orElseThrow(() -> new AccountOperationException("username", "There is no user '" + name + "'"));
        if (user.getRole() != Role.ROLE_ADMIN) {
            throw new AccountOperationException("username", "User '" + name + "' is not an administrator");
        }
        requireValidPassword(password);
        user.changePassword(passwordEncoder.encode(password));
        user.setEnabled(true);
        expireSessions(name);
        log.info("Set a new password for administrator '{}' from the console", name);
        return name;
    }

    private static String requireValidUsername(String username) {
        String name = normalize(username);
        if (!USERNAME.matcher(name).matches()) {
            throw new AccountOperationException("username",
                    "3-50 characters: lowercase letters, digits, dot, dash or underscore; starts with a letter or digit");
        }
        return name;
    }

    private static void requireValidPassword(String password) {
        if (password == null || password.length() < MIN_PASSWORD_LENGTH || password.length() > MAX_PASSWORD_LENGTH) {
            throw new AccountOperationException("newPassword",
                    "Use %d to %d characters for the password".formatted(MIN_PASSWORD_LENGTH, MAX_PASSWORD_LENGTH));
        }
    }

    private UserEntity find(UUID userId) {
        return users.findById(userId)
                .orElseThrow(() -> new AccountOperationException(null, "User not found"));
    }

    /**
     * Ends every web session of the user; they are sent to the login page on their next request.
     * API tokens are stopped separately by {@link JwtAuthenticationFilter}, which re-checks the account.
     */
    private void expireSessions(String username) {
        sessionRegistry.getAllPrincipals().stream()
                .filter(principal -> principal instanceof UserDetails details
                        && details.getUsername().equals(username))
                .flatMap(principal -> sessionRegistry.getAllSessions(principal, false).stream())
                .forEach(SessionInformation::expireNow);
    }

    private static String normalize(String username) {
        return username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
    }

    private static UserAccount toAccount(UserEntity user) {
        return new UserAccount(user.getId(), user.getUsername(), user.getRole(), user.isEnabled(),
                user.isPasswordChangeRequired());
    }
}
