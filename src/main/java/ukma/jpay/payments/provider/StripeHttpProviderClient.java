package ukma.jpay.payments.provider;

import org.springframework.web.client.RestClient;

import java.util.Set;

class StripeHttpProviderClient extends HttpProviderClient {

    StripeHttpProviderClient(RestClient restClient) {
        super("stripe", Set.of("USD", "EUR"), restClient);
    }
}
