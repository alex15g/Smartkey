package com.smartkey.shared.config;

import java.net.URI;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

//the production profile refuses to start with a missing, weak or prototype-only setting
//messages name the setting only, a value is never written to the log
@Component
@Profile("production")
public class ProductionStartupValidator {

    private static final Set<String> WEAK_VALUES = Set.of("smartkey", "changeme", "change-me", "set-me", "password",
            "secret", "test", "admin");
    private static final Set<String> LOCAL_HOSTS = Set.of("localhost", "127.0.0.1", "::1", "[::1]", "0.0.0.0");
    private static final String DEFAULT_MEDIA_PATH = "./.smartkey-uploads";

    public ProductionStartupValidator(Environment environment) {
        List<String> problems = validate(environment);
        if (!problems.isEmpty()) {
            throw new IllegalStateException("invalid production configuration:\n- " + String.join("\n- ", problems));
        }
    }

    static List<String> validate(Environment env) {
        List<String> problems = new ArrayList<>();
        checkProfiles(env, problems);
        checkDatabase(env, problems);
        checkSecrets(env, problems);
        checkMqtt(env, problems);
        checkSmtp(env, problems);
        checkPublicAddress(env, problems);
        return problems;
    }

    private static void checkProfiles(Environment env, List<String> problems) {
        for (String profile : env.getActiveProfiles()) {
            if (profile.equals("development") || profile.equals("demo")) {
                problems.add("the " + profile + " profile must not be active together with production");
            }
        }
        if (Boolean.parseBoolean(env.getProperty("springdoc.api-docs.enabled", "false"))) {
            problems.add("SMARTKEY_API_DOCS_ENABLED must be false");
        }
    }

    private static void checkDatabase(Environment env, List<String> problems) {
        if (isBlank(env.getProperty("spring.datasource.url"))) {
            problems.add("SMARTKEY_DB_URL is required");
        }
        requirePresent(env, "spring.datasource.username", "SMARTKEY_DB_USER", problems);
        requireStrong(env, "spring.datasource.password", "SMARTKEY_DB_PASSWORD", problems);
        String media = env.getProperty("smartkey.media.storage-path");
        if (isBlank(media) || DEFAULT_MEDIA_PATH.equals(media)) {
            problems.add("SMARTKEY_MEDIA_STORAGE_PATH must point to a persistent volume");
        }
    }

    private static void checkSecrets(Environment env, List<String> problems) {
        requireBase64(env, "smartkey.security.jwt.secret", "SMARTKEY_JWT_SECRET", 32, false, problems);
        requireBase64(env, "smartkey.access.pepper", "SMARTKEY_ACCESS_PEPPER", 32, false, problems);
        requireBase64(env, "smartkey.messaging.encryption-key", "SMARTKEY_MESSAGE_ENCRYPTION_KEY", 32, true, problems);
        requireBase64(env, "smartkey.ical.encryption-key", "SMARTKEY_ICAL_ENCRYPTION_KEY", 32, true, problems);
        if (!isBlank(env.getProperty("smartkey.access.device-key"))) {
            problems.add("SMARTKEY_DEVICE_KEY must be empty, the shared device key is a prototype limitation "
                    + "and every box uses its own broker account");
        }
        if (isBlank(env.getProperty("smartkey.rate-limit.trusted-proxies"))) {
            problems.add("SMARTKEY_TRUSTED_PROXIES is required, per-ip limits need the address range of the frontend");
        }
    }

    private static void checkMqtt(Environment env, List<String> problems) {
        if (!Boolean.parseBoolean(env.getProperty("smartkey.mqtt.enabled", "false"))) {
            problems.add("SMARTKEY_MQTT_ENABLED must be true");
            return;
        }
        String url = env.getProperty("smartkey.mqtt.broker-url", "");
        if (!url.toLowerCase(Locale.ROOT).startsWith("ssl://")) {
            problems.add("SMARTKEY_MQTT_URL must start with ssl://");
        }
        if (isBlank(env.getProperty("smartkey.mqtt.truststore-path"))) {
            problems.add("SMARTKEY_MQTT_TRUSTSTORE_PATH is required");
        }
        requirePresent(env, "smartkey.mqtt.username", "SMARTKEY_MQTT_USER", problems);
        requireStrong(env, "smartkey.mqtt.password", "SMARTKEY_MQTT_PASSWORD", problems);
        if (!Boolean.parseBoolean(env.getProperty("smartkey.mqtt.provisioning.enabled", "false"))) {
            problems.add("SMARTKEY_MQTT_PROVISIONING_ENABLED must be true");
        } else {
            requirePresent(env, "smartkey.mqtt.provisioning.admin-username", "SMARTKEY_MQTT_ADMIN_USER", problems);
            requireStrong(env, "smartkey.mqtt.provisioning.admin-password", "SMARTKEY_MQTT_ADMIN_PASSWORD", problems);
        }
    }

    private static void checkSmtp(Environment env, List<String> problems) {
        if (!Boolean.parseBoolean(env.getProperty("smartkey.messaging.smtp.enabled", "false"))) {
            problems.add("SMARTKEY_SMTP_ENABLED must be true");
            return;
        }
        if (isBlank(env.getProperty("smartkey.messaging.smtp.host"))) {
            problems.add("SMARTKEY_SMTP_HOST is required");
        }
        if (isBlank(env.getProperty("smartkey.messaging.smtp.from"))) {
            problems.add("SMARTKEY_SMTP_FROM is required");
        }
    }

    private static void checkPublicAddress(Environment env, List<String> problems) {
        String value = env.getProperty("smartkey.messaging.public-base-url", "");
        try {
            URI uri = URI.create(value);
            boolean https = "https".equalsIgnoreCase(uri.getScheme());
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            if (!https || host.isEmpty() || LOCAL_HOSTS.contains(host)) {
                problems.add("SMARTKEY_PUBLIC_BASE_URL must be an https address that is not localhost");
            }
        } catch (IllegalArgumentException ex) {
            problems.add("SMARTKEY_PUBLIC_BASE_URL is not a valid address");
        }
    }

    private static void requirePresent(Environment env, String property, String variable, List<String> problems) {
        if (isBlank(env.getProperty(property))) {
            problems.add(variable + " is required");
        }
    }

    private static void requireStrong(Environment env, String property, String variable, List<String> problems) {
        String value = env.getProperty(property);
        if (isBlank(value)) {
            problems.add(variable + " is required");
        } else if (isPlaceholder(value)) {
            problems.add(variable + " still has a default or placeholder value");
        }
    }

    private static void requireBase64(Environment env, String property, String variable, int exactOrMinBytes,
                                      boolean exact, List<String> problems) {
        String value = env.getProperty(property);
        if (isBlank(value)) {
            problems.add(variable + " is required");
            return;
        }
        try {
            int length = Base64.getDecoder().decode(value).length;
            if (exact ? length != exactOrMinBytes : length < exactOrMinBytes) {
                problems.add(variable + " must decode to " + (exact ? "exactly " : "at least ") + exactOrMinBytes
                        + " bytes");
            }
        } catch (IllegalArgumentException ex) {
            problems.add(variable + " must be valid base64");
        }
    }

    private static boolean isPlaceholder(String value) {
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        return WEAK_VALUES.contains(normalized) || normalized.startsWith("<") || normalized.startsWith("${");
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
