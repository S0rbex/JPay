package ukma.jpay.security;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.ColumnDefault;

import java.util.UUID;

@Entity
@Table(name = "users")
public class UserEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, unique = true)
    private String username;

    @Column(nullable = false)
    private String password;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Role role;

    // Column defaults let ddl-auto=update add these columns to a users table that already has rows.
    @ColumnDefault("true")
    @Column(nullable = false)
    private boolean enabled = true;

    @ColumnDefault("false")
    @Column(name = "password_change_required", nullable = false)
    private boolean passwordChangeRequired;

    protected UserEntity() {
    }

    /**
     * A user who signs in with a password they chose.
     */
    public UserEntity(String username, String passwordHash, Role role) {
        this.username = username;
        this.password = passwordHash;
        this.role = role;
    }

    /**
     * A user who got a password from someone else (an administrator or the startup log) and must replace it
     * at first sign-in.
     */
    static UserEntity withTemporaryPassword(String username, String passwordHash, Role role) {
        var user = new UserEntity(username, passwordHash, role);
        user.passwordChangeRequired = true;
        return user;
    }

    void issueTemporaryPassword(String passwordHash) {
        this.password = passwordHash;
        this.passwordChangeRequired = true;
    }

    void changePassword(String passwordHash) {
        this.password = passwordHash;
        this.passwordChangeRequired = false;
    }

    void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public UUID getId() {
        return id;
    }

    public String getUsername() {
        return username;
    }

    public String getPassword() {
        return password;
    }

    public Role getRole() {
        return role;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public boolean isPasswordChangeRequired() {
        return passwordChangeRequired;
    }
}
