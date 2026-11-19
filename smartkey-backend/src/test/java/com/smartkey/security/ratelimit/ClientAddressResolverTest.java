package com.smartkey.security.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class ClientAddressResolverTest {

    @Test
    void ignoresForwardedAddressFromAnUntrustedPeer() {
        ClientAddressResolver resolver = new ClientAddressResolver(properties(""));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("192.0.2.10");
        request.addHeader("X-Forwarded-For", "198.51.100.9");

        assertThat(resolver.resolve(request)).isEqualTo("192.0.2.10");
    }

    @Test
    void resolvesTheFirstUntrustedHopBehindTrustedProxies() {
        ClientAddressResolver resolver = new ClientAddressResolver(properties("10.0.0.0/8"));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("10.0.0.2");
        request.addHeader("X-Forwarded-For", "198.51.100.9, 10.2.0.4");

        assertThat(resolver.resolve(request)).isEqualTo("198.51.100.9");
    }

    @Test
    void ignoresMalformedForwardedAddress() {
        ClientAddressResolver resolver = new ClientAddressResolver(properties("10.0.0.0/8"));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("10.0.0.2");
        request.addHeader("X-Forwarded-For", "attacker.example");

        assertThat(resolver.resolve(request)).isEqualTo("10.0.0.2");
    }

    private RateLimitProperties properties(String trustedProxies) {
        return new RateLimitProperties(java.time.Duration.ofMinutes(1), 30, 10, 5, 5,
                20, 10, 10, 5, 60, 10, 10, 60, 30, 10, trustedProxies);
    }
}
