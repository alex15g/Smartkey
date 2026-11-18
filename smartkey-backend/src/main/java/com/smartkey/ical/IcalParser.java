package com.smartkey.ical;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

import com.smartkey.shared.error.BusinessRuleException;

@Component
public class IcalParser {

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss");
    private static final DateTimeFormatter DATE = DateTimeFormatter.BASIC_ISO_DATE;

    public List<IcalEvent> parse(byte[] content, ZoneId defaultZone) {
        if (content.length == 0 || content.length > 2_000_000) {
            throw new BusinessRuleException("calendar file size is invalid");
        }
        String text = new String(content, StandardCharsets.UTF_8);
        List<String> lines = unfold(text);
        if (lines.stream().noneMatch(line -> line.equalsIgnoreCase("BEGIN:VCALENDAR"))
                || lines.stream().noneMatch(line -> line.equalsIgnoreCase("END:VCALENDAR"))) {
            throw invalidCalendar();
        }
        List<IcalEvent> events = new ArrayList<>();
        EventBuilder current = null;
        for (String line : lines) {
            if (line.equalsIgnoreCase("BEGIN:VEVENT")) {
                if (current != null) throw invalidCalendar();
                current = new EventBuilder();
                continue;
            }
            if (line.equalsIgnoreCase("END:VEVENT")) {
                if (current == null) throw invalidCalendar();
                events.add(current.build(defaultZone));
                current = null;
                continue;
            }
            if (current == null) continue;
            int colon = line.indexOf(':');
            if (colon < 1) throw invalidCalendar();
            String name = line.substring(0, colon);
            String value = line.substring(colon + 1);
            if (name.equalsIgnoreCase("UID")) current.uid = value;
            else if (name.toUpperCase(java.util.Locale.ROOT).startsWith("DTSTART")) current.start = parseDate(name, value, defaultZone);
            else if (name.toUpperCase(java.util.Locale.ROOT).startsWith("DTEND")) current.end = parseDate(name, value, defaultZone);
            else if (name.toUpperCase(java.util.Locale.ROOT).startsWith("SUMMARY")) current.summary = cleanSummary(unescape(value));
        }
        if (current != null) throw invalidCalendar();
        return List.copyOf(events);
    }

    private List<String> unfold(String text) {
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        List<String> result = new ArrayList<>();
        for (String line : normalized.split("\n")) {
            if ((line.startsWith(" ") || line.startsWith("\t")) && !result.isEmpty()) {
                int last = result.size() - 1;
                result.set(last, result.get(last) + line.substring(1));
            } else {
                result.add(line);
            }
        }
        return result;
    }

    private Instant parseDate(String property, String value, ZoneId defaultZone) {
        if (value.endsWith("Z")) return LocalDateTime.parse(value.substring(0, value.length() - 1), DATE_TIME)
                .toInstant(ZoneOffset.UTC);
        String zone = parameter(property, "TZID");
        ZoneId zoneId = zone == null ? defaultZone : ZoneId.of(zone);
        if ("DATE".equalsIgnoreCase(parameter(property, "VALUE")) || value.length() == 8) {
            return LocalDate.parse(value, DATE).atStartOfDay(zoneId).toInstant();
        }
        return LocalDateTime.parse(value, DATE_TIME).atZone(zoneId).toInstant();
    }

    private String parameter(String property, String key) {
        for (String part : property.split(";")) {
            int equals = part.indexOf('=');
            if (equals > 0 && part.substring(0, equals).equalsIgnoreCase(key)) return part.substring(equals + 1);
        }
        return null;
    }

    private String unescape(String value) {
        return value.replace("\\n", " ").replace("\\N", " ").replace("\\,", ",").replace("\\;", ";")
                .replace("\\\\", "\\");
    }

    private String cleanSummary(String value) {
        String cleaned = value.replaceAll("[\\p{Cntrl}]", " ").trim();
        return cleaned.isEmpty() ? "Unavailable" : cleaned.substring(0, Math.min(300, cleaned.length()));
    }

    private BusinessRuleException invalidCalendar() {
        return new BusinessRuleException("calendar file is not a valid iCalendar feed");
    }

    private static class EventBuilder {
        private String uid;
        private Instant start;
        private Instant end;
        private String summary = "Unavailable";

        IcalEvent build(ZoneId zone) {
            if (uid == null || uid.isBlank() || uid.length() > 500 || start == null || end == null
                    || !end.isAfter(start)) throw new BusinessRuleException("calendar event is incomplete");
            return new IcalEvent(uid, start, end, summary);
        }
    }
}
