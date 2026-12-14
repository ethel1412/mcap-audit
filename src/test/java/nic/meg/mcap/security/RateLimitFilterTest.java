
package nic.meg.mcap.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockFilterChain;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

class RateLimitFilterTest {

    private RateLimitFilter rateLimitFilter;

    @BeforeEach
    void setUp() {
        rateLimitFilter = new RateLimitFilter();
    }

    @Test
    void requestOtpShouldAllowFiveRequestsPerMinute()
            throws ServletException, IOException {

        String endpoint = "/reset-password/request-otp";

        for (int i = 1; i <= 5; i++) {

            MockHttpServletResponse response = executeRequest(
                    endpoint,
                    "192.168.1.10"
            );

            assertNotEquals(
                    429,
                    response.getStatus(),
                    "Request " + i + " should be allowed"
            );
        }

        MockHttpServletResponse sixthResponse = executeRequest(
                endpoint,
                "192.168.1.10"
        );

        assertEquals(429, sixthResponse.getStatus());
    }

    @Test
    void verifyOtpShouldAllowTenRequestsPerMinute()
            throws ServletException, IOException {

        String endpoint = "/reset-password/verify-otp";

        for (int i = 1; i <= 10; i++) {

            MockHttpServletResponse response = executeRequest(
                    endpoint,
                    "192.168.1.20"
            );

            assertNotEquals(
                    429,
                    response.getStatus(),
                    "Request " + i + " should be allowed"
            );
        }

        MockHttpServletResponse eleventhResponse = executeRequest(
                endpoint,
                "192.168.1.20"
        );

        assertEquals(429, eleventhResponse.getStatus());
    }

    @Test
    void completeResetShouldAllowFiveRequestsPerMinute()
            throws ServletException, IOException {

        String endpoint = "/reset-password/complete";

        for (int i = 1; i <= 5; i++) {

            MockHttpServletResponse response = executeRequest(
                    endpoint,
                    "192.168.1.30"
            );

            assertNotEquals(
                    429,
                    response.getStatus()
            );
        }

        MockHttpServletResponse sixthResponse = executeRequest(
                endpoint,
                "192.168.1.30"
        );

        assertEquals(429, sixthResponse.getStatus());
    }

    @Test
    void differentIpAddressesShouldHaveSeparateCounters()
            throws ServletException, IOException {

        String endpoint = "/reset-password/request-otp";

        // First IP exhausts its limit.
        for (int i = 0; i < 6; i++) {
            executeRequest(endpoint, "192.168.1.40");
        }

        MockHttpServletResponse firstIpResponse = executeRequest(
                endpoint,
                "192.168.1.40"
        );

        assertEquals(429, firstIpResponse.getStatus());

        // Second IP should have an independent counter.
        MockHttpServletResponse secondIpResponse = executeRequest(
                endpoint,
                "192.168.1.41"
        );

        assertNotEquals(429, secondIpResponse.getStatus());
    }

    @Test
    void differentEndpointsShouldHaveSeparateCounters()
            throws ServletException, IOException {

        String ip = "192.168.1.50";

        // Exhaust request-otp limit.
        for (int i = 0; i < 6; i++) {
            executeRequest(
                    "/reset-password/request-otp",
                    ip
            );
        }

        MockHttpServletResponse requestOtpResponse = executeRequest(
                "/reset-password/request-otp",
                ip
        );

        assertEquals(429, requestOtpResponse.getStatus());

        // verify-otp has its own independent counter.
        MockHttpServletResponse verifyOtpResponse = executeRequest(
                "/reset-password/verify-otp",
                ip
        );

        assertNotEquals(429, verifyOtpResponse.getStatus());
    }

    @Test
    void similarButUnconfiguredPathShouldNotBeRateLimited()
            throws ServletException, IOException {

        MockHttpServletResponse response = executeRequest(
                "/reset-password/request-otp-extra",
                "192.168.1.60"
        );

        assertNotEquals(429, response.getStatus());
    }

    @Test
    void contextPathShouldBeHandledCorrectly()
            throws ServletException, IOException {

        MockHttpServletRequest request =
                new MockHttpServletRequest(
                        "POST",
                        "/mcap/reset-password/request-otp"
                );

        request.setContextPath("/mcap");
        request.setRemoteAddr("192.168.1.70");

        MockHttpServletResponse response =
                new MockHttpServletResponse();

        FilterChain chain = new MockFilterChain();

        rateLimitFilter.doFilter(
                request,
                response,
                chain
        );

        assertNotEquals(429, response.getStatus());
    }

    private MockHttpServletResponse executeRequest(
            String endpoint,
            String ipAddress)
            throws ServletException, IOException {

        MockHttpServletRequest request =
                new MockHttpServletRequest("POST", endpoint);

        request.setRemoteAddr(ipAddress);

        MockHttpServletResponse response =
                new MockHttpServletResponse();

        FilterChain chain = new MockFilterChain();

        rateLimitFilter.doFilter(
                request,
                response,
                chain
        );

        return response;
    }
}
