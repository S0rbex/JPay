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
import ukma.jpay.payments.domain.Payment;
import ukma.jpay.payments.domain.PaymentDetails;
import ukma.jpay.payments.domain.PaymentProvider;
import ukma.jpay.payments.error.ProviderNotFoundException;
import ukma.jpay.payments.error.ResourceInUseException;
import ukma.jpay.payments.service.MerchantService;
import ukma.jpay.payments.service.PaymentService;
import ukma.jpay.payments.service.ProviderCatalog;
import ukma.jpay.payments.service.ProviderService;
import ukma.jpay.payments.web.page.PageUi;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Providers in the admin panel: their names and the order JPay tries them in. The providers themselves are built
 * into JPay (each needs code that talks to it), so new ones are added in code, not here; only a provider row
 * without such code, created through the API, can be deleted.
 */
@Controller
@RequestMapping("/admin/providers")
@PreAuthorize("hasRole('ADMIN')")
public class AdminProviderPageController {

    private static final String LIST = "redirect:/admin/providers";

    private final ProviderService providerService;
    private final ProviderCatalog catalog;
    private final MerchantService merchantService;
    private final PaymentService paymentService;
    private final PageUi ui;

    public AdminProviderPageController(ProviderService providerService, ProviderCatalog catalog,
                                       MerchantService merchantService, PaymentService paymentService, PageUi ui) {
        this.providerService = providerService;
        this.catalog = catalog;
        this.merchantService = merchantService;
        this.paymentService = paymentService;
        this.ui = ui;
    }

    @GetMapping
    public String list(Model model) {
        List<PaymentProvider> providers = catalog.providers();
        List<Merchant> merchants = merchantService.list();
        model.addAttribute("providers", providers);
        model.addAttribute("currencies", catalog.currenciesByProvider());
        model.addAttribute("connected", connected(providers));
        model.addAttribute("merchantCounts", providers.stream().collect(Collectors.toMap(PaymentProvider::id,
                provider -> merchants.stream().filter(m -> m.providerIds().contains(provider.id())).count())));
        model.addAttribute("paymentCounts", paymentService.list().stream()
                .map(PaymentDetails::payment)
                .collect(Collectors.groupingBy(Payment::providerId, Collectors.counting())));
        return "admin/providers/list";
    }

    @GetMapping("/{providerId}/edit")
    public String editForm(@PathVariable String providerId, Model model) {
        PaymentProvider provider = find(providerId);
        model.addAttribute("providerForm", ProviderForm.from(provider));
        return form(model, provider);
    }

    @PostMapping("/{providerId}")
    public String update(@PathVariable String providerId,
                         @Valid @ModelAttribute("providerForm") ProviderForm form, BindingResult bindingResult,
                         Model model, RedirectAttributes redirectAttributes) {
        PaymentProvider provider = find(providerId);
        if (bindingResult.hasErrors()) {
            return form(model, provider);
        }
        PaymentProvider saved = providerService.update(providerId, form.getName().strip(), form.getPriority());
        int place = catalog.providers().stream().map(PaymentProvider::id).toList().indexOf(saved.id()) + 1;
        redirectAttributes.addFlashAttribute("message",
                "Saved " + saved.name() + ". JPay now tries it " + ui.ordinal(place) + ".");
        return LIST;
    }

    @PostMapping("/{providerId}/delete")
    public String delete(@PathVariable String providerId, RedirectAttributes redirectAttributes) {
        PaymentProvider provider = find(providerId);
        if (connected(List.of(provider)).contains(provider.id())) {
            redirectAttributes.addFlashAttribute("error", provider.name() + " is built into JPay, so it can't be "
                    + "deleted. You can rename it or change its place in the order.");
            return LIST;
        }
        try {
            providerService.delete(providerId);
            redirectAttributes.addFlashAttribute("message", "Deleted " + provider.name());
        } catch (ResourceInUseException exception) {
            redirectAttributes.addFlashAttribute("error",
                    provider.name() + " is still used by merchants or payments, so it can't be deleted.");
        }
        return LIST;
    }

    /** Providers JPay has code for: the ones that accept at least one currency. */
    private Set<String> connected(List<PaymentProvider> providers) {
        Map<String, List<String>> currencies = providers.stream()
                .collect(Collectors.toMap(PaymentProvider::id, provider -> catalog.currenciesOf(provider.id())));
        return currencies.entrySet().stream()
                .filter(entry -> !entry.getValue().isEmpty())
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
    }

    private PaymentProvider find(String providerId) {
        try {
            return providerService.get(providerId);
        } catch (ProviderNotFoundException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    private String form(Model model, PaymentProvider provider) {
        model.addAttribute("provider", provider);
        model.addAttribute("pageTitle", "Edit " + provider.name());
        // The others, so the form can say where the new number puts this provider.
        model.addAttribute("others", catalog.providers().stream()
                .filter(other -> !other.id().equals(provider.id()))
                .toList());
        return "admin/providers/form";
    }
}
