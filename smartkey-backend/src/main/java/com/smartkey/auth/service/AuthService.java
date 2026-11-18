package com.smartkey.auth.service;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.smartkey.auth.domain.RefreshToken;
import com.smartkey.auth.domain.RefreshTokenRepository;
import com.smartkey.auth.domain.User;
import com.smartkey.auth.domain.UserRepository;
import com.smartkey.auth.domain.UserRole;
import com.smartkey.auth.web.AuthResponse;
import com.smartkey.auth.web.RegistrationResponse;
import com.smartkey.auth.web.LoginRequest;
import com.smartkey.auth.web.RegisterRequest;
import com.smartkey.property.domain.Property;
import com.smartkey.property.domain.PropertyRepository;

@Service
public class AuthService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final int REFRESH_TOKEN_BYTES = 32;

    private final UserRepository users;
    private final PropertyRepository properties;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final Clock clock;
    private final Duration refreshTokenTtl;
    private final AccountActionTokenService accountActionTokens;

    public AuthService(UserRepository users,
                       PropertyRepository properties,
                       RefreshTokenRepository refreshTokens,
                       PasswordEncoder passwordEncoder,
                       JwtService jwtService,
                       Clock clock,
                       @Value("${smartkey.security.refresh-token-ttl:P30D}") Duration refreshTokenTtl,
                       AccountActionTokenService accountActionTokens) {
        this.users = users;
        this.properties = properties;
        this.refreshTokens = refreshTokens;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.clock = clock;
        this.refreshTokenTtl = refreshTokenTtl;
        this.accountActionTokens = accountActionTokens;
    }

    @Transactional
    public RegistrationResponse register(RegisterRequest request) {
        String email = normalizeEmail(request.email());
        if (users.existsByEmail(email)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An account with this email already exists");
        }
        if (request.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Password must not exceed 72 UTF-8 bytes when BCrypt is used");
        }

        User user = users.saveAndFlush(new User(email, passwordEncoder.encode(request.password()), UserRole.OWNER,
                clock.instant()));
        properties.save(new Property(user, request.propertyName().trim(), clock.instant()));
        accountActionTokens.issue(user.getId(), user.getEmail(), AccountActionPurpose.EMAIL_VERIFICATION);
        return new RegistrationResponse("If email delivery is configured, a verification link has been sent.");
    }

    @Transactional
    public void verifyEmail(String token) {
        UUID userId = accountActionTokens.consume(token, AccountActionPurpose.EMAIL_VERIFICATION);
        User user = users.findById(userId).orElseThrow(this::invalidRefreshToken);
        user.verifyEmail();
    }

    @Transactional
    public void resendVerification(String email) {
        users.findByEmail(normalizeEmail(email)).filter(user -> user.isEnabled() && !user.isEmailVerified())
                .ifPresent(user -> accountActionTokens.issue(user.getId(), user.getEmail(),
                        AccountActionPurpose.EMAIL_VERIFICATION));
    }

    @Transactional
    public void requestPasswordReset(String email) {
        users.findByEmail(normalizeEmail(email)).filter(User::isEnabled)
                .ifPresent(user -> accountActionTokens.issue(user.getId(), user.getEmail(),
                        AccountActionPurpose.PASSWORD_RESET));
    }

    @Transactional
    public void resetPassword(String token, String newPassword) {
        if (newPassword.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Password must not exceed 72 UTF-8 bytes when BCrypt is used");
        }
        UUID userId = accountActionTokens.consume(token, AccountActionPurpose.PASSWORD_RESET);
        User user = users.findById(userId).orElseThrow(this::invalidRefreshToken);
        user.changePassword(passwordEncoder.encode(newPassword));
        refreshTokens.revokeAllForUser(userId, clock.instant());
    }

    @Transactional
    public AuthResponse login(LoginRequest request) {
        String email = normalizeEmail(request.email());
        if (request.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw invalidCredentials();
        }
        User user = users.findByEmail(email).orElseThrow(this::invalidCredentials);
        if (!user.isEnabled() || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw invalidCredentials();
        }
        if (!user.isEmailVerified()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Verify your email before signing in");
        }
        return createSession(user, UUID.randomUUID());
    }

    @Transactional(noRollbackFor = ResponseStatusException.class)
    public AuthResponse refresh(String rawRefreshToken) {
        String hash = TokenHashing.sha256Hex(rawRefreshToken);
        RefreshToken current = refreshTokens.findByTokenHashForUpdate(hash)
                .orElseThrow(this::invalidRefreshToken);

        Instant now = clock.instant();
        if (current.getRevokedAt() != null) {
            revokeFamily(current.getFamilyId(), now);
            throw invalidRefreshToken();
        }
        if (!current.getExpiresAt().isAfter(now) || !current.getUser().isEnabled()) {
            current.revoke(now, null);
            refreshTokens.save(current);
            throw invalidRefreshToken();
        }

        String replacementRaw = generateRefreshToken();
        String replacementHash = TokenHashing.sha256Hex(replacementRaw);
        current.revoke(now, replacementHash);
        refreshTokens.save(current);

        RefreshToken replacement = new RefreshToken(current.getUser(), replacementHash,
                current.getFamilyId(), now.plus(refreshTokenTtl), now);
        refreshTokens.save(replacement);
        return new AuthResponse(jwtService.createAccessToken(current.getUser()), replacementRaw,
                "Bearer", jwtService.accessTokenTtlSeconds());
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            return;
        }
        refreshTokens.findByTokenHashForUpdate(TokenHashing.sha256Hex(rawRefreshToken))
                .ifPresent(token -> revokeFamily(token.getFamilyId(), clock.instant()));
    }

    private AuthResponse createSession(User user, UUID familyId) {
        Instant now = clock.instant();
        String rawRefreshToken = generateRefreshToken();
        String tokenHash = TokenHashing.sha256Hex(rawRefreshToken);
        refreshTokens.save(new RefreshToken(user, tokenHash, familyId, now.plus(refreshTokenTtl), now));
        return new AuthResponse(jwtService.createAccessToken(user), rawRefreshToken,
                "Bearer", jwtService.accessTokenTtlSeconds());
    }

    private void revokeFamily(UUID familyId, Instant now) {
        List<RefreshToken> family = refreshTokens.findAllByFamilyIdForUpdate(familyId);
        family.forEach(token -> token.revoke(now, null));
        refreshTokens.saveAll(family);
    }

    private String generateRefreshToken() {
        byte[] bytes = new byte[REFRESH_TOKEN_BYTES];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private ResponseStatusException invalidCredentials() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password");
    }

    private ResponseStatusException invalidRefreshToken() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Refresh token is invalid or expired");
    }
}
