package com.smartkey.security.ratelimit;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

import jakarta.servlet.http.HttpServletRequest;

@Component
public class ClientAddressResolver {

    private final List<Cidr> trustedProxies;

    public ClientAddressResolver(RateLimitProperties properties) {
        this.trustedProxies = properties.trustedProxies().isBlank() ? List.of()
                : java.util.Arrays.stream(properties.trustedProxies().split(","))
                .map(String::trim).map(Cidr::parse).toList();
    }

    public String resolve(HttpServletRequest request) {
        String remote = normalize(request.getRemoteAddr());
        if (remote == null || trustedProxies.stream().noneMatch(proxy -> proxy.contains(remote))) {
            return remote == null ? "unknown" : remote;
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded == null || forwarded.isBlank()) {
            return remote;
        }
        List<String> chain = new ArrayList<>();
        for (String value : forwarded.split(",")) {
            String address = normalize(value.trim());
            if (address == null) {
                return remote;
            }
            chain.add(address);
        }
        chain.add(remote);
        for (int i = chain.size() - 1; i > 0; i--) {
            String hop = chain.get(i);
            if (trustedProxies.stream().noneMatch(proxy -> proxy.contains(hop))) {
                return hop;
            }
        }
        return chain.get(0);
    }

    private String normalize(String value) {
        if (value == null || value.isBlank() || !value.matches("[0-9a-fA-F:.]+")) {
            return null;
        }
        try {
            return InetAddress.getByName(value).getHostAddress();
        } catch (UnknownHostException ex) {
            return null;
        }
    }

    private record Cidr(byte[] address, int prefix) {
        private static Cidr parse(String value) {
            String[] parts = value.split("/", 2);
            try {
                byte[] address = InetAddress.getByName(parts[0]).getAddress();
                int max = address.length * 8;
                int prefix = parts.length == 1 ? max : Integer.parseInt(parts[1]);
                if (prefix < 0 || prefix > max) {
                    throw new IllegalArgumentException("invalid trusted proxy range");
                }
                return new Cidr(address, prefix);
            } catch (UnknownHostException | NumberFormatException ex) {
                throw new IllegalArgumentException("invalid trusted proxy range", ex);
            }
        }

        private boolean contains(String value) {
            try {
                byte[] candidate = InetAddress.getByName(value).getAddress();
                if (candidate.length != address.length) {
                    return false;
                }
                int wholeBytes = prefix / 8;
                int remainingBits = prefix % 8;
                for (int i = 0; i < wholeBytes; i++) {
                    if (candidate[i] != address[i]) {
                        return false;
                    }
                }
                if (remainingBits == 0) {
                    return true;
                }
                int mask = 0xff << (8 - remainingBits);
                return (candidate[wholeBytes] & mask) == (address[wholeBytes] & mask);
            } catch (UnknownHostException ex) {
                return false;
            }
        }
    }
}
