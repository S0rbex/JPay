package ukma.jpay.support;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/**
 * A {@link ChatModel} that answers from the test instead of calling a real model, and remembers every prompt it
 * got, so a test can check what reached the model (text and attached images).
 */
public class StubChatModel implements ChatModel {

    public static final String RECEIPT_JSON = """
            {"documentType": "RECEIPT", "merchantName": "Kyiv Coffee Roasters", "totalAmount": 125.50,
             "currency": "UAH", "transactionDate": "2026-11-28T09:41", "paymentMethod": "Visa card ending 4242",
             "summary": "Card payment for two coffees and a croissant.", "confidence": 0.93}
            """;

    private final List<Prompt> prompts = new CopyOnWriteArrayList<>();
    private volatile Function<Prompt, ChatResponse> behaviour = prompt -> reply(RECEIPT_JSON);

    @Override
    public ChatResponse call(Prompt prompt) {
        prompts.add(prompt);
        return behaviour.apply(prompt);
    }

    public void answer(String text) {
        behaviour = prompt -> reply(text);
    }

    public void fail(RuntimeException failure) {
        behaviour = prompt -> {
            throw failure;
        };
    }

    /** Back to answering with {@link #RECEIPT_JSON}; forgets the prompts seen so far. */
    public void reset() {
        prompts.clear();
        answer(RECEIPT_JSON);
    }

    public List<Prompt> prompts() {
        return List.copyOf(prompts);
    }

    private static ChatResponse reply(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }
}
