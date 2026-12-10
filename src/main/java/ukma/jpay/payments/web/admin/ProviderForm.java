package ukma.jpay.payments.web.admin;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import ukma.jpay.payments.domain.PaymentProvider;

/** A provider's name and its place in the routing order, as the admin panel changes them. */
public class ProviderForm {

    @NotBlank
    @Size(max = 120)
    private String name;

    @NotNull
    @Min(value = 1, message = "must be 1 or more")
    @Max(value = 999, message = "must be 999 or less")
    private Integer priority;

    public static ProviderForm from(PaymentProvider provider) {
        ProviderForm form = new ProviderForm();
        form.setName(provider.name());
        form.setPriority(provider.priority());
        return form;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Integer getPriority() {
        return priority;
    }

    public void setPriority(Integer priority) {
        this.priority = priority;
    }
}
