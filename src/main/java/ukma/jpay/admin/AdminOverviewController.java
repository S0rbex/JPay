package ukma.jpay.admin;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/** The admin panel's first page: how JPay is doing right now. */
@Controller
@RequestMapping("/admin")
@PreAuthorize("hasRole('ADMIN')")
public class AdminOverviewController {

    @GetMapping
    public String overview() {
        return "admin/overview";
    }
}
