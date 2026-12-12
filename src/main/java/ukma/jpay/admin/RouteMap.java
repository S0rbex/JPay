package ukma.jpay.admin;

import ukma.jpay.payments.domain.Merchant;
import ukma.jpay.payments.domain.PaymentProvider;

import java.util.ArrayList;
import java.util.List;

/**
 * The Overview's routing diagram, drawn like the logo: merchants on the left wire into the "J" hub, which branches
 * to the providers in the order JPay tries them. Positions are worked out here, in SVG units, so the template only
 * places what it's given and the layout can be tested.
 *
 * @param moreY y of the "+N more" line under the merchants, or 0 when every merchant is drawn
 */
public record RouteMap(int width, int height, Hub hub, List<MerchantNode> merchants, int hiddenMerchants, int moreY,
                       List<ProviderNode> providers) {

    static final int WIDTH = 604;
    static final int ROW = 72;
    static final int PAD = 24;
    static final int MAX_MERCHANTS = 6;
    private static final int HUB_X = 282;
    private static final int HUB_RADIUS = 34;
    /**
     * Where the merchants' wires start. Their labels start at x = 48, so a name has about 145 units: enough for the
     * 18 characters the template allows ("Mountain Warehouse" is 141 wide).
     */
    private static final int WIRE_X = 196;

    /** The "J" node in the middle. */
    public record Hub(int x, int y, int r) {
    }

    /** A merchant on the left, with the wire from it to the hub. */
    public record MerchantNode(String name, String currency, List<String> providerIds, int y, String wire) {
    }

    /** A provider on the right, {@code rank} 1 being the one JPay tries first, with the wire from the hub to it. */
    public record ProviderNode(String id, String name, int rank, int y, String wire) {
    }

    /** Lays out {@code merchants} (at most six drawn) and {@code providers} (in routing order). */
    public static RouteMap of(List<Merchant> merchants, List<PaymentProvider> providers) {
        List<Merchant> shown = merchants.stream().limit(MAX_MERCHANTS).toList();
        int hidden = merchants.size() - shown.size();
        int leftRows = shown.size() + (hidden > 0 ? 1 : 0);
        int height = Math.max(Math.max(leftRows, providers.size()), 2) * ROW + 2 * PAD;
        int hubY = height / 2;

        int leftStart = columnStart(height, leftRows);
        List<MerchantNode> merchantNodes = new ArrayList<>();
        for (int i = 0; i < shown.size(); i++) {
            Merchant merchant = shown.get(i);
            int y = leftStart + i * ROW + ROW / 2;
            merchantNodes.add(new MerchantNode(merchant.name(), merchant.defaultCurrency(), merchant.providerIds(), y,
                    "M%d %d H202 C226 %d 220 %d 244 %d H248".formatted(WIRE_X, y, y, hubY, hubY)));
        }
        int moreY = hidden > 0 ? leftStart + shown.size() * ROW + ROW / 2 : 0;

        int rightStart = columnStart(height, providers.size());
        List<ProviderNode> providerNodes = new ArrayList<>();
        for (int i = 0; i < providers.size(); i++) {
            PaymentProvider provider = providers.get(i);
            int y = rightStart + i * ROW + ROW / 2;
            providerNodes.add(new ProviderNode(provider.id(), provider.name(), i + 1, y,
                    "M316 %d H328 C358 %d 348 %d 378 %d H384".formatted(hubY, hubY, y, y)));
        }
        return new RouteMap(WIDTH, height, new Hub(HUB_X, hubY, HUB_RADIUS), List.copyOf(merchantNodes), hidden,
                moreY, List.copyOf(providerNodes));
    }

    /** Where a column of {@code rows} rows starts so that it sits in the middle of the diagram. */
    private static int columnStart(int height, int rows) {
        return (height - rows * ROW) / 2;
    }
}
