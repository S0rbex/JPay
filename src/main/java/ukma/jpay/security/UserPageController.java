package ukma.jpay.security;

import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.UUID;

/**
 * User management pages. Only administrators get here: the web filter chain checks {@code /admin/**}, and the
 * class-level {@code @PreAuthorize} checks again in case that rule ever changes.
 */
@Controller
@RequestMapping("/admin/users")
@PreAuthorize("hasRole('ADMIN')")
public class UserPageController {

    private final UserAccountService accounts;

    public UserPageController(UserAccountService accounts) {
        this.accounts = accounts;
    }

    @ModelAttribute("roles")
    public Role[] roles() {
        return Role.values();
    }

    @GetMapping
    public String list(Model model, Authentication authentication) {
        model.addAttribute("users", accounts.list());
        model.addAttribute("currentUsername", authentication.getName());
        return "admin/users/list";
    }

    @GetMapping("/new")
    public String createForm(Model model) {
        model.addAttribute("userForm", new UserForm());
        return "admin/users/form";
    }

    @PostMapping
    public String create(@Valid @ModelAttribute("userForm") UserForm form,
                         BindingResult bindingResult,
                         RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            return "admin/users/form";
        }
        try {
            redirectAttributes.addFlashAttribute("issued", accounts.create(form.getUsername(), form.getRole()));
        } catch (AccountOperationException exception) {
            reject(bindingResult, exception);
            return "admin/users/form";
        }
        return "redirect:/admin/users";
    }

    @PostMapping("/{userId}/reset-password")
    public String resetPassword(@PathVariable UUID userId, Authentication authentication,
                                RedirectAttributes redirectAttributes) {
        try {
            redirectAttributes.addFlashAttribute("issued", accounts.resetPassword(userId, authentication.getName()));
        } catch (AccountOperationException exception) {
            redirectAttributes.addFlashAttribute("error", exception.getMessage());
        }
        return "redirect:/admin/users";
    }

    @PostMapping("/{userId}/disable")
    public String disable(@PathVariable UUID userId, Authentication authentication,
                          RedirectAttributes redirectAttributes) {
        return setEnabled(userId, false, authentication, redirectAttributes);
    }

    @PostMapping("/{userId}/enable")
    public String enable(@PathVariable UUID userId, Authentication authentication,
                         RedirectAttributes redirectAttributes) {
        return setEnabled(userId, true, authentication, redirectAttributes);
    }

    private String setEnabled(UUID userId, boolean enabled, Authentication authentication,
                              RedirectAttributes redirectAttributes) {
        try {
            accounts.setEnabled(userId, enabled, authentication.getName());
            redirectAttributes.addFlashAttribute("message", enabled ? "User enabled" : "User disabled and signed out");
        } catch (AccountOperationException exception) {
            redirectAttributes.addFlashAttribute("error", exception.getMessage());
        }
        return "redirect:/admin/users";
    }

    private static void reject(BindingResult bindingResult, AccountOperationException exception) {
        if (exception.field() == null) {
            bindingResult.reject("account", exception.getMessage());
        } else {
            bindingResult.rejectValue(exception.field(), "account", exception.getMessage());
        }
    }
}
