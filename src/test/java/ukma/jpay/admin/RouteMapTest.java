package ukma.jpay.admin;

import org.junit.jupiter.api.Test;
import ukma.jpay.payments.domain.Merchant;
import ukma.jpay.payments.domain.PaymentProvider;

import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class RouteMapTest {

    private static final PaymentProvider STRIPE = new PaymentProvider("stripe", "Stripe", 1);
    private static final PaymentProvider LIQPAY = new PaymentProvider("liqpay", "LiqPay", 2);

    @Test
    void twoMerchantsAndTwoProviders() {
        RouteMap map = RouteMap.of(List.of(merchant("Deep Stack Casino"), merchant("Demo Books")),
                List.of(STRIPE, LIQPAY));

        assertThat(map.width()).isEqualTo(572);
        assertThat(map.height()).isEqualTo(192);
        assertThat(map.hub().y()).isEqualTo(96);
        assertThat(map.merchants()).extracting(RouteMap.MerchantNode::y).containsExactly(60, 132);
        assertThat(map.providers()).extracting(RouteMap.ProviderNode::y).containsExactly(60, 132);
        assertThat(map.merchants().getFirst().wire()).isEqualTo("M160 60 H170 C194 60 188 96 212 96 H216");
        assertThat(map.providers().getLast().wire()).isEqualTo("M284 96 H296 C326 96 316 132 346 132 H352");
        assertThat(map.providers()).extracting(RouteMap.ProviderNode::rank).containsExactly(1, 2);
        assertThat(map.hiddenMerchants()).isZero();
    }

    @Test
    void theShorterColumnIsCentred() {
        RouteMap map = RouteMap.of(List.of(merchant("A"), merchant("B"), merchant("C")), List.of(STRIPE));

        assertThat(map.height()).isEqualTo(264);
        assertThat(map.merchants()).extracting(RouteMap.MerchantNode::y).containsExactly(60, 132, 204);
        assertThat(map.providers()).extracting(RouteMap.ProviderNode::y).containsExactly(132);
        assertThat(map.hub().y()).isEqualTo(132);
    }

    @Test
    void moreThanSixMerchantsAreCountedNotDrawn() {
        List<Merchant> eight = IntStream.range(0, 8).mapToObj(i -> merchant("Shop " + i)).toList();

        RouteMap map = RouteMap.of(eight, List.of(STRIPE, LIQPAY));

        assertThat(map.merchants()).hasSize(6);
        assertThat(map.hiddenMerchants()).isEqualTo(2);
        // The "+2 more" line takes the seventh row.
        assertThat(map.height()).isEqualTo(7 * 72 + 48);
        assertThat(map.moreY()).isEqualTo(24 + 6 * 72 + 36);
    }

    @Test
    void noMerchantsStillDrawsTheProviders() {
        RouteMap map = RouteMap.of(List.of(), List.of(STRIPE, LIQPAY));

        assertThat(map.height()).isEqualTo(192);
        assertThat(map.merchants()).isEmpty();
        assertThat(map.providers()).hasSize(2);
    }

    private static Merchant merchant(String name) {
        return new Merchant(UUID.randomUUID(), name, name.toLowerCase().replace(' ', '-') + "@example.com", "USD",
                List.of("stripe"));
    }
}
