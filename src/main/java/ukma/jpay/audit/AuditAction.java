package ukma.jpay.audit;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a business operation whose every call is written to the {@code audit_log} table:
 * who called it, which method, with what arguments, what it returned or which exception it threw,
 * and when.
 *
 * <p>Put it on the implementation method of a Spring bean (for example {@code PaymentServiceImpl.create}).
 * Calls from inside the same class bypass the Spring proxy and are not audited.
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface AuditAction {

    /**
     * Business name of the operation, for example {@code "PAYMENT_CREATE"}.
     * When left empty, {@code ClassName.methodName} is used.
     */
    String value() default "";

    /**
     * Whether the call's arguments are stored. Set to {@code false} when an argument is a secret,
     * for example a password.
     */
    boolean recordArguments() default true;

    /**
     * Whether the returned value is stored. Set to {@code false} when the result carries a secret,
     * for example a generated temporary password.
     */
    boolean recordResult() default true;
}
