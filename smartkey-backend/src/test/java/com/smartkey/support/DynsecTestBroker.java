package com.smartkey.support;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;

import org.testcontainers.containers.Container;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;

//the production broker of the repository (tls listener, no anonymous, dynamic security) in a container
//it is prepared with the real mosquitto/dynsec-setup.sh, only the passwords and certificates are test values
public final class DynsecTestBroker {

    public static final String ADMIN_USER = "smartkey-admin";
    public static final String ADMIN_PASSWORD = "admin-test-password";
    public static final String BACKEND_USER = "smartkey-backend";
    public static final String BACKEND_PASSWORD = "backend-test-password";

    private static DynsecTestBroker instance;

    private final GenericContainer<?> container;
    private final TestCertificates.Material certificates;

    private DynsecTestBroker(GenericContainer<?> container, TestCertificates.Material certificates) {
        this.container = container;
        this.certificates = certificates;
    }

    public static synchronized DynsecTestBroker start() throws Exception {
        if (instance != null) {
            return instance;
        }
        Path dir = Files.createTempDirectory("smartkey-broker-certs");
        TestCertificates.Material certificates = TestCertificates.create(dir);
        GenericContainer<?> container = new GenericContainer<>("eclipse-mosquitto:2")
                .withExposedPorts(8883)
                .withEnv(Map.of("SMARTKEY_MQTT_ADMIN_USER", ADMIN_USER, "SMARTKEY_MQTT_ADMIN_PASSWORD", ADMIN_PASSWORD,
                        "SMARTKEY_MQTT_USER", BACKEND_USER, "SMARTKEY_MQTT_PASSWORD", BACKEND_PASSWORD))
                .withCopyFileToContainer(MountableFile.forHostPath(Path.of("mosquitto/production.conf.example")),
                        "/mosquitto/config/mosquitto.conf")
                .withCopyFileToContainer(MountableFile.forHostPath(Path.of("mosquitto/dynsec-setup.sh")),
                        "/mosquitto/config/dynsec-setup.sh")
                .withCopyFileToContainer(MountableFile.forHostPath(certificates.caCertificate()), "/mosquitto/certs/ca.crt")
                .withCopyFileToContainer(MountableFile.forHostPath(certificates.serverCertificate()), "/mosquitto/certs/server.crt")
                .withCopyFileToContainer(MountableFile.forHostPath(certificates.serverKey()), "/mosquitto/certs/server.key")
                .withCommand("sh", "-c", "sh /mosquitto/config/dynsec-setup.sh init"
                        + " && chown -R mosquitto:mosquitto /mosquitto/data /mosquitto/certs"
                        + " && exec mosquitto -c /mosquitto/config/mosquitto.conf")
                .waitingFor(Wait.forLogMessage(".*running.*", 1).withStartupTimeout(Duration.ofSeconds(60)));
        container.start();
        Container.ExecResult backend = container.execInContainer("sh", "/mosquitto/config/dynsec-setup.sh", "backend");
        if (backend.getExitCode() != 0) {
            throw new IllegalStateException("dynsec-setup.sh backend failed: " + backend.getStdout() + backend.getStderr());
        }
        instance = new DynsecTestBroker(container, certificates);
        return instance;
    }

    public String tlsUrl() {
        return "ssl://" + container.getHost() + ":" + container.getMappedPort(8883);
    }

    public String plainUrl() {
        return "tcp://" + container.getHost() + ":" + container.getMappedPort(8883);
    }

    public Path trustStore() {
        return certificates.trustStore();
    }

    public Path foreignTrustStore() {
        return certificates.foreignTrustStore();
    }

    public GenericContainer<?> container() {
        return container;
    }

    //docker pause freezes the broker: connections stay open but nothing is answered
    public void pause() {
        container.getDockerClient().pauseContainerCmd(container.getContainerId()).exec();
    }

    public void unpause() {
        container.getDockerClient().unpauseContainerCmd(container.getContainerId()).exec();
    }
}
