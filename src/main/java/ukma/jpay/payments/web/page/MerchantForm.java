package ukma.jpay.payments.web.page;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import ukma.jpay.payments.domain.Merchant;

import java.util.ArrayList;
import java.util.List;

public class MerchantForm {

    @NotBlank
    @Size(max = 120)
    private String name;

    @NotBlank
    @Email
    @Size(max = 254)
    private String contactEmail;

    @NotBlank
    @Pattern(regexp = "^[A-Z]{3}$", message = "must contain three uppercase letters")
    private String defaultCurrency = "UAH";

    @NotEmpty(message = "Choose at least one provider.")
    private List<String> providerIds = new ArrayList<>();

    /** The form filled in with what the merchant has now, for changing it. */
    public static MerchantForm from(Merchant merchant) {
        MerchantForm form = new MerchantForm();
        form.setName(merchant.name());
        form.setContactEmail(merchant.contactEmail());
        form.setDefaultCurrency(merchant.defaultCurrency());
        form.setProviderIds(new ArrayList<>(merchant.providerIds()));
        return form;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getContactEmail() {
        return contactEmail;
    }

    public void setContactEmail(String contactEmail) {
        this.contactEmail = contactEmail;
    }

    public String getDefaultCurrency() {
        return defaultCurrency;
    }

    public void setDefaultCurrency(String defaultCurrency) {
        this.defaultCurrency = defaultCurrency;
    }

    public List<String> getProviderIds() {
        return providerIds;
    }

    public void setProviderIds(List<String> providerIds) {
        this.providerIds = providerIds;
    }
}
