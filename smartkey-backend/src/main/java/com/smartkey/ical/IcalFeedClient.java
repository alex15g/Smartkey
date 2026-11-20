package com.smartkey.ical;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.IDN;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;

import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

import org.springframework.stereotype.Component;

import com.smartkey.shared.error.BusinessRuleException;

//the host name is resolved once and checked, the connection then goes to that exact address
//a second lookup by the http client would let a hostile dns server answer with a private address
@Component
public class IcalFeedClient {

    static final int MAX_BYTES = 2_000_000;

    private static final int CONNECT_TIMEOUT_MILLIS = 5_000;
    private static final int MAX_LINE_BYTES = 8_192;
    private static final int MAX_HEADERS = 100;

    @FunctionalInterface
    interface HostResolver {
        InetAddress[] resolve(String host) throws UnknownHostException;
    }

    private final Duration requestTimeout;
    private final HostResolver resolver;

    public IcalFeedClient() {
        this(Duration.ofSeconds(10));
    }

    //tests use a short timeout, production keeps ten seconds
    IcalFeedClient(Duration requestTimeout) {
        this(requestTimeout, InetAddress::getAllByName);
    }

    IcalFeedClient(Duration requestTimeout, HostResolver resolver) {
        this.requestTimeout = requestTimeout;
        this.resolver = resolver;
    }

    public byte[] fetch(String rawUrl) {
        URI uri = validate(rawUrl);
        return download(uri, resolvePublicAddress(uri.getHost()));
    }

    //one lookup, every answer must be public, the first one is used for the connection
    private InetAddress resolvePublicAddress(String host) {
        InetAddress[] answers;
        try {
            answers = resolver.resolve(host);
        } catch (Exception exception) {
            throw new IllegalStateException("ICAL_FETCH_FAILED");
        }
        if (answers == null || answers.length == 0) throw new IllegalStateException("ICAL_FETCH_FAILED");
        for (InetAddress address : answers) {
            if (isPrivate(address)) throw invalidUrl();
        }
        return answers[0];
    }

    //the http part after the url and the address were accepted: no redirects, only 200, bounded size and time
    //the connection goes to the given address, the host name is only used for the Host header and tls
    byte[] download(URI uri, InetAddress address) {
        long deadline = System.nanoTime() + requestTimeout.toNanos();
        try (Socket socket = connect(uri, address)) {
            socket.getOutputStream().write(request(uri).getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            InputStream input = new BufferedInputStream(socket.getInputStream());
            String[] status = readLine(input).split(" ", 3);
            if (status.length < 2 || !status[0].startsWith("HTTP/1.") || !"200".equals(status[1])) {
                throw new IllegalStateException("ICAL_FETCH_FAILED");
            }
            boolean chunked = false;
            long contentLength = -1;
            for (int count = 0; count <= MAX_HEADERS; count++) {
                String line = readLine(input);
                if (line.isEmpty()) return readBody(input, chunked, contentLength, deadline);
                int colon = line.indexOf(':');
                if (colon < 1) throw new IllegalStateException("ICAL_FETCH_FAILED");
                String name = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                String value = line.substring(colon + 1).trim();
                if (name.equals("transfer-encoding") && value.toLowerCase(Locale.ROOT).contains("chunked")) {
                    chunked = true;
                } else if (name.equals("content-length")) {
                    contentLength = Long.parseLong(value);
                }
            }
            throw new IllegalStateException("ICAL_FETCH_FAILED");
        } catch (IllegalStateException exception) {
            //keep our own categories (too large, bad status), the generic catch below would hide them
            if (exception.getMessage() != null && exception.getMessage().startsWith("ICAL_")) throw exception;
            throw new IllegalStateException("ICAL_FETCH_FAILED");
        } catch (Exception exception) {
            throw new IllegalStateException("ICAL_FETCH_FAILED");
        }
    }

    //plain socket to the validated address, tls on top of it with the real host name for sni and certificate check
    //plain http is only reachable from tests, fetch accepts https only
    private Socket connect(URI uri, InetAddress address) throws IOException {
        boolean https = "https".equalsIgnoreCase(uri.getScheme());
        int port = uri.getPort() != -1 ? uri.getPort() : (https ? 443 : 80);
        Socket plain = new Socket();
        try {
            plain.connect(new InetSocketAddress(address, port), CONNECT_TIMEOUT_MILLIS);
            plain.setSoTimeout((int) requestTimeout.toMillis());
            if (!https) return plain;
            String host = IDN.toASCII(uri.getHost());
            SSLSocket tls = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault())
                    .createSocket(plain, host, port, true);
            SSLParameters parameters = tls.getSSLParameters();
            parameters.setServerNames(List.of(new SNIHostName(host)));
            parameters.setEndpointIdentificationAlgorithm("HTTPS");
            tls.setSSLParameters(parameters);
            tls.startHandshake();
            return tls;
        } catch (IOException | RuntimeException exception) {
            plain.close();
            throw exception;
        }
    }

