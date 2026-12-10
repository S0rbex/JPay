package ukma.jpay.e2e.ui.pages;

import com.microsoft.playwright.Page;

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

    /** Signs in, lands on Payments like every staff member, then opens Merchants. */
    public MerchantListPage loginAs(String username, String password) {
        page.locator("input[name=username]").fill(username);
        page.locator("input[name=password]").fill(password);
        page.locator("main button[type=submit]").click();
        page.waitForURL(baseUrl + "/payments");
        page.navigate(baseUrl + "/merchants");
        return new MerchantListPage(page, baseUrl);
    }
}
