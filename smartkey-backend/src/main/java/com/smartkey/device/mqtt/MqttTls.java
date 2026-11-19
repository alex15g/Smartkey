package com.smartkey.device.mqtt;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;

//tls socket for the broker connection: trusts only the given ca (or the jvm defaults), never everything
public final class MqttTls {

    private MqttTls() {
    }

    public static boolean isTls(String brokerUrl) {
        return brokerUrl != null && brokerUrl.startsWith("ssl://");
    }

    //no truststore means the jvm trust store, for a broker certificate from a public ca
    public static SSLSocketFactory socketFactory(String truststorePath, String truststorePassword) {
        try {
            SSLContext context = SSLContext.getInstance("TLS");
            if (truststorePath == null || truststorePath.isBlank()) {
                context.init(null, null, null);
                return context.getSocketFactory();
            }
            Path path = Path.of(truststorePath);
            if (!Files.isReadable(path)) {
                throw new IllegalStateException("mqtt truststore is not readable: " + path.getFileName());
            }
            KeyStore trustStore = KeyStore.getInstance("PKCS12");
            char[] password = truststorePassword == null ? new char[0] : truststorePassword.toCharArray();
            try (InputStream input = Files.newInputStream(path)) {
                trustStore.load(input, password);
            }
            TrustManagerFactory trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            trust.init(trustStore);
            context.init(null, trust.getTrustManagers(), null);
            return context.getSocketFactory();
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            //the message of the cause may contain the path or store details, only the type is kept
            throw new IllegalStateException("mqtt truststore cannot be loaded (" + ex.getClass().getSimpleName() + ")");
        }
    }
}
