package com.smartkey.device.service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

//mqtt qos 1 can deliver a message twice, the first insert wins
//it runs in the transaction of the handler, so a failed handler does not burn the id
@Component
public class MessageDeduplicator {

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public MessageDeduplicator(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    //true only the first time an id is seen
    public boolean firstTime(UUID messageId) {
        int inserted = jdbc.update(
                "insert into processed_messages (message_id, received_at) values (?, ?) on conflict do nothing",
                messageId, Timestamp.from(clock.instant()));
        return inserted == 1;
    }

    public int purgeOlderThan(Instant before) {
        return jdbc.update("delete from processed_messages where received_at < ?", Timestamp.from(before));
    }
}
