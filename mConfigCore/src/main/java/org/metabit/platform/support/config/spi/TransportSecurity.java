package org.metabit.platform.support.config.spi;

import java.util.Locale;

/**
 * the one check storages use before they send a credential (a token, a ServiceAccount JWT) to a remote address.
 * <p>
 * An address counts as secure only if it uses {@code https}: after trimming, it starts with {@code https://}, in any
 * case. Everything else is not secure: plain {@code http}, an address without a scheme, and loopback {@code http}
 * as well (a local Vault Agent, {@code kubectl proxy}). A module that is to send a credential there anyway needs its
 * own explicit opt-in, such as the {@code allowInsecureTransport} bootstrap setting of the Vault and Kubernetes
 * modules; this check does not make that choice for it.
 * <p>
 * It looks at the scheme only. Certificate checking is up to the HTTP client.
 *
 * @since 0.9.1
 */
public final class TransportSecurity
{
    private TransportSecurity() { }

    /**
     * check whether a credential may be sent to an address without an explicit opt-in.
     *
     * @param address the address as configured, may be null
     * @return true if the address uses https; false for anything else, including null
     */
    public static boolean isSecure(final String address)
        {
        return (address != null) && address.trim().toLowerCase(Locale.ROOT).startsWith("https://");
        }
}
//___EOF___
