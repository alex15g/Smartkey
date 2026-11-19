package com.smartkey.support;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.Key;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.TimeUnit;

//throwaway tls material made with the jdk keytool: a ca, a localhost server certificate and pkcs12 truststores
public final class TestCertificates {

    public static final String STORE_PASSWORD = "test-store-password";

    private TestCertificates() {
    }

    public record Material(Path caCertificate, Path serverCertificate, Path serverKey, Path trustStore, Path foreignTrustStore) {
    }

    public static Material create(Path dir) throws Exception {
        Path caStore = dir.resolve("ca.p12");
        Path serverStore = dir.resolve("server.p12");
        keytool("-genkeypair", "-alias", "ca", "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=SmartKey Test CA",
                "-ext", "bc:c", "-validity", "2", "-keystore", caStore.toString(), "-storetype", "PKCS12",
                "-storepass", STORE_PASSWORD);
        keytool("-genkeypair", "-alias", "server", "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=localhost",
                "-validity", "2", "-keystore", serverStore.toString(), "-storetype", "PKCS12", "-storepass", STORE_PASSWORD);
        keytool("-certreq", "-alias", "server", "-keystore", serverStore.toString(), "-storepass", STORE_PASSWORD,
                "-file", dir.resolve("server.csr").toString());
        keytool("-gencert", "-alias", "ca", "-keystore", caStore.toString(), "-storepass", STORE_PASSWORD, "-rfc",
                "-infile", dir.resolve("server.csr").toString(), "-outfile", dir.resolve("server.crt").toString(),
                "-ext", "SAN=dns:localhost,ip:127.0.0.1", "-ext", "EKU=serverAuth", "-validity", "2");
        keytool("-exportcert", "-alias", "ca", "-keystore", caStore.toString(), "-storepass", STORE_PASSWORD, "-rfc",
                "-file", dir.resolve("ca.crt").toString());
        KeyStore serverKeys = KeyStore.getInstance("PKCS12");
        try (var input = java.nio.file.Files.newInputStream(serverStore)) {
            serverKeys.load(input, STORE_PASSWORD.toCharArray());
        }
        Key key = serverKeys.getKey("server", STORE_PASSWORD.toCharArray());
        java.nio.file.Files.writeString(dir.resolve("server.key"), "-----BEGIN PRIVATE KEY-----\n"
                + Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII)).encodeToString(key.getEncoded())
                + "\n-----END PRIVATE KEY-----\n");
        Path trustStore = dir.resolve("truststore.p12");
        keytool("-importcert", "-noprompt", "-alias", "ca", "-file", dir.resolve("ca.crt").toString(),
                "-keystore", trustStore.toString(), "-storetype", "PKCS12", "-storepass", STORE_PASSWORD);
        return new Material(dir.resolve("ca.crt"), dir.resolve("server.crt"), dir.resolve("server.key"), trustStore,
                foreignTrustStore(dir));
    }

    //a truststore with an unrelated ca, the broker certificate must be refused with it
    private static Path foreignTrustStore(Path dir) throws Exception {
        Path foreign = dir.resolve("foreign");
        java.nio.file.Files.createDirectories(foreign);
        Path caStore = foreign.resolve("foreign-ca.p12");
        keytool("-genkeypair", "-alias", "foreign", "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=Foreign CA",
                "-ext", "bc:c", "-validity", "2", "-keystore", caStore.toString(), "-storetype", "PKCS12",
                "-storepass", STORE_PASSWORD);
        keytool("-exportcert", "-alias", "foreign", "-keystore", caStore.toString(), "-storepass", STORE_PASSWORD,
                "-rfc", "-file", foreign.resolve("foreign-ca.crt").toString());
        Path trustStore = foreign.resolve("foreign-truststore.p12");
        keytool("-importcert", "-noprompt", "-alias", "foreign", "-file", foreign.resolve("foreign-ca.crt").toString(),
                "-keystore", trustStore.toString(), "-storetype", "PKCS12", "-storepass", STORE_PASSWORD);
        return trustStore;
    }

    private static void keytool(String... args) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "keytool").toString());
        command.addAll(List.of(args));
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (!process.waitFor(60, TimeUnit.SECONDS) || process.exitValue() != 0) {
            throw new IllegalStateException("keytool failed: " + output);
        }
    }
}
