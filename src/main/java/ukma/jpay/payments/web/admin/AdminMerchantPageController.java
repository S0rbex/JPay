package ukma.jpay.payments.web.admin;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import ukma.jpay.payments.domain.Merchant;
import ukma.jpay.payments.domain.PaymentDetails;
import ukma.jpay.payments.domain.PaymentProvider;
import ukma.jpay.payments.error.DuplicateMerchantEmailException;
import ukma.jpay.payments.error.MerchantCurrencyException;
import ukma.jpay.payments.error.MerchantNotFoundException;
import ukma.jpay.payments.error.ResourceInUseException;
import ukma.jpay.payments.service.MerchantApiKeyService;
import ukma.jpay.payments.service.MerchantService;
import ukma.jpay.payments.service.PaymentService;
import ukma.jpay.payments.service.ProviderCatalog;
import ukma.jpay.payments.web.page.MerchantForm;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Merchants in the admin panel: add one, change it, give it a new API key, or remove one that has no payments.
 * Operators see the same merchants, read-only, at {@code /merchants}.
 */
@Controller
@RequestMapping("/admin/merchants")
@PreAuthorize("hasRole('ADMIN')")
public class AdminMerchantPageController {

    private static final String LIST = "redirect:/admin/merchants";

    private final MerchantService merchantService;
    private final MerchantApiKeyService apiKeys;
    private final PaymentService paymentService;
    private final ProviderCatalog catalog;

    public AdminMerchantPageController(MerchantService merchantService, MerchantApiKeyService apiKeys,
                                       PaymentService paymentService, ProviderCatalog catalog) {
        this.merchantService = merchantService;
        this.apiKeys = apiKeys;
        this.paymentService = paymentService;
        this.catalog = catalog;
    }

    @ModelAttribute("providers")
    public List<PaymentProvider> providers() {
        return catalog.providers();
    }

    /** providerId → display name, e.g. liqpay → LiqPay. */
    @ModelAttribute("providerNames")
    public Map<String, String> providerNames() {
        return catalog.names();
    }

    /** Currencies a merchant can pick as default, each with the names of the providers that accept it. */
    @ModelAttribute("currencyOptions")
    public Map<String, List<String>> currencyOptions() {
        return catalog.currencyOptions();
    }

    /** providerId → sorted currencies it accepts, e.g. stripe → [EUR, USD]. */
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
        model.addAttribute("routedProviders", catalog.inRoutingOrder(usedProviderIds));
        // merchantId → visible start of its secret key; the key itself is shown only once, when it's created.
        model.addAttribute("apiKeyPrefixes", apiKeys.prefixes());
        // A merchant with payments can't be deleted, so the page offers Delete only for those with none.
        model.addAttribute("paymentCounts", paymentService.list().stream()
                .map(PaymentDetails::merchant)
                .filter(Objects::nonNull)
                .collect(Collectors.groupingBy(PaymentDetails.MerchantSummary::id, Collectors.counting())));
        return "admin/merchants/list";
    }

    // ---------- New ----------

    @GetMapping("/new")
    public String createForm(Model model) {
        model.addAttribute("merchantForm", new MerchantForm());
        return form(model, null, null);
    }

    @PostMapping
    public String create(@Valid @ModelAttribute("merchantForm") MerchantForm form, BindingResult bindingResult,
                         Model model, RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            return form(model, null, null);
        }
        try {
            Merchant merchant = merchantService.create(form.getName(), form.getContactEmail(),
                    form.getDefaultCurrency(), form.getProviderIds());
            redirectAttributes.addFlashAttribute("message", "Merchant \"" + merchant.name() + "\" created");
            // Every merchant gets a key right away, so its site can start opening checkouts.
            redirectAttributes.addFlashAttribute("apiKey", apiKeys.issue(merchant.id()));
            redirectAttributes.addFlashAttribute("apiKeyMerchant", merchant.name());
        } catch (DuplicateMerchantEmailException | MerchantCurrencyException exception) {
            reject(bindingResult, form, exception);
            return form(model, null, null);
        }
        return LIST;
    }

    // ---------- Edit ----------

    @GetMapping("/{merchantId}/edit")
    public String editForm(@PathVariable UUID merchantId, Model model) {
        Merchant merchant = find(merchantId);
        model.addAttribute("merchantForm", MerchantForm.from(merchant));
        return form(model, merchant.id(), merchant.name());
    }

    @PostMapping("/{merchantId}")
    public String update(@PathVariable UUID merchantId,
                         @Valid @ModelAttribute("merchantForm") MerchantForm form, BindingResult bindingResult,
                         Model model, RedirectAttributes redirectAttributes) {
        Merchant current = find(merchantId);
        if (bindingResult.hasErrors()) {
            return form(model, merchantId, current.name());
        }
        try {
            Merchant saved = merchantService.update(merchantId, form.getName(), form.getContactEmail(),
                    form.getDefaultCurrency(), form.getProviderIds());
            redirectAttributes.addFlashAttribute("message", "Saved changes to " + saved.name());
        } catch (DuplicateMerchantEmailException | MerchantCurrencyException exception) {
            reject(bindingResult, form, exception);
            return form(model, merchantId, current.name());
        }
        return LIST;
    }

    // ---------- API key ----------

    /** Creates a new secret key for the merchant; the old one stops working at once. */
    @PostMapping("/{merchantId}/api-key")
    public String issueApiKey(@PathVariable UUID merchantId, RedirectAttributes redirectAttributes) {
        Merchant merchant = find(merchantId);
        redirectAttributes.addFlashAttribute("apiKey", apiKeys.issue(merchantId));
        redirectAttributes.addFlashAttribute("apiKeyMerchant", merchant.name());
        return LIST;
    }

    // ---------- Delete ----------

    @PostMapping("/{merchantId}/delete")
    public String delete(@PathVariable UUID merchantId, RedirectAttributes redirectAttributes) {
        Merchant merchant = find(merchantId);
        try {
            merchantService.delete(merchantId);
            redirectAttributes.addFlashAttribute("message", "Deleted " + merchant.name() + " and its API key");
        } catch (ResourceInUseException exception) {
            redirectAttributes.addFlashAttribute("error", merchant.name()
                    + " has payments, so it can't be deleted. Payments keep a record of who they were for.");
        }
        return LIST;
    }

    private Merchant find(UUID merchantId) {
        try {
            return merchantService.get(merchantId);
        } catch (MerchantNotFoundException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    /** The merchant form, for a new merchant ({@code merchantId == null}) or for changing one. */
    private static String form(Model model, UUID merchantId, String merchantName) {
        model.addAttribute("editing", merchantId != null);
        model.addAttribute("merchantId", merchantId);
        model.addAttribute("merchantName", merchantName);
        model.addAttribute("pageTitle", merchantId == null ? "New merchant" : "Edit " + merchantName);
        return "admin/merchants/form";
    }

    private static void reject(BindingResult bindingResult, MerchantForm form, RuntimeException exception) {
        if (exception instanceof DuplicateMerchantEmailException) {
            bindingResult.rejectValue("contactEmail", "duplicate", "is already used by another merchant");
        } else {
            bindingResult.rejectValue("providerIds", "currency", "None of these accepts " + form.getDefaultCurrency()
                    + ". Add a provider that does, or change the default currency.");
        }
    }
}
