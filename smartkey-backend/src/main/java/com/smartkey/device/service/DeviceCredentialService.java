package com.smartkey.device.service;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.device.domain.KeyBox;
import com.smartkey.shared.error.NotFoundException;

//keeps the database state of a box account in step with the broker
//the row is locked during the broker call, so issue and revoke of one box never run at the same time
//the database is changed only after the broker confirmed, a failed call keeps the previous state and its error
@Service
public class DeviceCredentialService {

    private static final Logger log = LoggerFactory.getLogger(DeviceCredentialService.class);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcTemplate jdbc;
    private final DeviceCredentialBroker broker;
    private final Clock clock;

    public DeviceCredentialService(JdbcTemplate jdbc, DeviceCredentialBroker broker, Clock clock) {
        this.jdbc = jdbc;
        this.broker = broker;
        this.clock = clock;
    }

    public record IssuedCredentials(String username, String password, int version) {
    }

    public record CredentialState(String username, String status, int version, Instant issuedAt, Instant revokedAt,
                                  String lastError) {
    }

    private record LockedRow(String deviceId, int version) {
    }

    public boolean isProvisioningEnabled() {
        return broker.isAvailable();
    }

    //runs inside the registration, the broker account is created after the box is committed
    @Transactional(propagation = Propagation.MANDATORY)
    public void createPending(KeyBox box) {
        jdbc.update("insert into device_mqtt_credentials (key_box_id, device_id, status, updated_at) values (?, ?, 'PENDING', ?)",
                box.getId(), box.getDeviceId(), Timestamp.from(clock.instant()));
    }

    //first provisioning and every rotation, the password is returned once and never stored here
    @Transactional(noRollbackFor = CredentialBrokerException.class)
    public IssuedCredentials issue(UUID ownerId, UUID keyBoxId) {
        LockedRow row = lockOwned(ownerId, keyBoxId);
        String password = newPassword();
        try {
            broker.upsertDevice(row.deviceId(), password);
        } catch (CredentialBrokerException ex) {
            recordError(keyBoxId, ex);
            throw ex;
        }
        int version = row.version() + 1;
        Instant now = clock.instant();
        jdbc.update("update device_mqtt_credentials set status = 'ACTIVE', version = ?, issued_at = ?, revoked_at = null, "
                + "last_error = null, updated_at = ? where key_box_id = ?", version, Timestamp.from(now), Timestamp.from(now), keyBoxId);
        log.info("mqtt credentials version {} issued for key box {}", version, keyBoxId);
        return new IssuedCredentials(row.deviceId(), password, version);
    }

    //disabling twice is fine, the broker treats a missing or disabled account as done
    @Transactional(noRollbackFor = CredentialBrokerException.class)
    public void revoke(UUID ownerId, UUID keyBoxId) {
        LockedRow row = lockOwned(ownerId, keyBoxId);
        try {
            broker.disableDevice(row.deviceId());
        } catch (CredentialBrokerException ex) {
            recordError(keyBoxId, ex);
            throw ex;
        }
        Instant now = clock.instant();
        jdbc.update("update device_mqtt_credentials set status = 'REVOKED', revoked_at = ?, last_error = null, updated_at = ? "
                + "where key_box_id = ?", Timestamp.from(now), Timestamp.from(now), keyBoxId);
        log.info("mqtt credentials revoked for key box {}", keyBoxId);
    }

    @Transactional(readOnly = true)
    public CredentialState state(UUID ownerId, UUID keyBoxId) {
        return jdbc.query("select c.device_id, c.status, c.version, c.issued_at, c.revoked_at, c.last_error "
                        + "from device_mqtt_credentials c join key_boxes b on b.id = c.key_box_id "
                        + "where c.key_box_id = ? and b.owner_id = ?",
                result -> result.next() ? new CredentialState(result.getString("device_id"), result.getString("status"),
                        result.getInt("version"), instant(result.getTimestamp("issued_at")),
                        instant(result.getTimestamp("revoked_at")), result.getString("last_error")) : null,
                keyBoxId, ownerId);
    }

    public CredentialState requireState(UUID ownerId, UUID keyBoxId) {
        CredentialState state = state(ownerId, keyBoxId);
        if (state == null) throw new NotFoundException("key box not found");
        return state;
    }

    private LockedRow lockOwned(UUID ownerId, UUID keyBoxId) {
        return jdbc.query("select c.device_id, c.version from device_mqtt_credentials c join key_boxes b on b.id = c.key_box_id "
                        + "where c.key_box_id = ? and b.owner_id = ? for update of c",
                result -> {
                    if (!result.next()) throw new NotFoundException("key box not found");
                    return new LockedRow(result.getString("device_id"), result.getInt("version"));
                }, keyBoxId, ownerId);
    }

    private void recordError(UUID keyBoxId, CredentialBrokerException ex) {
        jdbc.update("update device_mqtt_credentials set last_error = ?, updated_at = ? where key_box_id = ?",
                ex.category(), Timestamp.from(clock.instant()), keyBoxId);
        log.warn("mqtt credential change for key box {} was not confirmed by the broker ({})", keyBoxId, ex.category());
    }

    private static String newPassword() {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
