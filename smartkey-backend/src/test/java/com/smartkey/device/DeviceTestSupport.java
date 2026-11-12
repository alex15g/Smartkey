package com.smartkey.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.smartkey.device.domain.DeviceCommand;
import com.smartkey.device.domain.DeviceCommandRepository;
import com.smartkey.device.domain.DeviceEvent;
import com.smartkey.device.domain.DeviceEventRepository;
import com.smartkey.device.domain.EventType;
import com.smartkey.device.domain.KeyBox;
import com.smartkey.device.domain.KeyBoxRepository;
import com.smartkey.device.domain.Slot;
import com.smartkey.device.domain.SlotRepository;
import com.smartkey.device.protocol.Channel;
import com.smartkey.device.protocol.Topics;
import com.smartkey.device.service.CommandPublisher;
import com.smartkey.device.service.DeviceMessageRouter;
import com.smartkey.reservation.domain.Reservation;
import com.smartkey.reservation.domain.ReservationRepository;
import com.smartkey.support.PostgresTestBase;

//shared steps of the device tests: an owner with a cabin, a box with a slot and a stay
//the broker is replaced by a mock, messages enter through the router like they do from mqtt
@AutoConfigureMockMvc
abstract class DeviceTestSupport extends PostgresTestBase {

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected ObjectMapper objectMapper;

    @Autowired
    protected DeviceMessageRouter router;

    @Autowired
    protected DeviceCommandRepository commandRepository;

    @Autowired
    protected DeviceEventRepository eventRepository;

    @Autowired
    protected KeyBoxRepository boxRepository;

    @Autowired
    protected SlotRepository slotRepository;

    @Autowired
    protected ReservationRepository reservationRepository;

    @Autowired
    protected JdbcTemplate jdbc;

    @MockitoBean
    protected CommandPublisher publisher;

    //the database lives between runs, commands left open by older tests must not be picked up by the jobs
    @BeforeEach
    void closeOpenCommands() {
        jdbc.update("update device_commands set status = 'EXPIRED' where status in ('PENDING', 'SENT')");
    }

    protected record Setup(String token, String cabinId, String reservationId, String keyBoxId, String deviceId) {
    }

    protected Setup setupStay(Instant checkIn, Instant checkOut) throws Exception {
        String token = registerAndGetToken();
        String cabinId = createCabin(token);
        String keyBoxId = registerBox(token, newDeviceId());
        assignSlot(token, keyBoxId, 1, cabinId);
        String reservationId = createReservation(token, cabinId, checkIn, checkOut);
        return new Setup(token, cabinId, reservationId, keyBoxId, deviceIdOf(keyBoxId));
    }

    protected Setup setupAroundNow() throws Exception {
        return setupStay(Instant.now().minus(1, ChronoUnit.HOURS), Instant.now().plus(1, ChronoUnit.DAYS));
    }

    protected String newDeviceId() {
        return "box-" + UUID.randomUUID().toString().substring(0, 8);
    }

    protected String registerAndGetToken() throws Exception {
        String body = """
                {"email":"owner-%s@example.com","password":"a-very-strong-test-password","propertyName":"test property"}
                """.formatted(UUID.randomUUID());
        MvcResult result = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn();
        return readField(result, "accessToken");
    }

