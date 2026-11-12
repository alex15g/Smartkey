package com.smartkey.device.mqtt;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Set;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.core.env.Environment;

import com.smartkey.device.protocol.Topics;
import com.smartkey.device.service.DeviceMessageRouter;
import com.smartkey.device.service.PublishFailedException;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

//the only class that talks to the paho client: connect, reconnect, subscribe, publish
//messages are handed to the router one by one on the callback thread
@Component
@ConditionalOnProperty(prefix = "smartkey.mqtt", name = "enabled", havingValue = "true")
public class MqttConnection implements MqttCallbackExtended {

    private static final Logger log = LoggerFactory.getLogger(MqttConnection.class);
    private static final int QOS = 1;

    private final MqttProperties properties;
    private final DeviceMessageRouter router;
    private final Environment environment;
    private final ScheduledExecutorService retryExecutor = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "mqtt-connect-retry");
        thread.setDaemon(true);
        return thread;
    });
    private final AtomicBoolean reconnectScheduled = new AtomicBoolean();
    private MqttClient client;
    private volatile boolean subscribed;

    public MqttConnection(MqttProperties properties, DeviceMessageRouter router, Environment environment) {
        this.properties = properties;
        this.router = router;
        this.environment = environment;
    }

    @PostConstruct
    void start() throws MqttException {
        if (!Set.of(environment.getActiveProfiles()).contains("development")
                && (properties.username() == null || properties.username().isBlank()
                || properties.password() == null || properties.password().isBlank())) {
            throw new IllegalStateException("mqtt credentials are required outside the development profile");
        }
        client = new MqttClient(properties.brokerUrl(), properties.clientId(), new MemoryPersistence());
        client.setTimeToWait(properties.publishTimeout().toMillis());
        client.setManualAcks(true);
        client.setCallback(this);
        connect();
    }

    @PreDestroy
    void stop() {
        retryExecutor.shutdownNow();
        try {
            if (client != null && client.isConnected()) {
                client.disconnect();
            }
            if (client != null) {
                client.close();
            }
        } catch (MqttException ex) {
            log.warn("mqtt shutdown problem", ex);
        }
    }

    public void publish(String topic, String payload) {
        if (client == null || !client.isConnected()) {
            throw new PublishFailedException("mqtt client is not connected");
        }
        try {
            client.publish(topic, payload.getBytes(StandardCharsets.UTF_8), QOS, false);
        } catch (MqttException ex) {
            throw new PublishFailedException("mqtt publish failed: " + ex.getMessage(), ex);
        }
    }

    private void connect() {
        if (client.isConnected()) {
            return;
        }
        try {
            client.connect(options());
        } catch (MqttException ex) {
            log.warn("mqtt broker not reachable, retry in {}: {}", properties.retryInterval(), ex.getMessage());
            scheduleReconnect(false);
        }
    }

    //persistent session: the broker keeps the qos 1 messages of the box while the backend is down
    private MqttConnectOptions options() {
        MqttConnectOptions options = new MqttConnectOptions();
        options.setCleanSession(false);
        options.setAutomaticReconnect(false);
        options.setConnectionTimeout(10);
        options.setKeepAliveInterval(30);
        if (properties.username() != null && !properties.username().isBlank()) {
            options.setUserName(properties.username());
            options.setPassword(properties.password() == null ? new char[0] : properties.password().toCharArray());
        }
        return options;
    }

    //called after the first connect and after every automatic reconnect
    @Override
    public void connectComplete(boolean reconnect, String serverUri) {
        log.info("mqtt connected to {} (reconnect={})", serverUri, reconnect);
        subscribed = false;
        try {
            List<String> filters = Topics.inboundFilters();
            int[] qos = new int[filters.size()];
            Arrays.fill(qos, QOS);
            client.subscribe(filters.toArray(new String[0]), qos);
            subscribed = true;
        } catch (MqttException ex) {
            log.error("mqtt subscribe failed", ex);
            scheduleReconnect(true);
        }
    }

    @Override
    public void connectionLost(Throwable cause) {
        subscribed = false;
        log.warn("mqtt connection lost: {}", cause == null ? "unknown" : cause.getMessage());
        scheduleReconnect(false);
    }

    boolean isSubscribed() {
        return subscribed;
    }

    @Override
    public void messageArrived(String topic, MqttMessage message) {
        try {
            router.route(topic, new String(message.getPayload(), StandardCharsets.UTF_8));
            client.messageArrivedComplete(message.getId(), message.getQos());
        } catch (RuntimeException ex) {
            log.warn("mqtt message processing failed; delivery will be retried");
            scheduleReconnect(true);
        } catch (MqttException ex) {
            log.warn("mqtt message acknowledgement failed");
            scheduleReconnect(true);
        }
    }

    private void scheduleReconnect(boolean disconnect) {
        if (!reconnectScheduled.compareAndSet(false, true)) {
            return;
        }
        retryExecutor.execute(() -> {
            if (disconnect && client != null && client.isConnected()) {
                try {
                    client.disconnectForcibly(0, 0, false);
                } catch (MqttException ex) {
                    log.warn("mqtt disconnect failed after message processing error");
                }
            }
            retryExecutor.schedule(() -> {
                reconnectScheduled.set(false);
                connect();
            }, properties.retryInterval().toMillis(), TimeUnit.MILLISECONDS);
        });
    }

    @Override
    public void deliveryComplete(IMqttDeliveryToken token) {
        //qos 1 publish is already confirmed by the blocking publish call
    }
}
