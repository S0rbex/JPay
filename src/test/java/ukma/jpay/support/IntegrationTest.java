package ukma.jpay.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Full application on a random port against PostgreSQL in a container, with three known accounts:
 * {@code admin/admin123}, {@code operator/operator123} and {@code viewer/viewer123}, and a
 * {@link StubChatModel} instead of the real AI model.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.sql.init.mode=always",
                "jpay.security.bootstrap-admin.password=" + TestUsers.ADMIN_PASSWORD,
                "spring.ai.model.chat=none"
        }
)
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestUsers.class, StubChatModelConfiguration.class})
public @interface IntegrationTest {
}
