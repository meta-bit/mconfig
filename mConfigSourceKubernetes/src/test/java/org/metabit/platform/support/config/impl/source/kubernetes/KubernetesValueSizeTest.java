package org.metabit.platform.support.config.impl.source.kubernetes;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.source.kubernetes.KubernetesFeatures;

import javax.net.ssl.SSLSession;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** MLIB-180 decision 8: KUBERNETES_MAX_VALUE_SIZE is lowering only, and API responses are read with a bound. */
class KubernetesValueSizeTest
{
    @Test
    void settingIsRenamedAndUseMinimum()
        {
        assertEquals("KUBERNETES_MAX_VALUE_SIZE", KubernetesFeatures.MAX_VALUE_SIZE.name());
        assertEquals(ConfigFeature.SettingOverride.USE_MINIMUM, KubernetesFeatures.MAX_VALUE_SIZE.getSettingOverride());
        assertTrue(KubernetesFeatures.ALL.stream().noneMatch(f->f.name().equals("KUBERNETES_MAX_KEY_SIZE")), "the old name is gone");
        }

    @Test
    void limitCanOnlyBeLoweredEvenFromCode()
        {
        KubernetesConfigStorage storage = new KubernetesConfigStorage();
        assertEquals(1024*1024, storage.getMaxValueSize());
        storage.lowerMaxValueSize(64L*1024*1024, "code");
        assertEquals(1024*1024, storage.getMaxValueSize(), "1 MiB is the ceiling");
        storage.lowerMaxValueSize(4096, "the settings");
        assertEquals(4096, storage.getMaxValueSize());
        storage.lowerMaxValueSize(8192, "the kubernetes bootstrap configuration");
        assertEquals(4096, storage.getMaxValueSize(), "the bootstrap configuration may not raise it again");
        }

    @Test
    void responseAtTheBoundIsReadOneByteMoreIsRefused() throws Exception
        {
        byte[] atLimit = new byte[KubernetesConfigStorage.MAX_RESPONSE_SIZE];
        java.util.Arrays.fill(atLimit, (byte) 'a');
        assertEquals(KubernetesConfigStorage.MAX_RESPONSE_SIZE, KubernetesConfigStorage.readBoundedBody(response(atLimit)).length());

        byte[] tooLarge = new byte[KubernetesConfigStorage.MAX_RESPONSE_SIZE+1];
        assertThrows(KubernetesConfigStorage.ResponseTooLargeException.class, ()->KubernetesConfigStorage.readBoundedBody(response(tooLarge)));
        }

    @Test
    void endlessResponseStopsAtTheBound()
        {
        InputStream endless = new InputStream()
            {
            @Override public int read() { return 'a'; }
            };
        assertThrows(KubernetesConfigStorage.ResponseTooLargeException.class, ()->KubernetesConfigStorage.readBoundedBody(response(endless)));
        }

    @Test
    void bodyIsUtf8()
        throws Exception
        {
        assertEquals("{\"x\":\"ü\"}", KubernetesConfigStorage.readBoundedBody(response("{\"x\":\"ü\"}".getBytes(StandardCharsets.UTF_8))));
        }

    private static HttpResponse<InputStream> response(byte[] body)
        {
        return response(new ByteArrayInputStream(body));
        }

    private static HttpResponse<InputStream> response(InputStream body)
        {
        return new HttpResponse<InputStream>()
            {
            @Override public int statusCode() { return 200; }
            @Override public HttpRequest request() { return null; }
            @Override public Optional<HttpResponse<InputStream>> previousResponse() { return Optional.empty(); }
            @Override public HttpHeaders headers() { return HttpHeaders.of(Collections.emptyMap(), (a, b)->true); }
            @Override public InputStream body() { return body; }
            @Override public Optional<SSLSession> sslSession() { return Optional.empty(); }
            @Override public URI uri() { return URI.create("https://kubernetes.default.svc"); }
            @Override public HttpClient.Version version() { return HttpClient.Version.HTTP_1_1; }
            };
        }
}
//___EOF___
