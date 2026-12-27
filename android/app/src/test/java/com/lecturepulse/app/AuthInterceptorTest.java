package com.lecturepulse.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import com.lecturepulse.app.security.AuthInterceptor;
import com.lecturepulse.app.security.SecureSessionStore;
import com.lecturepulse.app.security.SessionExpiredBus;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mockito;

import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

public class AuthInterceptorTest {

    private MockWebServer backend;
    private MockWebServer thirdParty;
    private SecureSessionStore store;
    private SessionExpiredBus bus;
    private OkHttpClient client;

    @Before
    public void setUp() throws Exception {
        backend = new MockWebServer();
        backend.start();
        thirdParty = new MockWebServer();
        thirdParty.start();

        store = Mockito.mock(SecureSessionStore.class);
        Mockito.when(store.getToken()).thenReturn("secret-jwt-token");
        bus = new SessionExpiredBus();

        String origin = backend.url("/").toString().replaceAll("/$", "");
        client = new OkHttpClient.Builder()
                .addInterceptor(new AuthInterceptor(store, bus, () -> origin))
                .build();
    }

    @After
    public void tearDown() throws Exception {
        backend.shutdown();
        thirdParty.shutdown();
    }

    @Test
    public void attachesBearer_onSameOriginProtectedRoute() throws Exception {
        backend.enqueue(new MockResponse().setResponseCode(200).setBody("{}"));
        try (Response r = client.newCall(new Request.Builder().url(backend.url("/api/lectures")).build()).execute()) {
            assertEquals(200, r.code());
        }
        RecordedRequest req = backend.takeRequest();
        assertEquals("Bearer secret-jwt-token", req.getHeader("Authorization"));
    }

    @Test
    public void omitsBearer_onPublicLoginAndHealthRoutes() throws Exception {
        backend.enqueue(new MockResponse().setResponseCode(200).setBody("{}"));
        backend.enqueue(new MockResponse().setResponseCode(200).setBody("{}"));

        try (Response ignored = client.newCall(new Request.Builder().url(backend.url("/api/auth/login")).build()).execute()) {}
        try (Response ignored = client.newCall(new Request.Builder().url(backend.url("/health/ready")).build()).execute()) {}

        assertNull(backend.takeRequest().getHeader("Authorization"));
        assertNull(backend.takeRequest().getHeader("Authorization"));
    }

    @Test
    public void neverLeaksBearer_toThirdPartyHost() throws Exception {
        thirdParty.enqueue(new MockResponse().setResponseCode(200).setBody("img"));
        try (Response r = client.newCall(new Request.Builder().url(thirdParty.url("/image.png")).build()).execute()) {
            assertEquals(200, r.code());
        }
        RecordedRequest req = thirdParty.takeRequest();
        assertNull(req.getHeader("Authorization"));
    }

    @Test
    public void emitsSessionExpiredOnce_onProtected401() throws Exception {
        AtomicInteger fired = new AtomicInteger(0);
        bus.addListener(fired::incrementAndGet);

        backend.enqueue(new MockResponse().setResponseCode(401).setBody("{\"message\":\"Invalid\"}"));
        backend.enqueue(new MockResponse().setResponseCode(401).setBody("{\"message\":\"Invalid\"}"));

        try (Response ignored = client.newCall(new Request.Builder().url(backend.url("/api/auth/me")).build()).execute()) {}
        try (Response ignored = client.newCall(new Request.Builder().url(backend.url("/api/lectures")).build()).execute()) {}

        assertEquals(1, fired.get());
    }

    @Test
    public void doesNotExpireSession_onThirdParty401AfterRedirect() throws Exception {
        AtomicInteger fired = new AtomicInteger(0);
        bus.addListener(fired::incrementAndGet);

        backend.enqueue(new MockResponse()
                .setResponseCode(302)
                .addHeader("Location", thirdParty.url("/raw/upload/slides.pdf").toString()));
        thirdParty.enqueue(new MockResponse()
                .setResponseCode(401)
                .setBody("PDF delivery disabled"));

        try (Response r = client.newCall(
                new Request.Builder().url(backend.url("/api/lectures/123/materials/456/file")).build()
        ).execute()) {
            assertEquals(401, r.code());
        }

        assertEquals(0, fired.get());
        assertNull(thirdParty.takeRequest().getHeader("Authorization"));
    }
}