    protected String createCabin(String token) throws Exception {
        MvcResult result = mvc.perform(post("/api/cabins").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"cabana lac\",\"description\":\"langa lac\",\"capacity\":4}"))
                .andExpect(status().isCreated()).andReturn();
        return readField(result, "id");
    }

    protected String registerBox(String token, String deviceId) throws Exception {
        MvcResult result = mvc.perform(post("/api/key-boxes").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"deviceId\":\"" + deviceId + "\",\"name\":\"main box\"}"))
                .andExpect(status().isCreated()).andReturn();
        return readField(result, "id");
    }

    protected void assignSlot(String token, String keyBoxId, int slotNumber, String cabinId) throws Exception {
        mvc.perform(post("/api/key-boxes/" + keyBoxId + "/slots").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"slotNumber\":" + slotNumber + ",\"cabinId\":\"" + cabinId + "\"}"))
                .andExpect(status().isCreated());
    }

    protected String createReservation(String token, String cabinId, Instant checkIn, Instant checkOut) throws Exception {
        String body = """
                {"cabinId":"%s","guestName":"ion popescu","guestEmail":"ion@example.com","guestCount":2,
                 "checkIn":"%s","checkOut":"%s"}
                """.formatted(cabinId, checkIn.truncatedTo(ChronoUnit.SECONDS), checkOut.truncatedTo(ChronoUnit.SECONDS));
        MvcResult result = mvc.perform(post("/api/reservations/manual").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn();
        return readField(result, "id");
    }

    protected String issueCode(Setup setup) throws Exception {
        MvcResult result = mvc.perform(post("/api/reservations/" + setup.reservationId() + "/access-code")
                        .header("Authorization", "Bearer " + setup.token()))
                .andExpect(status().isCreated()).andReturn();
        return readField(result, "arrivalCode");
    }

    protected String issueDepartureCode(Setup setup) throws Exception {
        MvcResult result = mvc.perform(post("/api/reservations/" + setup.reservationId() + "/access-code")
                        .header("Authorization", "Bearer " + setup.token()))
                .andExpect(status().isCreated()).andReturn();
        return readField(result, "departureCode");
    }

    //messages from the box

    protected String scanJson(int slot, String code) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("messageId", UUID.randomUUID().toString());
        node.put("slot", slot);
        node.put("code", code);
        node.put("scannedAt", Instant.now().toString());
        return node.toString();
    }

    protected void scan(Setup setup, String code) {
        router.route(Topics.of(setup.deviceId(), Channel.SCAN), scanJson(1, code));
    }

    protected void sendEvent(Setup setup, EventType type, Integer slot, Instant occurredAt) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("messageId", UUID.randomUUID().toString());
        node.put("type", type.name());
        if (slot != null) {
            node.put("slot", slot);
        }
        node.put("occurredAt", occurredAt.toString());
        router.route(Topics.of(setup.deviceId(), Channel.EVENTS), node.toString());
    }

    protected void sendEvent(Setup setup, EventType type, Integer slot) {
        sendEvent(setup, type, slot, Instant.now());
    }

    protected void sendAck(Setup setup, UUID commandId, String status) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("messageId", UUID.randomUUID().toString());
        node.put("commandId", commandId.toString());
        node.put("status", status);
        router.route(Topics.of(setup.deviceId(), Channel.ACKS), node.toString());
    }

    protected void sendStatus(Setup setup, String json) {
        router.route(Topics.of(setup.deviceId(), Channel.STATUS), json);
    }

    //what the backend stored

    protected List<DeviceCommand> commandsOf(Setup setup) {
        return commandRepository.findByKeyBoxIdOrderByCreatedAtDesc(UUID.fromString(setup.keyBoxId()), PageRequest.of(0, 20));
    }

    protected DeviceCommand latestCommand(Setup setup) {
        List<DeviceCommand> commands = commandsOf(setup);
        assertThat(commands).isNotEmpty();
        return commands.get(0);
    }

    protected DeviceCommand reload(DeviceCommand command) {
        return commandRepository.findById(command.getId()).orElseThrow();
    }

    protected List<EventType> eventTypesOf(Setup setup) {
        return eventRepository.findByKeyBoxIdOrderByOccurredAtDesc(UUID.fromString(setup.keyBoxId()), PageRequest.of(0, 50))
                .stream().map(DeviceEvent::getType).toList();
    }

    protected Slot slotOf(Setup setup) {
        return slotRepository.findByKeyBoxIdAndSlotNumber(UUID.fromString(setup.keyBoxId()), 1).orElseThrow();
    }

    protected KeyBox boxOf(Setup setup) {
        return boxRepository.findById(UUID.fromString(setup.keyBoxId())).orElseThrow();
    }

    protected Reservation reservationOf(Setup setup) {
        return reservationRepository.findById(UUID.fromString(setup.reservationId())).orElseThrow();
    }

    protected String readField(MvcResult result, String field) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString()).get(field).asText();
    }

    private String deviceIdOf(String keyBoxId) {
        return boxRepository.findById(UUID.fromString(keyBoxId)).orElseThrow().getDeviceId();
    }
}
