package ukma.jpay.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * Replaces the real model in integration tests ({@code spring.ai.model.chat=none} turns the Anthropic one off),
 * so no test sends anything to an external API.
 */
@TestConfiguration(proxyBeanMethods = false)
public class StubChatModelConfiguration {

    @Bean
    StubChatModel stubChatModel() {
        return new StubChatModel();
    }
}
