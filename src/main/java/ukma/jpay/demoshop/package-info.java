/**
 * A pretend merchant website for demos: Vyshnia Casino, a tiny play-money casino. A player buys chips through
 * JPay the way a real merchant takes payments, over HTTP with its secret API key, and spends them on a
 * three-reel slot. It knows nothing about JPay's internals, so it shows exactly what a merchant has to build:
 * open a checkout, send the buyer to it, and ask JPay how it ended, including a later refund.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Demo casino")
package ukma.jpay.demoshop;
