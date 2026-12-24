package com.apartmentmanager;

import com.apartmentmanager.model.AuditLog;
import com.apartmentmanager.repository.AuditLogRepository;
import org.apache.catalina.Valve;
import org.apache.catalina.valves.RemoteIpValve;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.tomcat.TomcatWebServer;
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The audit log records the client's address that nginx passes in {@code X-Forwarded-For}.
 *
 * <p>Runs against the real embedded Tomcat (not MockMvc), because the header is read by Tomcat's
 * {@code RemoteIpValve} ({@code server.forward-headers-strategy=native}), which MockMvc bypasses.
 * The test client connects from 127.0.0.1, which the valve trusts as a proxy, just as it trusts
 * nginx on the private Docker network.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ClientIpAuditTest extends AbstractIntegrationTest {

    @LocalServerPort private int port;
    @Autowired private AuditLogRepository auditLogRepository;
    @Autowired private ServletWebServerApplicationContext serverContext;

    private final HttpClient http = HttpClient.newHttpClient();
    private final List<String> usernames = new java.util.ArrayList<>();

    @AfterEach
    void removeAuditEntries() {
        // The server commits its own transactions, so nothing is rolled back for us.
        usernames.forEach(name -> auditLogRepository.deleteAll(auditLogRepository.findByUsernameOrderByTimestampDesc(name)));
    }

    private HttpResponse<String> login(String username, String password, String forwardedFor) throws Exception {
        usernames.add(username);
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/auth/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(
                        java.util.Map.of("username", username, "password", password))));
        if (forwardedFor != null) {
            request.header("X-Forwarded-For", forwardedFor);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private String recordedIp(String username) {
        List<AuditLog> entries = auditLogRepository.findByUsernameOrderByTimestampDesc(username);
        assertThat(entries).hasSize(1);
        return entries.getFirst().getIpAddress();
    }

    @Test
    void aLoginThroughTheProxyRecordsTheForwardedClientIp() throws Exception {
        HttpResponse<String> response = login("owner", TEST_PASSWORD, "203.0.113.5");

        assertThat(response.statusCode()).isEqualTo(200);
        List<AuditLog> entries = auditLogRepository.findByUsernameOrderByTimestampDesc("owner");
        assertThat(entries).first().satisfies(entry -> {
            assertThat(entry.getAction()).isEqualTo("LOGIN");
            assertThat(entry.getIpAddress()).isEqualTo("203.0.113.5");
        });
    }

    @Test
    void aFailedLoginRecordsTheForwardedClientIp() throws Exception {
        String username = "nobody-" + UUID.randomUUID();

        assertThat(login(username, "wrong", "203.0.113.5").statusCode()).isEqualTo(401);

        assertThat(recordedIp(username)).isEqualTo("203.0.113.5");
    }

    @Test
    void anAddressTheClientPutsInFrontOfTheChainIsIgnored() throws Exception {
        // nginx appends the address it sees ($proxy_add_x_forwarded_for), so a forged value from the
        // client ends up on the left; the valve takes the rightmost address that is not a trusted proxy.
        String username = "nobody-" + UUID.randomUUID();

        login(username, "wrong", "198.51.100.7, 203.0.113.5");

        assertThat(recordedIp(username)).isEqualTo("203.0.113.5");
    }

    @Test
    void withoutTheHeaderTheDirectPeerIsRecorded() throws Exception {
        String username = "nobody-" + UUID.randomUUID();

        login(username, "wrong", null);

        assertThat(recordedIp(username)).isEqualTo("127.0.0.1");
    }

    @Test
    void onlyPrivateAddressesAreTrustedAsProxies() {
        TomcatWebServer server = (TomcatWebServer) serverContext.getWebServer();
        Valve[] valves = server.getTomcat().getEngine().getPipeline().getValves();
        RemoteIpValve valve = Arrays.stream(valves)
                .filter(RemoteIpValve.class::isInstance).map(RemoteIpValve.class::cast)
                .findFirst().orElseThrow();
        // The valve matches its internal proxies (a CIDR list since Spring Boot 4) with this method.
        java.util.function.Predicate<String> trusted = ip -> ReflectionTestUtils.<Boolean>invokeMethod(valve, "isInternalProxy", ip);

        // nginx on the Docker bridge network, and loopback
        assertThat(trusted.test("172.18.0.5")).isTrue();
        assertThat(trusted.test("127.0.0.1")).isTrue();
        // a public client could not pose as a proxy, even if it reached the backend port
        assertThat(trusted.test("203.0.113.5")).isFalse();
        assertThat(trusted.test("8.8.8.8")).isFalse();
    }
}
