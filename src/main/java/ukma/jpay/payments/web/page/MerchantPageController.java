package ukma.jpay.payments.web.page;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import ukma.jpay.payments.domain.Merchant;
import ukma.jpay.payments.service.MerchantService;
import ukma.jpay.payments.service.ProviderCatalog;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The merchants JPay routes payments for, read-only for all staff. Administrators add and change them in the admin
 * panel ({@code /admin/merchants}).
 */
@Controller
@RequestMapping("/merchants")
public class MerchantPageController {

    private final MerchantService merchantService;
    private final ProviderCatalog catalog;

    public MerchantPageController(MerchantService merchantService, ProviderCatalog catalog) {
        this.merchantService = merchantService;
        this.catalog = catalog;
    }

    @GetMapping
    public String list(Model model) {
        List<Merchant> merchants = merchantService.list();
        Set<String> usedProviderIds = merchants.stream()
                .flatMap(merchant -> merchant.providerIds().stream())
                .collect(Collectors.toSet());
        model.addAttribute("merchants", merchants);
        // providerId → display name, e.g. liqpay → LiqPay, for the provider badges.
        model.addAttribute("providerNames", catalog.names());
        // Providers that at least one merchant routes through, in provider priority order.
        model.addAttribute("routedProviders", catalog.inRoutingOrder(usedProviderIds));
        return "merchants/list";
    }
}
