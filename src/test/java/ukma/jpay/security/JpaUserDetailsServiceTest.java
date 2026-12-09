package ukma.jpay.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JpaUserDetailsServiceTest {

    private UserRepository userRepository;
    private JpaUserDetailsService userDetailsService;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        userDetailsService = new JpaUserDetailsService(userRepository);
    }

    @Test
    void loadUserByUsernameSuccess() {
        UserEntity user = new UserEntity("john", "encoded-pass", Role.ROLE_OPERATOR);
        when(userRepository.findByUsername("john")).thenReturn(Optional.of(user));

        UserDetails userDetails = userDetailsService.loadUserByUsername(" John ");

        assertThat(userDetails.getUsername()).isEqualTo("john");
        assertThat(userDetails.getPassword()).isEqualTo("encoded-pass");
        assertThat(userDetails.getAuthorities()).extracting("authority").containsExactly("ROLE_OPERATOR");
        assertThat(userDetails.isEnabled()).isTrue();
        assertThat(userDetails.isCredentialsNonExpired()).isTrue();
    }

    @Test
    void disabledAccountAndTemporaryPasswordAreReportedToSpringSecurity() {
        UserEntity disabled = new UserEntity("gone", "hash", Role.ROLE_OPERATOR);
        disabled.setEnabled(false);
        UserEntity temporary = UserEntity.withTemporaryPassword("fresh", "hash", Role.ROLE_OPERATOR);
        when(userRepository.findByUsername("gone")).thenReturn(Optional.of(disabled));
        when(userRepository.findByUsername("fresh")).thenReturn(Optional.of(temporary));

        assertThat(userDetailsService.loadUserByUsername("gone").isEnabled()).isFalse();
        assertThat(userDetailsService.loadUserByUsername("fresh").isCredentialsNonExpired()).isFalse();
    }

    @Test
    void loadUserByUsernameNotFoundThrowsException() {
        when(userRepository.findByUsername("unknown")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> userDetailsService.loadUserByUsername("unknown"))
                .isInstanceOf(UsernameNotFoundException.class)
                .hasMessageContaining("unknown");
    }
}
