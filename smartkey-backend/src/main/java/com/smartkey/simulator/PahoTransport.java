package com.smartkey.simulator;

import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;

import com.smartkey.device.mqtt.MqttTls;
import com.smartkey.device.protocol.Channel;
import com.smartkey.device.protocol.Topics;

//mqtt link of the simulated box, the last will tells the server when the box dies
public class PahoTransport implements SimulatorTransport {

    private static final int QOS = 1;
    private static final int KEEP_ALIVE_SECONDS = 10;
    private static final String LAST_WILL = "{\"online\":false}";

    private final SimulatorConfig config;
    private final MqttClient client;
    private Consumer<String> commandHandler = payload -> { };

    public PahoTransport(SimulatorConfig config) throws Exception {
        this.config = config;
        this.client = new MqttClient(config.brokerUrl(), "sim-" + config.deviceId(), new MemoryPersistence());
    }

    @Override
    public void connect() throws Exception {
        MqttConnectOptions options = new MqttConnectOptions();
        //persistent session like the real box: commands sent while it was down wait at the broker
        options.setCleanSession(false);
        options.setKeepAliveInterval(KEEP_ALIVE_SECONDS);
        options.setWill(Topics.of(config.deviceId(), Channel.STATUS), LAST_WILL.getBytes(StandardCharsets.UTF_8), QOS, true);
        if (config.username() != null) {
            options.setUserName(config.username());
            options.setPassword(config.password() == null ? new char[0] : config.password().toCharArray());
        }
        if (MqttTls.isTls(config.brokerUrl())) {
            options.setSocketFactory(MqttTls.socketFactory(config.truststore(), config.truststorePassword()));
            options.setHttpsHostnameVerificationEnabled(true);
        }
        client.connect(options);
        client.subscribe(Topics.commands(config.deviceId()), QOS, (topic, message) ->
                commandHandler.accept(new String(message.getPayload(), StandardCharsets.UTF_8)));
    }

    @Override
    public void crash() throws Exception {
        //no disconnect packet, so the broker sends the last will
        client.disconnectForcibly(0, 0, false);
    }

    @Override
    public void publish(String topic, String payload, boolean retained) throws Exception {
        MqttMessage message = new MqttMessage(payload.getBytes(StandardCharsets.UTF_8));
        message.setQos(QOS);
        message.setRetained(retained);
        client.publish(topic, message);
    }

    @Override
    public void onCommand(Consumer<String> handler) {
        this.commandHandler = handler;
    }

    @Override
    public boolean isConnected() {
        return client.isConnected();
    }
}
