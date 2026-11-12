package com.smartkey.security.ratelimit;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import com.smartkey.cabin.domain.Cabin;
import com.smartkey.cabin.service.CabinService;

import com.smartkey.support.PostgresTestBase;

@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "smartkey.rate-limit.window=1m",
        "smartkey.rate-limit.login-per-ip=1",
        "smartkey.rate-limit.login-per-account=1",
        "smartkey.rate-limit.booking-per-ip=1",
        "smartkey.rate-limit.booking-per-cabin=100",
        "smartkey.rate-limit.trusted-proxies=10.0.0.0/8"
})
class RateLimitIntegrationTest extends PostgresTestBase {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private CabinService cabins;

    @BeforeEach
    void clearCounters() {
        jdbc.update("delete from rate_limit_windows where scope like 'auth-login-%' or scope like 'booking-%'");
    }

    @Test
    void rateLimitedLoginReturnsProblemDetailsAndCannotBeBypassedWithForwardedHeader() throws Exception {
        String email = "missing-" + UUID.randomUUID() + "@example.com";
        mvc.perform(post("/api/auth/login").with(remote("192.0.2.10"))
                        .header("X-Forwarded-For", "198.51.100.1")
                        .contentType(MediaType.APPLICATION_JSON).content(login(email)))
                .andExpect(status().isUnauthorized());

        mvc.perform(post("/api/auth/login").with(remote("192.0.2.10"))
                        .header("X-Forwarded-For", "203.0.113.7")
                        .contentType(MediaType.APPLICATION_JSON).content(login(email)))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.title").value("too many requests"))
                .andExpect(jsonPath("$.retryAfterSeconds").isNumber());
    }

    @Test
    void accountLimitAppliesAcrossDifferentClientAddresses() throws Exception {
        String email = "missing-" + UUID.randomUUID() + "@example.com";
        mvc.perform(post("/api/auth/login").with(remote("192.0.2.11"))
                        .contentType(MediaType.APPLICATION_JSON).content(login(email)))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/login").with(remote("192.0.2.12"))
                        .contentType(MediaType.APPLICATION_JSON).content(login(email)))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void publicBookingLimitReturns429BeforeCreatingAnotherReservation() throws Exception {
        Cabin cabin = cabins.create("rate limited " + UUID.randomUUID(), null, 4);
        String first = booking(cabin.getId(), "2027-08-01T14:00:00Z", "2027-08-02T11:00:00Z");
        String second = booking(cabin.getId(), "2027-08-04T14:00:00Z", "2027-08-05T11:00:00Z");
        mvc.perform(post("/api/reservations").with(remote("192.0.2.20"))
                        .contentType(MediaType.APPLICATION_JSON).content(first))
                .andExpect(status().isCreated());

        mvc.perform(post("/api/reservations").with(remote("192.0.2.20"))
                        .contentType(MediaType.APPLICATION_JSON).content(second))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));
    }

    private RequestPostProcessor remote(String address) {
        return request -> {
            request.setRemoteAddr(address);
            return request;
        };
    }

    private String login(String email) {
        return "{\"email\":\"" + email + "\",\"password\":\"wrong-password\"}";
    }

    private String booking(UUID cabinId, String checkIn, String checkOut) {
        return """
                {"cabinId":"%s","guestName":"Guest","guestEmail":"guest@example.com",
                 "guestCount":1,"checkIn":"%s","checkOut":"%s"}
                """.formatted(cabinId, checkIn, checkOut);
    }
}
