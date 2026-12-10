package ukma.jpay.payments.service;

import org.springframework.stereotype.Component;
import ukma.jpay.payments.domain.PaymentProvider;
import ukma.jpay.payments.provider.PaymentProviderClient;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * What the pages need to know about providers: their names, priority order and the currencies
 * each one accepts. Shared by the merchant and payment pages so both describe routing the same way.
 */
@Component
public class ProviderCatalog {

    private final ProviderService providerService;
    private final List<PaymentProviderClient> providerClients;

    public ProviderCatalog(ProviderService providerService, List<PaymentProviderClient> providerClients) {
        this.providerService = providerService;
        this.providerClients = List.copyOf(providerClients);
    }

    /** All providers in routing order (priority, then id). */
    public List<PaymentProvider> providers() {
        return providerService.list();
    }

    /** providerId → display name, e.g. liqpay → LiqPay. */
    public Map<String, String> names() {
        Map<String, String> names = new TreeMap<>();
        providers().forEach(provider -> names.put(provider.id(), provider.name()));
        return names;
    }

    /** Sorted currencies the provider accepts, e.g. stripe → [EUR, USD]; empty when unknown. */
    public List<String> currenciesOf(String providerId) {
        TreeSet<String> currencies = new TreeSet<>();
        providerClients.stream()
                .filter(client -> client.providerId().equals(providerId))
                .forEach(client -> currencies.addAll(client.supportedCurrencies()));
        return List.copyOf(currencies);
    }

    /** providerId → sorted currencies it accepts. */
    public Map<String, List<String>> currenciesByProvider() {
        Map<String, List<String>> result = new TreeMap<>();
        providers().forEach(provider -> result.put(provider.id(), currenciesOf(provider.id())));
        return result;
    }

    /**
     * Every currency at least one provider accepts, sorted by code, each mapped to the names
     * of the providers that accept it (e.g. UAH → [LiqPay]).
     */
    public Map<String, List<String>> currencyOptions() {
        Map<String, List<String>> options = new TreeMap<>();
        for (PaymentProvider provider : providers()) {
            for (String currency : currenciesOf(provider.id())) {
                List<String> names = options.computeIfAbsent(currency, code -> new ArrayList<>());
                if (!names.contains(provider.name())) {
                    names.add(provider.name());
                }
            }
        }
        return options;
    }

    /** The given provider ids as providers, in routing order; unknown ids are dropped. */
    public List<PaymentProvider> inRoutingOrder(Collection<String> providerIds) {
        return providers().stream()
                .filter(provider -> providerIds.contains(provider.id()))
                .toList();
    }
}
