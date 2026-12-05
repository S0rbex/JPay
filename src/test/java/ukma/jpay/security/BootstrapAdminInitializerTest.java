package ukma.jpay.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.password.NoOpPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BootstrapAdminInitializerTest {

    @SuppressWarnings("deprecation")
    private final PasswordEncoder encoder = NoOpPasswordEncoder.getInstance();
    private UserRepository users;

    @BeforeEach
    void setUp() {
        users = mock(UserRepository.class);
    }

    @Test
    void firstStartCreatesAdminWithOneTimePassword() {
        when(users.countByRoleAndEnabledTrue(Role.ROLE_ADMIN)).thenReturn(0L);

        new BootstrapAdminInitializer(users, encoder, "Admin", "").run(null);

        UserEntity admin = savedUser();
        assertThat(admin.getUsername()).isEqualTo("admin");
        assertThat(admin.getRole()).isEqualTo(Role.ROLE_ADMIN);
        assertThat(admin.isPasswordChangeRequired()).isTrue();
        assertThat(admin.getPassword()).hasSize(TemporaryPasswords.LENGTH);
    }

    @Test
    void fixedPasswordIsUsedAsIsForTestsAndDemos() {
        when(users.countByRoleAndEnabledTrue(Role.ROLE_ADMIN)).thenReturn(0L);

        new BootstrapAdminInitializer(users, encoder, "admin", "admin123").run(null);

        UserEntity admin = savedUser();
        assertThat(admin.getPassword()).isEqualTo("admin123");
        assertThat(admin.isPasswordChangeRequired()).isFalse();
    }

    @Test
    void existingActiveAdminMeansNothingIsCreated() {
        when(users.countByRoleAndEnabledTrue(Role.ROLE_ADMIN)).thenReturn(1L);

        new BootstrapAdminInitializer(users, encoder, "admin", "").run(null);

        verify(users, never()).save(any());
    }

    @Test
    void takenUsernameIsNotOverwritten() {
        when(users.countByRoleAndEnabledTrue(Role.ROLE_ADMIN)).thenReturn(0L);
        when(users.existsByUsername("admin")).thenReturn(true);

        new BootstrapAdminInitializer(users, encoder, "admin", "").run(null);

        verify(users, never()).save(any());
    }

    private UserEntity savedUser() {
        ArgumentCaptor<UserEntity> captor = ArgumentCaptor.forClass(UserEntity.class);
        verify(users).save(captor.capture());
        return captor.getValue();
    }
}
