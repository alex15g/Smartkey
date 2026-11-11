package com.smartkey.reservation;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.smartkey.cabin.domain.Cabin;
import com.smartkey.cabin.service.CabinService;
import com.smartkey.reservation.domain.ReservationSource;
import com.smartkey.reservation.service.CreateReservationCommand;
import com.smartkey.reservation.service.ReservationService;
import com.smartkey.shared.error.ConflictException;
import com.smartkey.support.PostgresTestBase;

class ReservationConcurrencyIntegrationTest extends PostgresTestBase {

    private static final int THREADS = 8;

    @Autowired
    private CabinService cabinService;

    @Autowired
    private ReservationService reservationService;

    @Test
    void onlyOneOfManyConcurrentRequestsWins() throws Exception {
        Cabin cabin = cabinService.create("cabin " + UUID.randomUUID(), null, 4);
        CreateReservationCommand command = new CreateReservationCommand(cabin.getId(), "ion popescu",
                "ion@example.com", 2, Instant.parse("2027-01-10T14:00:00Z"),
                Instant.parse("2027-01-12T11:00:00Z"), ReservationSource.MANUAL);

        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        CountDownLatch ready = new CountDownLatch(THREADS);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger conflicts = new AtomicInteger();

        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                go.await();
                try {
                    reservationService.create(command);
                    success.incrementAndGet();
                } catch (ConflictException ex) {
                    conflicts.incrementAndGet();
                }
                return null;
            }));
        }

        ready.await();
        go.countDown();
        for (Future<?> future : futures) {
            future.get(30, TimeUnit.SECONDS);
        }
        pool.shutdown();

        assertThat(success.get()).isEqualTo(1);
        assertThat(conflicts.get()).isEqualTo(THREADS - 1);
    }
}
