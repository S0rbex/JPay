package ukma.jpay.e2e.ui.pages;

import com.microsoft.playwright.Page;

import java.util.regex.Pattern;

public class LoginPage {

    private final Page page;
    private final String baseUrl;

    public LoginPage(Page page, String baseUrl) {
        this.page = page;
        this.baseUrl = baseUrl;
    }

    public LoginPage open() {
        page.navigate(baseUrl + "/login");
        return this;
    }

    /**
     * Signs in and waits for the landing page: the admin panel for administrators, Payments for operators.
     * Then opens Merchants.
     */
    public MerchantListPage loginAs(String username, String password) {
        page.locator("input[name=username]").fill(username);
        page.locator("input[name=password]").fill(password);
        page.locator("main button[type=submit]").click();
        page.waitForURL(Pattern.compile(Pattern.quote(baseUrl) + "/(admin|payments)$"));
        page.navigate(baseUrl + "/merchants");
        return new MerchantListPage(page, baseUrl);
    }
}
