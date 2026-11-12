package com.smartkey.device.mqtt;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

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
    private final ScheduledExecutorService retryExecutor = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "mqtt-connect-retry");
        thread.setDaemon(true);
        return thread;
    });
    private MqttClient client;

    public MqttConnection(MqttProperties properties, DeviceMessageRouter router) {
        this.properties = properties;
        this.router = router;
    }

    @PostConstruct
    void start() throws MqttException {
        client = new MqttClient(properties.brokerUrl(), properties.clientId(), new MemoryPersistence());
        client.setTimeToWait(properties.publishTimeout().toMillis());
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
        try {
            client.connect(options());
        } catch (MqttException ex) {
            log.warn("mqtt broker not reachable, retry in {}: {}", properties.retryInterval(), ex.getMessage());
            retryExecutor.schedule(this::connect, properties.retryInterval().toMillis(), TimeUnit.MILLISECONDS);
        }
    }

    //persistent session: the broker keeps the qos 1 messages of the box while the backend is down
    private MqttConnectOptions options() {
        MqttConnectOptions options = new MqttConnectOptions();
        options.setCleanSession(false);
        options.setAutomaticReconnect(true);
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
        try {
            List<String> filters = Topics.inboundFilters();
            int[] qos = new int[filters.size()];
            Arrays.fill(qos, QOS);
            client.subscribe(filters.toArray(new String[0]), qos);
        } catch (MqttException ex) {
            log.error("mqtt subscribe failed", ex);
        }
    }

    @Override
    public void connectionLost(Throwable cause) {
        log.warn("mqtt connection lost: {}", cause == null ? "unknown" : cause.getMessage());
    }

    @Override
    public void messageArrived(String topic, MqttMessage message) {
        router.route(topic, new String(message.getPayload(), StandardCharsets.UTF_8));
    }

    @Override
    public void deliveryComplete(IMqttDeliveryToken token) {
        //qos 1 publish is already confirmed by the blocking publish call
    }
}
