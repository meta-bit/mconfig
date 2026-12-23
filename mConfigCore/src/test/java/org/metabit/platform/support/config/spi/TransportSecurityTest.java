package org.metabit.platform.support.config.spi;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TransportSecurityTest
{
    @Test
    void httpsIsSecure()
        {
        assertTrue(TransportSecurity.isSecure("https://vault.example.com:8200"));
        assertTrue(TransportSecurity.isSecure("https://kubernetes.default.svc"));
        assertTrue(TransportSecurity.isSecure(" HTTPS://vault"), "trimmed, any case");
        }

    @Test
    void everythingElseIsNot()
        {
        assertFalse(TransportSecurity.isSecure("http://vault.example.com:8200"));
        assertFalse(TransportSecurity.isSecure("http://127.0.0.1:8200"), "loopback http needs the module's opt-in");
        assertFalse(TransportSecurity.isSecure("http://localhost:8001"));
        assertFalse(TransportSecurity.isSecure("vault.example.com"), "no scheme");
        assertFalse(TransportSecurity.isSecure("https-proxy.local"), "a host name starting with https");
        assertFalse(TransportSecurity.isSecure("https:/vault"), "malformed scheme separator");
        assertFalse(TransportSecurity.isSecure(""));
        assertFalse(TransportSecurity.isSecure(null));
        }
}
//___EOF___
