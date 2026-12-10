package ukma.jpay.payments.web.page;

import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import ukma.jpay.payments.domain.Merchant;
import ukma.jpay.payments.domain.PaymentProvider;
import ukma.jpay.payments.error.DuplicateMerchantEmailException;
import ukma.jpay.payments.error.MerchantCurrencyException;
import ukma.jpay.payments.service.MerchantApiKeyService;
import ukma.jpay.payments.service.MerchantService;
import ukma.jpay.payments.service.ProviderCatalog;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/merchants")
public class MerchantPageController {

    private final MerchantService merchantService;
    private final MerchantApiKeyService apiKeys;
    private final ProviderCatalog catalog;

    public MerchantPageController(MerchantService merchantService, MerchantApiKeyService apiKeys,
                                  ProviderCatalog catalog) {
        this.merchantService = merchantService;
        this.apiKeys = apiKeys;
        this.catalog = catalog;
    }

    @ModelAttribute("providers")
    public List<PaymentProvider> providers() {
        return catalog.providers();
    }

    /** providerId → display name, e.g. liqpay → LiqPay. Used for provider badges in the merchant table. */
    @ModelAttribute("providerNames")
    public Map<String, String> providerNames() {
        return catalog.names();
    }

    /** Currencies a merchant can pick as default, each with the names of the providers that accept it. */
    @ModelAttribute("currencyOptions")
    public Map<String, List<String>> currencyOptions() {
        return catalog.currencyOptions();
    }

    /** providerId → sorted currencies it accepts, e.g. stripe → [EUR, USD]. Shown on the merchant form. */
    @ModelAttribute("providerCurrencies")
    public Map<String, List<String>> providerCurrencies() {
        return catalog.currenciesByProvider();
    }

    @GetMapping
    public String list(Model model) {
        List<Merchant> merchants = merchantService.list();
        Set<String> usedProviderIds = merchants.stream()
                .flatMap(merchant -> merchant.providerIds().stream())
                .collect(Collectors.toSet());
        model.addAttribute("merchants", merchants);
        // Providers that at least one merchant routes through, in provider priority order.
        model.addAttribute("routedProviders", catalog.inRoutingOrder(usedProviderIds));
        // merchantId → visible start of its secret key; the key itself is shown only once, when it's created.
        model.addAttribute("apiKeyPrefixes", apiKeys.prefixes());
        return "merchants/list";
    }

    @GetMapping("/new")
    @PreAuthorize("hasRole('ADMIN')")
    public String createForm(Model model) {
        model.addAttribute("merchantForm", new MerchantForm());
        return "merchants/form";
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public String create(@Valid @ModelAttribute("merchantForm") MerchantForm form,
                         BindingResult bindingResult,
                         RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            return "merchants/form";
        }
        try {
            Merchant merchant = merchantService.create(form.getName(), form.getContactEmail(),
                    form.getDefaultCurrency(), form.getProviderIds());
            redirectAttributes.addFlashAttribute("message", "Merchant \"" + merchant.name() + "\" created");
            // Every merchant gets a key right away, so its site can start opening checkouts.
            redirectAttributes.addFlashAttribute("apiKey", apiKeys.issue(merchant.id()));
            redirectAttributes.addFlashAttribute("apiKeyMerchant", merchant.name());
        } catch (DuplicateMerchantEmailException exception) {
            bindingResult.rejectValue("contactEmail", "duplicate", "is already used by another merchant");
            return "merchants/form";
        } catch (MerchantCurrencyException exception) {
            bindingResult.rejectValue("providerIds", "currency", "None of these accepts " + form.getDefaultCurrency()
                    + ". Add a provider that does, or change the default currency.");
            return "merchants/form";
        }
        return "redirect:/merchants";
    }

    /** Creates a new secret key for the merchant; the old one stops working at once. */
    @PostMapping("/{merchantId}/api-key")
    @PreAuthorize("hasRole('ADMIN')")
    public String issueApiKey(@PathVariable UUID merchantId, RedirectAttributes redirectAttributes) {
        Merchant merchant = merchantService.get(merchantId);
        redirectAttributes.addFlashAttribute("apiKey", apiKeys.issue(merchantId));
        redirectAttributes.addFlashAttribute("apiKeyMerchant", merchant.name());
        return "redirect:/merchants";
    }
}
