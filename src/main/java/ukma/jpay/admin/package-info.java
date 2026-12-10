/**
 * The admin panel's own pages: the Overview at {@code /admin}, which brings together what other modules know
 * (merchants and providers from payments, background jobs from scheduling, recent changes from audit), and the
 * counter in the panel's side bar. The other admin pages live in the module whose data they change.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Admin panel")
package ukma.jpay.admin;
