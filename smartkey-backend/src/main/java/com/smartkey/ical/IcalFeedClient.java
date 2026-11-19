package com.smartkey.ical;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import org.springframework.stereotype.Component;

import com.smartkey.shared.error.BusinessRuleException;

@Component
public class IcalFeedClient {

    static final int MAX_BYTES = 2_000_000;

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private final Duration requestTimeout;

    public IcalFeedClient() {
        this(Duration.ofSeconds(10));
    }

    //tests use a short timeout, production keeps ten seconds
    IcalFeedClient(Duration requestTimeout) {
        this.requestTimeout = requestTimeout;
    }

    public byte[] fetch(String rawUrl) {
        URI uri = validate(rawUrl);
        try {
            for (InetAddress address : InetAddress.getAllByName(uri.getHost())) {
                if (isPrivate(address)) throw invalidUrl();
            }
        } catch (BusinessRuleException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IllegalStateException("ICAL_FETCH_FAILED");
        }
        return download(uri);
    }

    //the http part after the url and the addresses were accepted: no redirects, only 200, bounded size and time
    byte[] download(URI uri) {
        try {
            HttpRequest request = HttpRequest.newBuilder(uri).timeout(requestTimeout)
                    .header("Accept", "text/calendar, text/plain;q=0.8")
                    .header("User-Agent", "SmartKey-iCal-Sync/1.0").GET().build();
            HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream input = response.body()) {
                if (response.statusCode() != 200) throw new IllegalStateException("ICAL_FETCH_FAILED");
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int total = 0;
                int read;
                while ((read = input.read(buffer)) >= 0) {
                    total += read;
                    if (total > MAX_BYTES) throw new IllegalStateException("ICAL_TOO_LARGE");
                    output.write(buffer, 0, read);
                }
                return output.toByteArray();
            }
        } catch (BusinessRuleException exception) {
            throw exception;
        } catch (IllegalStateException exception) {
            //keep our own categories (too large, bad status), the generic catch below would hide them
            if (exception.getMessage() != null && exception.getMessage().startsWith("ICAL_")) throw exception;
            throw new IllegalStateException("ICAL_FETCH_FAILED");
        } catch (Exception exception) {
            throw new IllegalStateException("ICAL_FETCH_FAILED");
        }
    }

    URI validate(String rawUrl) {
        try {
            URI uri = URI.create(rawUrl.trim());
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null
                    || (uri.getPort() != -1 && uri.getPort() != 443) || uri.getHost().equalsIgnoreCase("localhost")) {
                throw invalidUrl();
            }
            return uri;
        } catch (IllegalArgumentException exception) {
            throw invalidUrl();
        }
    }

    private boolean isPrivate(InetAddress address) {
        byte[] bytes = address.getAddress();
        boolean sharedV4 = bytes.length == 4 && (bytes[0] == 100 && (bytes[1] & 0xc0) == 64);
        boolean documentationV4 = bytes.length == 4 && bytes[0] == 192 && bytes[1] == 0 && bytes[2] == 2;
        return address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress() || sharedV4 || documentationV4
                || (bytes.length == 4 && bytes[0] == 198 && (bytes[1] == 18 || bytes[1] == 19));
    }

    private BusinessRuleException invalidUrl() {
        return new BusinessRuleException("iCal URL must be a public HTTPS URL without embedded credentials");
    }
}
