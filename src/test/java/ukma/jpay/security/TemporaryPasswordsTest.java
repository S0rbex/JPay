package ukma.jpay.security;

import org.junit.jupiter.api.RepeatedTest;
import ukma.jpay.common.logging.SensitiveDataMasker;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class TemporaryPasswordsTest {

    @RepeatedTest(50)
    void mixesCharacterClassesWithoutLookAlikesAndSurvivesLogMasking() {
        String password = TemporaryPasswords.generate();

        assertThat(password).hasSize(TemporaryPasswords.LENGTH)
                .matches(".*[A-Z].*").matches(".*[a-z].*").matches(".*[2-9].*")
                .doesNotContainAnyWhitespaces()
                .matches("[^0O1lI]+");
        // The bootstrap administrator's code is printed to the log; the masker must not hide it.
        String line = "one-time sign-in code " + password + " - it only lets you choose a new one";
        assertThat(SensitiveDataMasker.mask(line)).isEqualTo(line);
    }

    @RepeatedTest(5)
    void doesNotRepeat() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            seen.add(TemporaryPasswords.generate());
        }
        assertThat(seen).hasSize(200);
    }
}
