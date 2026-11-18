package com.smartkey.ical;

import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

import com.smartkey.shared.error.BusinessRuleException;

class IcalFeedClientTest {

    private final IcalFeedClient client = new IcalFeedClient();

    @Test
    void rejectsNonHttpsUrls() {
        assertThrows(BusinessRuleException.class, () -> client.validate("http://calendar.example.test/feed.ics"));
    }

    @Test
    void rejectsEmbeddedCredentialsAndLocalHosts() {
        assertThrows(BusinessRuleException.class, () -> client.validate("https://guest:secret@example.test/feed.ics"));
        assertThrows(BusinessRuleException.class, () -> client.validate("https://localhost/feed.ics"));
    }
}
