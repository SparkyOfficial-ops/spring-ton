package dev.springton;

/**
 * How the starter hears about new transactions.
 * {@link #POLL} asks TonAPI on a timer.
 * {@link #WEBSOCKET} subscribes to the account and still polls, so a dropped socket does not lose a payment.
 */
public enum ListenerMode {
    POLL,
    WEBSOCKET
}