    private String request(URI uri) {
        URI ascii = URI.create(uri.toASCIIString());
        String path = ascii.getRawPath() == null || ascii.getRawPath().isEmpty() ? "/" : ascii.getRawPath();
        String target = ascii.getRawQuery() == null ? path : path + "?" + ascii.getRawQuery();
        boolean https = "https".equalsIgnoreCase(uri.getScheme());
        boolean defaultPort = uri.getPort() == -1 || uri.getPort() == (https ? 443 : 80);
        String host = IDN.toASCII(uri.getHost()) + (defaultPort ? "" : ":" + uri.getPort());
        return "GET " + target + " HTTP/1.1\r\n"
                + "Host: " + host + "\r\n"
                + "Accept: text/calendar, text/plain;q=0.8\r\n"
                + "User-Agent: SmartKey-iCal-Sync/1.0\r\n"
                + "Accept-Encoding: identity\r\n"
                + "Connection: close\r\n\r\n";
    }

    private byte[] readBody(InputStream input, boolean chunked, long contentLength, long deadline)
            throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        if (chunked) {
            while (true) {
                String sizeLine = readLine(input);
                int extension = sizeLine.indexOf(';');
                long size = Long.parseLong((extension < 0 ? sizeLine : sizeLine.substring(0, extension)).trim(), 16);
                if (size < 0) throw new IllegalStateException("ICAL_FETCH_FAILED");
                //trailers are ignored, the connection is closed after the body
                if (size == 0) return output.toByteArray();
                copy(input, output, size, deadline);
                if (!readLine(input).isEmpty()) throw new IllegalStateException("ICAL_FETCH_FAILED");
            }
        }
        if (contentLength >= 0) {
            copy(input, output, contentLength, deadline);
        } else {
            copy(input, output, Long.MAX_VALUE, deadline);
        }
        return output.toByteArray();
    }

    //copies up to the wanted bytes, a body that ends early is an error unless the length was unknown
    private void copy(InputStream input, ByteArrayOutputStream output, long wanted, long deadline)
            throws IOException {
        if (wanted != Long.MAX_VALUE && output.size() + wanted > MAX_BYTES) {
            throw new IllegalStateException("ICAL_TOO_LARGE");
        }
        byte[] buffer = new byte[8192];
        long remaining = wanted;
        while (remaining > 0) {
            if (System.nanoTime() > deadline) throw new IllegalStateException("ICAL_FETCH_FAILED");
            int read = input.read(buffer, 0, (int) Math.min(buffer.length, remaining));
            if (read < 0) {
                if (wanted == Long.MAX_VALUE) return;
                throw new IllegalStateException("ICAL_FETCH_FAILED");
            }
            if (output.size() + read > MAX_BYTES) throw new IllegalStateException("ICAL_TOO_LARGE");
            output.write(buffer, 0, read);
            if (wanted != Long.MAX_VALUE) remaining -= read;
        }
    }

    //one line without the line break, bounded so a hostile server cannot send an endless header
    private String readLine(InputStream input) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int next;
        while ((next = input.read()) >= 0) {
            if (next == '\n') {
                String text = line.toString(StandardCharsets.ISO_8859_1);
                return text.endsWith("\r") ? text.substring(0, text.length() - 1) : text;
            }
            if (line.size() >= MAX_LINE_BYTES) break;
            line.write(next);
        }
        throw new IllegalStateException("ICAL_FETCH_FAILED");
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
        //java bytes are signed, so the octets are widened before they are compared
        int first = bytes[0] & 0xff;
        int second = bytes[1] & 0xff;
        boolean v4 = bytes.length == 4;
        boolean thisNetworkV4 = v4 && first == 0;
        boolean sharedV4 = v4 && first == 100 && (second & 0xc0) == 64;
        boolean documentationV4 = v4 && first == 192 && second == 0 && (bytes[2] & 0xff) == 2;
        boolean benchmarkV4 = v4 && first == 198 && (second == 18 || second == 19);
        //240.0.0.0/4 is reserved and includes the broadcast address
        boolean reservedV4 = v4 && (first & 0xf0) == 0xf0;
        //fc00::/7 is the ipv6 unique local range, java does not treat it as site local
        boolean uniqueLocalV6 = bytes.length == 16 && (first & 0xfe) == 0xfc;
        return address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress() || thisNetworkV4 || sharedV4
                || documentationV4 || benchmarkV4 || reservedV4 || uniqueLocalV6;
    }

    private BusinessRuleException invalidUrl() {
        return new BusinessRuleException("iCal URL must be a public HTTPS URL without embedded credentials");
    }
}
