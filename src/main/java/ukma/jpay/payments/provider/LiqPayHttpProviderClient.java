package ukma.jpay.payments.provider;

import org.springframework.web.client.RestClient;

import java.util.Set;

class LiqPayHttpProviderClient extends HttpProviderClient {

    LiqPayHttpProviderClient(RestClient restClient) {
        super("liqpay", Set.of("UAH", "USD"), restClient);
    }
}
