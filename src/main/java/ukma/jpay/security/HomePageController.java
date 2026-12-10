package ukma.jpay.security;

import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** The logo links to {@code /}: administrators go to the admin panel, operators to the payments log. */
@Controller
public class HomePageController {

    @GetMapping("/")
    public String home(Authentication authentication) {
        return "redirect:" + RoleBasedLoginSuccessHandler.landingFor(authentication);
    }
}
