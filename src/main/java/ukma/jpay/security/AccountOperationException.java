package ukma.jpay.security;

/**
 * A user-management request that cannot be carried out. {@link #field()} names the form field the problem belongs
 * to, or is {@code null} when it concerns the request as a whole.
 */
public class AccountOperationException extends RuntimeException {

    private final String field;

    AccountOperationException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String field() {
        return field;
    }
}
