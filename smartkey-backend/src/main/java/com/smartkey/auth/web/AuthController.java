package com.smartkey.auth.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestHeader;
import jakarta.servlet.http.HttpServletRequest;
import com.smartkey.security.ratelimit.ClientAddressResolver;
import com.smartkey.security.ratelimit.RateLimitProperties;
import com.smartkey.security.ratelimit.RateLimitService;

import com.smartkey.auth.service.AuthService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final RateLimitService rateLimits;
    private final RateLimitProperties rateLimitProperties;
    private final ClientAddressResolver clientAddresses;

    public AuthController(AuthService authService, RateLimitService rateLimits,
                          RateLimitProperties rateLimitProperties, ClientAddressResolver clientAddresses) {
        this.authService = authService;
        this.rateLimits = rateLimits;
        this.rateLimitProperties = rateLimitProperties;
        this.clientAddresses = clientAddresses;
    }

    @PostMapping("/register")
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest request,
                                                 HttpServletRequest servletRequest) {
        rateLimits.check("auth-register-ip", clientAddresses.resolve(servletRequest),
                rateLimitProperties.registerPerIp(), rateLimitProperties.window());
        return ResponseEntity.status(HttpStatus.CREATED).body(authService.register(request));
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request, HttpServletRequest servletRequest) {
        rateLimits.check("auth-login-ip", clientAddresses.resolve(servletRequest),
                rateLimitProperties.loginPerIp(), rateLimitProperties.window());
        rateLimits.check("auth-login-account", request.email().trim().toLowerCase(java.util.Locale.ROOT),
                rateLimitProperties.loginPerAccount(), rateLimitProperties.window());
        return authService.login(request);
    }

    @PostMapping("/refresh")
    public AuthResponse refresh(@Valid @RequestBody RefreshRequest request, HttpServletRequest servletRequest) {
        rateLimits.check("auth-refresh-ip", clientAddresses.resolve(servletRequest),
                rateLimitProperties.refreshPerIp(), rateLimitProperties.window());
        rateLimits.check("auth-refresh-token", request.refreshToken(),
                rateLimitProperties.refreshPerToken(), rateLimitProperties.window());
        return authService.refresh(request.refreshToken());
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@Valid @RequestBody LogoutRequest request) {
        authService.logout(request.refreshToken());
        return ResponseEntity.noContent().build();
    }
}
