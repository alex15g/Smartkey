package com.smartkey.ical;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

import com.smartkey.shared.error.BusinessRuleException;

class IcalParserTest {

    private final IcalParser parser = new IcalParser();

    @Test
    void acceptsAValidFeedWithNoEvents() {
        String feed = "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nEND:VCALENDAR\r\n";

        assertEquals(0, parser.parse(feed.getBytes(StandardCharsets.UTF_8), ZoneId.of("Europe/Bucharest")).size());
    }

    @Test
    void parsesUtcDatesAndSanitizesSummary() {
        String feed = "BEGIN:VCALENDAR\nVERSION:2.0\nBEGIN:VEVENT\nUID:one\n"
                + "DTSTART:20270102T120000Z\nDTEND:20270103T120000Z\nSUMMARY:Cabin\\, arrival\n"
                + "END:VEVENT\nEND:VCALENDAR\n";

        var event = parser.parse(feed.getBytes(StandardCharsets.UTF_8), ZoneOffset.UTC).getFirst();

        assertEquals("one", event.uid());
        assertEquals("Cabin, arrival", event.summary());
        assertEquals("2027-01-02T12:00:00Z", event.startAt().toString());
        assertEquals("2027-01-03T12:00:00Z", event.endAt().toString());
    }

    @Test
    void rejectsAnUnclosedCalendar() {
        String feed = "BEGIN:VCALENDAR\nBEGIN:VEVENT\nUID:one\nEND:VEVENT\n";

        assertThrows(BusinessRuleException.class,
                () -> parser.parse(feed.getBytes(StandardCharsets.UTF_8), ZoneOffset.UTC));
    }
}
