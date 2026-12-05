package ukma.jpay.security;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class LoginPageController {

    private final UserRepository users;

    public LoginPageController(UserRepository users) {
        this.users = users;
    }

    /**
     * Until the first administrator exists nobody can log in, so the page says how to create one.
     */
    @GetMapping("/login")
    public String login(Model model) {
        model.addAttribute("needsAdmin", users.countByRoleAndEnabledTrue(Role.ROLE_ADMIN) == 0);
        return "login";
    }
}
