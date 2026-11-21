package com.smartkey.auth.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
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

    private final boolean registrationEnabled;

    public AuthController(AuthService authService, RateLimitService rateLimits,
                          RateLimitProperties rateLimitProperties, ClientAddressResolver clientAddresses,
                          @Value("${smartkey.auth.registration-enabled:true}") boolean registrationEnabled) {
        this.registrationEnabled = registrationEnabled;
        this.authService = authService;
        this.rateLimits = rateLimits;
        this.rateLimitProperties = rateLimitProperties;
        this.clientAddresses = clientAddresses;
    }

    @PostMapping("/register")
    public ResponseEntity<RegistrationResponse> register(@Valid @RequestBody RegisterRequest request,
                                                         HttpServletRequest servletRequest) {
        if (!registrationEnabled) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Registration is disabled on this server");
        }
        rateLimits.check("auth-register-ip", clientAddresses.resolve(servletRequest),
                rateLimitProperties.registerPerIp(), rateLimitProperties.window());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(authService.register(request));
    }

    @PostMapping("/verify-email")
    public ResponseEntity<Void> verifyEmail(@Valid @RequestBody VerifyEmailRequest request) {
        authService.verifyEmail(request.token());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/verification/resend")
    public ResponseEntity<Void> resendVerification(@Valid @RequestBody AccountEmailRequest request,
                                                   HttpServletRequest servletRequest) {
        rateLimits.check("auth-verification-ip", clientAddresses.resolve(servletRequest),
                rateLimitProperties.accountActionPerIp(), rateLimitProperties.window());
        authService.resendVerification(request.email());
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/password-reset/request")
    public ResponseEntity<Void> requestPasswordReset(@Valid @RequestBody AccountEmailRequest request,
                                                     HttpServletRequest servletRequest) {
        rateLimits.check("auth-password-reset-ip", clientAddresses.resolve(servletRequest),
                rateLimitProperties.accountActionPerIp(), rateLimitProperties.window());
        authService.requestPasswordReset(request.email());
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/password-reset/complete")
    public ResponseEntity<Void> resetPassword(@Valid @RequestBody PasswordResetRequest request) {
        authService.resetPassword(request.token(), request.newPassword());
        return ResponseEntity.noContent().build();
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
