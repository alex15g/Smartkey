package com.smartkey.simulator;

import java.time.Instant;
import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.smartkey.device.protocol.Channel;
import com.smartkey.device.protocol.Topics;

//behaves like the firmware: unlocks on command, repeats the ack for a repeated command, refuses expired ones,
//keeps the events while the link is down and sends them when it comes back
public class SimulatedKeyBox {

    private static final String FIRMWARE = "sim-1.0.0";
    private static final long HEARTBEAT_SECONDS = 30;

    private final SimulatorConfig config;
    private final SimulatorTransport transport;
    private final Clock clock;
    private final ObjectMapper mapper = new ObjectMapper();
    private final Map<String, AckResult> seenCommands = new ConcurrentHashMap<>();
    private final Set<Integer> unlocked = ConcurrentHashMap.newKeySet();
    private final Deque<Outgoing> offlineEvents = new ArrayDeque<>();
    private final ScheduledExecutorService heartbeat = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "sim-heartbeat");
        thread.setDaemon(true);
        return thread;
    });
    private volatile boolean connected;
    private volatile boolean dropAcks;
    private volatile String mode = "ONLINE";

    private record Outgoing(String topic, String payload) {
    }

    private record AckResult(String status, String reason) {
    }

    public SimulatedKeyBox(SimulatorConfig config, SimulatorTransport transport) {
        this(config, transport, Clock.systemUTC());
    }

    public SimulatedKeyBox(SimulatorConfig config, SimulatorTransport transport, Clock clock) {
        this.config = config;
        this.transport = transport;
        this.clock = clock;
        this.transport.onCommand(this::onCommand);
    }

    public void start() throws Exception {
        connect();
        heartbeat.scheduleAtFixedRate(this::sendStatusQuietly, HEARTBEAT_SECONDS, HEARTBEAT_SECONDS, TimeUnit.SECONDS);
    }

    public synchronized void connect() throws Exception {
        transport.connect();
        connected = true;
        sendStatus();
        flushOfflineEvents();
        say("connected as " + config.deviceId());
    }

    //like a power or wifi loss: no goodbye, the broker sends the last will
    public synchronized void crash() throws Exception {
        connected = false;
        transport.crash();
        say("link lost, events are kept until the link is back");
    }

    public void stop() {
        heartbeat.shutdownNow();
    }

    public void setDropAcks(boolean drop) {
        this.dropAcks = drop;
        say("acks are " + (drop ? "dropped" : "sent"));
    }

    public void scan(int slot, String code) {
        if (!connected) {
            say("offline: the code can not be checked now");
            return;
        }
        ObjectNode message = base();
        message.put("slot", slot);
        message.put("code", code);
        message.put("scannedAt", clock.instant().toString());
        send(Topics.of(config.deviceId(), Channel.SCAN), message, false);
        say("scan sent for slot " + slot);
    }

    //a door opened without an unlock is a forced door, the server must notice it
    public void doorOpened(int slot) {
        say(unlocked.contains(slot) ? "door " + slot + " opened" : "door " + slot + " FORCED open");
        event("DOOR_OPENED", slot, null);
    }

    public void doorClosed(int slot) {
        unlocked.remove(slot);
        say("door " + slot + " closed and locked");
        event("DOOR_CLOSED", slot, null);
    }

    public void keyRemoved(int slot) {
        event("KEY_REMOVED", slot, null);
    }

    public void keyReturned(int slot) {
        event("KEY_RETURNED", slot, null);
    }

    public void boxEvent(String type, String detail) {
        event(type, null, detail);
    }

    public void changeMode(String newMode) {
        this.mode = newMode;
        event("MODE_CHANGED", null, newMode);
    }

    //the whole arrival: scan, wait for the unlock, open, take the key, close
    public void arrival(int slot, String code) throws InterruptedException {
        if (scanAndWait(slot, code)) {
            doorOpened(slot);
            pause();
            keyRemoved(slot);
            pause();
            doorClosed(slot);
        }
    }

    public void departure(int slot, String code) throws InterruptedException {
        if (scanAndWait(slot, code)) {
            doorOpened(slot);
            pause();
            keyReturned(slot);
            pause();
            doorClosed(slot);
        }
    }

    public String describe() {
        return "device=" + config.deviceId() + " connected=" + connected + " mode=" + mode
                + " unlockedSlots=" + unlocked + " dropAcks=" + dropAcks;
    }

    private boolean scanAndWait(int slot, String code) throws InterruptedException {
        scan(slot, code);
        for (int i = 0; i < 50; i++) {
            if (unlocked.contains(slot)) {
                return true;
            }
            Thread.sleep(100);
        }
        say("no unlock for slot " + slot);
        return false;
    }

    private void pause() throws InterruptedException {
        Thread.sleep(500);
    }

    //called by the transport for every command
    synchronized void onCommand(String json) {
        try {
            JsonNode command = mapper.readTree(json);
            String id = command.get("commandId").asText();
            String type = command.get("type").asText();
            int slot = command.path("slot").asInt();
            say("command " + type + " for slot " + slot + " (" + id + ")");

            AckResult previous = seenCommands.get(id);
            if (previous != null) {
                say("repeated command, the action is not done again");
                ack(id, previous);
                return;
            }
            if (!Instant.parse(command.get("expiresAt").asText()).isAfter(clock.instant())) {
                rememberAndAck(id, new AckResult("REJECTED", "expired"));
                return;
            }
            execute(id, type, slot, command);
        } catch (Exception ex) {
            say("invalid command received");
        }
    }

    private void execute(String id, String type, int slot, JsonNode command) {
        switch (type) {
            case "UNLOCK" -> {
                unlocked.add(slot);
                String origin = command.has("source") ? "source " + command.path("source").asText()
                        : "phase " + command.path("phase").asText("?");
                say("slot " + slot + " unlocked, " + origin);
                rememberAndAck(id, new AckResult("OK", null));
            }
            case "DENY" -> {
                say("slot " + slot + " stays locked: " + command.path("reason").asText("?"));
                rememberAndAck(id, new AckResult("OK", null));
            }
            default -> rememberAndAck(id, new AckResult("REJECTED", "unsupported command " + type));
        }
    }

    private void rememberAndAck(String commandId, AckResult result) {
        seenCommands.putIfAbsent(commandId, result);
        ack(commandId, seenCommands.get(commandId));
    }

    private void ack(String commandId, AckResult result) {
        if (dropAcks) {
            say("ack dropped");
            return;
        }
        ObjectNode message = base();
        message.put("commandId", commandId);
        message.put("status", result.status());
        if (result.reason() != null) {
            message.put("reason", result.reason());
        }
        message.put("at", clock.instant().toString());
        send(Topics.of(config.deviceId(), Channel.ACKS), message, false);
    }

    private void event(String type, Integer slot, String detail) {
        ObjectNode message = base();
        message.put("type", type);
        if (slot != null) {
            message.put("slot", slot);
        }
        message.put("occurredAt", clock.instant().toString());
        if (detail != null) {
            message.put("detail", detail);
        }
        String topic = Topics.of(config.deviceId(), Channel.EVENTS);
        if (connected) {
            send(topic, message, false);
        } else {
            synchronized (offlineEvents) {
                offlineEvents.add(new Outgoing(topic, message.toString()));
            }
            say("event " + type + " kept, link is down");
        }
    }

    private void flushOfflineEvents() {
        synchronized (offlineEvents) {
            while (!offlineEvents.isEmpty()) {
                Outgoing next = offlineEvents.poll();
                publish(next.topic(), next.payload(), false);
            }
        }
    }

    private void sendStatusQuietly() {
        if (!connected) {
            return;
        }
        sendStatus();
    }

    private void sendStatus() {
        ObjectNode status = mapper.createObjectNode();
        status.put("online", true);
        status.put("firmware", FIRMWARE);
        status.put("mode", mode);
        status.put("at", clock.instant().toString());
        publish(Topics.of(config.deviceId(), Channel.STATUS), status.toString(), true);
    }

    private ObjectNode base() {
        ObjectNode node = mapper.createObjectNode();
        node.put("messageId", UUID.randomUUID().toString());
        return node;
    }

    private void send(String topic, ObjectNode message, boolean retained) {
        publish(topic, message.toString(), retained);
    }

    private void publish(String topic, String payload, boolean retained) {
        try {
            transport.publish(topic, payload, retained);
        } catch (Exception ex) {
            say("publish failed: " + ex.getMessage());
        }
    }

    private void say(String text) {
        System.out.println("[" + config.deviceId() + "] " + text);
    }
}
