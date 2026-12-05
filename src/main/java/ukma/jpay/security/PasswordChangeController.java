package ukma.jpay.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Lets a user replace their password. Open to everyone because a person holding a temporary password cannot sign
 * in yet; the current password is always required. A signed-in user can only change their own password.
 */
@Controller
@RequestMapping("/password/change")
public class PasswordChangeController {

    private final UserAccountService accounts;

    public PasswordChangeController(UserAccountService accounts) {
        this.accounts = accounts;
    }

    @GetMapping
    public String form(@RequestParam(required = false) String username,
                       @ModelAttribute("passwordForm") PasswordChangeForm form) {
        String signedIn = signedInUsername();
        form.setUsername(signedIn != null ? signedIn : username);
        return "password/change";
    }

    @PostMapping
    public String change(@Valid @ModelAttribute("passwordForm") PasswordChangeForm form,
                         BindingResult bindingResult,
                         HttpServletRequest request,
                         HttpServletResponse response) {
        String signedIn = signedInUsername();
        if (signedIn != null) {
            form.setUsername(signedIn);
        }
        if (!bindingResult.hasFieldErrors("confirmPassword") && form.getConfirmPassword() != null
                && !form.getConfirmPassword().equals(form.getNewPassword())) {
            bindingResult.rejectValue("confirmPassword", "mismatch", "Does not match the new password");
        }
        if (bindingResult.hasErrors()) {
            return "password/change";
        }
        try {
            accounts.changePassword(form.getUsername(), form.getCurrentPassword(), form.getNewPassword());
        } catch (AccountOperationException exception) {
            bindingResult.rejectValue(exception.field(), "account", exception.getMessage());
            return "password/change";
        }
        if (signedIn != null) {
            // The old session belongs to the old password: sign out and let the user sign in with the new one.
            new SecurityContextLogoutHandler().logout(request, response,
                    SecurityContextHolder.getContext().getAuthentication());
        }
        return "redirect:/login?passwordChanged";
    }

    private static String signedInUsername() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            return null;
        }
        return authentication.getName();
    }
}
