package com.smartkey.simulator;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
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
    //offline codes, kept like the nvs of the real box: verification data only, never a pin
    private final Map<String, LocalCode> localCodes = new ConcurrentHashMap<>();
    private final Set<String> consumedCodes = ConcurrentHashMap.newKeySet();
    private volatile long codesVersion;
    //what the door and key sensors of each slot read now, reported in the status at connect
    private final Map<Integer, Sensors> sensors = new ConcurrentHashMap<>();

    private record Outgoing(String topic, String payload) {
    }

    private record Sensors(boolean doorOpen, boolean keyPresent) {
    }

    private record LocalCode(String codeRef, int slot, int iterations, byte[] salt, byte[] hash,
                             Instant validFrom, Instant validUntil) {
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
        //a new box starts with closed doors and every key inside
        for (int slot = 1; slot <= config.slots(); slot++) {
            sensors.put(slot, new Sensors(false, true));
        }
        this.transport.onCommand(this::onCommand);
    }

    public void start() throws Exception {
        connect();
        heartbeat.scheduleAtFixedRate(this::sendHeartbeat, HEARTBEAT_SECONDS, HEARTBEAT_SECONDS, TimeUnit.SECONDS);
    }

    public synchronized void connect() throws Exception {
        transport.connect();
        connected = true;
        //the kept events go first, the snapshot then describes the state after them
        flushOfflineEvents();
        sendStatus(true);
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

    //a staff card tap: the backend decides, there is no local check of cards, the uid is never printed
    public void rfidScan(int slot, String uid) {
        if (!connected) {
            say("offline: a card can not be checked now, use a backup code");
            return;
        }
        ObjectNode message = base();
        message.put("type", "RFID");
        message.put("slot", slot);
        message.put("uid", uid);
        message.put("scannedAt", clock.instant().toString());
        send(Topics.of(config.deviceId(), Channel.SCAN), message, false);
        say("card scan sent for slot " + slot);
    }

    //a door opened without an unlock is a forced door, the server must notice it
    public void doorOpened(int slot) {
        say(unlocked.contains(slot) ? "door " + slot + " opened" : "door " + slot + " FORCED open");
        updateSensors(slot, true, null);
        event("DOOR_OPENED", slot, null);
    }

    public void doorClosed(int slot) {
        unlocked.remove(slot);
        say("door " + slot + " closed and locked");
        updateSensors(slot, false, null);
        event("DOOR_CLOSED", slot, null);
    }

    public void keyRemoved(int slot) {
        updateSensors(slot, null, false);
        event("KEY_REMOVED", slot, null);
    }

    public void keyReturned(int slot) {
        updateSensors(slot, null, true);
        event("KEY_RETURNED", slot, null);
    }

    //changes the sensors without any event, like a box that lost its event queue in a reboot
    //the backend only hears about it from the snapshot at the next connect
    public boolean setSensors(int slot, boolean doorOpen, boolean keyPresent) {
        if (!sensors.containsKey(slot)) {
            say("unknown slot " + slot);
            return false;
        }
        sensors.put(slot, new Sensors(doorOpen, keyPresent));
        say("sensors of slot " + slot + " set to door " + (doorOpen ? "open" : "closed")
                + ", key " + (keyPresent ? "in" : "out") + " without an event");
        return true;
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

    //a code typed while the link is down (or in degraded mode) is checked against the stored list
    //a code that was consumed here stays consumed until a later list no longer contains it
    public synchronized boolean offlineScan(int slot, String code) {
        if (connected && !"DEGRADED".equals(mode)) {
            say("online: use scan, the backend decides");
            return false;
        }
        Instant now = clock.instant();
        for (LocalCode entry : localCodes.values()) {
            boolean usable = entry.slot() == slot && !consumedCodes.contains(entry.codeRef())
                    && !now.isBefore(entry.validFrom()) && now.isBefore(entry.validUntil());
            if (usable && matches(slot, code, entry)) {
                consumedCodes.add(entry.codeRef());
                unlocked.add(slot);
                say("slot " + slot + " unlocked by an offline code");
                reportOfflineUse(entry);
                return true;
            }
        }
        say("slot " + slot + " stays locked: code not accepted");
        return false;
    }

    public String describe() {
        return "device=" + config.deviceId() + " connected=" + connected + " mode=" + mode
                + " unlockedSlots=" + unlocked + " dropAcks=" + dropAcks
                + " codes=" + localCodes.size() + " codesVersion=" + codesVersion
                + " sensors=" + describeSensors();
    }

    private String describeSensors() {
        StringBuilder text = new StringBuilder("[");
        sensors.keySet().stream().sorted().forEach(slot -> {
            Sensors state = sensors.get(slot);
            if (text.length() > 1) {
                text.append(", ");
            }
            text.append(slot).append(":door=").append(state.doorOpen() ? "open" : "closed")
                    .append(",key=").append(state.keyPresent() ? "in" : "out");
        });
        return text.append(']').toString();
    }

    //an event for a slot this box does not have changes no sensor
    private void updateSensors(int slot, Boolean doorOpen, Boolean keyPresent) {
        sensors.computeIfPresent(slot, (number, current) -> new Sensors(
                doorOpen == null ? current.doorOpen() : doorOpen,
                keyPresent == null ? current.keyPresent() : keyPresent));
    }

    private boolean matches(int slot, String code, LocalCode entry) {
        String password = config.deviceId() + ":" + slot + ":" + code;
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), entry.salt(), entry.iterations(), entry.hash().length * 8);
        try {
            byte[] actual = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            return MessageDigest.isEqual(entry.hash(), actual);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("pbkdf2 is not available", ex);
        } finally {
            spec.clearPassword();
        }
    }

    private void reportOfflineUse(LocalCode entry) {
        ObjectNode message = base();
        message.put("type", "OFFLINE_CODE_USED");
        message.put("slot", entry.slot());
        message.put("occurredAt", clock.instant().toString());
        message.put("codeRef", entry.codeRef());
        message.put("outcome", "GRANTED");
        message.put("syncVersion", codesVersion);
        deliver(message);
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
            if ("TIME".equals(type)) {
                //the simulator always has the clock of the pc, the time is never acknowledged
                return;
            }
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
            case "SYNC_CODES" -> syncCodes(id, command);
            default -> rememberAndAck(id, new AckResult("REJECTED", "unsupported command " + type));
        }
    }

    //the list replaces the stored one all or nothing, an older version changes nothing
    private void syncCodes(String id, JsonNode command) {
        long version = command.path("version").asLong(-1);
        if (version < 0 || !command.path("codes").isArray()) {
            rememberAndAck(id, new AckResult("REJECTED", "invalid_code_list"));
            return;
        }
        if (version <= codesVersion) {
            say("older code list ignored");
            rememberAndAck(id, new AckResult("OK", null));
            return;
        }
        Map<String, LocalCode> next = new HashMap<>();
        try {
            for (JsonNode node : command.get("codes")) {
                if (!"PBKDF2-HMAC-SHA256".equals(node.path("algorithm").asText())) {
                    throw new IllegalArgumentException("unsupported algorithm");
                }
                LocalCode entry = new LocalCode(node.get("codeRef").asText(), node.get("slot").asInt(),
                        node.get("iterations").asInt(), Base64.getDecoder().decode(node.get("salt").asText()),
                        Base64.getDecoder().decode(node.get("hash").asText()),
                        Instant.parse(node.get("validFrom").asText()), Instant.parse(node.get("validUntil").asText()));
                next.put(entry.codeRef(), entry);
            }
        } catch (RuntimeException ex) {
            say("code list refused");
            rememberAndAck(id, new AckResult("REJECTED", "invalid_code_list"));
            return;
        }
        localCodes.clear();
        localCodes.putAll(next);
        consumedCodes.retainAll(next.keySet());
        codesVersion = version;
        say("code list version " + version + " stored with " + next.size() + " codes");
        rememberAndAck(id, new AckResult("OK", null));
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
        deliver(message);
    }

    //sent now when the link is up, kept until the link is back otherwise
    private void deliver(ObjectNode message) {
        String topic = Topics.of(config.deviceId(), Channel.EVENTS);
        if (connected) {
            send(topic, message, false);
        } else {
            synchronized (offlineEvents) {
                offlineEvents.add(new Outgoing(topic, message.toString()));
            }
            say("event " + message.path("type").asText() + " kept, link is down");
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

    //called by the timer, package visible for the tests
    void sendHeartbeat() {
        if (!connected) {
            return;
        }
        sendStatus(false);
    }

    //the snapshot goes only with the status at connect, the periodic heartbeat replaces the retained one
    private void sendStatus(boolean withSnapshot) {
        ObjectNode status = mapper.createObjectNode();
        status.put("online", true);
        status.put("firmware", FIRMWARE);
        status.put("mode", mode);
        status.put("at", clock.instant().toString());
        if (withSnapshot) {
            ArrayNode slots = status.putArray("slots");
            sensors.keySet().stream().sorted().forEach(slot -> {
                Sensors state = sensors.get(slot);
                ObjectNode entry = slots.addObject();
                entry.put("slot", slot);
                entry.put("doorOpen", state.doorOpen());
                entry.put("keyPresent", state.keyPresent());
            });
        }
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
