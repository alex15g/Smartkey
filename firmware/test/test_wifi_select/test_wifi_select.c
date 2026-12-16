#include <unity.h>

#include "wifi_select.h"

#define WAIT WIFI_SELECT_BROKER_WAIT_MS

static wifi_select_t s;

void setUp(void) {
    wifi_select_init(&s, true);
}

void tearDown(void) {
}

//n failed attempts, returns how many of them changed the network
static int fail(int n) {
    int switches = 0;
    for (int i = 0; i < n; i++) {
        switches += wifi_select_failed(&s);
    }
    return switches;
}

//on the backup after the primary failed, connected at the given time
static void connect_on_backup(int64_t now_ms) {
    fail(WIFI_SELECT_ATTEMPTS);
    wifi_select_connected(&s, now_ms);
}

static bool force(wifi_select_mode_t mode, int64_t now_ms, bool *leave) {
    return wifi_select_force(&s, mode, now_ms, leave);
}

//order and failed attempts

static void test_starts_with_the_primary_in_auto(void) {
    TEST_ASSERT_EQUAL_INT(WIFI_NET_PRIMARY, wifi_select_current(&s));
    TEST_ASSERT_EQUAL_INT(WIFI_MODE_AUTO, wifi_select_mode(&s));
}

static void test_switches_after_three_failures(void) {
    TEST_ASSERT_EQUAL_INT(0, fail(WIFI_SELECT_ATTEMPTS - 1));
    TEST_ASSERT_EQUAL_INT(WIFI_NET_PRIMARY, wifi_select_current(&s));
    TEST_ASSERT_TRUE(wifi_select_failed(&s));
    TEST_ASSERT_EQUAL_INT(WIFI_NET_BACKUP, wifi_select_current(&s));
}

static void test_cycles_between_both_networks(void) {
    fail(WIFI_SELECT_ATTEMPTS);
    TEST_ASSERT_EQUAL_INT(WIFI_NET_BACKUP, wifi_select_current(&s));
    TEST_ASSERT_EQUAL_INT(1, fail(WIFI_SELECT_ATTEMPTS));
    TEST_ASSERT_EQUAL_INT(WIFI_NET_PRIMARY, wifi_select_current(&s));
    TEST_ASSERT_EQUAL_INT(1, fail(WIFI_SELECT_ATTEMPTS));
    TEST_ASSERT_EQUAL_INT(WIFI_NET_BACKUP, wifi_select_current(&s));
}

static void test_success_resets_the_count(void) {
    fail(WIFI_SELECT_ATTEMPTS - 1);
    wifi_select_connected(&s, 0);
    //the loss of the link is not an attempt
    TEST_ASSERT_FALSE(wifi_select_failed(&s));
    TEST_ASSERT_EQUAL_INT(0, fail(WIFI_SELECT_ATTEMPTS - 1));
    TEST_ASSERT_EQUAL_INT(WIFI_NET_PRIMARY, wifi_select_current(&s));
    TEST_ASSERT_TRUE(wifi_select_failed(&s));
}

static void test_lost_link_gets_three_attempts_on_the_same_network(void) {
    wifi_select_connected(&s, 0);
    TEST_ASSERT_FALSE(wifi_select_failed(&s));
    TEST_ASSERT_EQUAL_INT(0, fail(WIFI_SELECT_ATTEMPTS - 1));
    TEST_ASSERT_EQUAL_INT(WIFI_NET_PRIMARY, wifi_select_current(&s));
    TEST_ASSERT_TRUE(wifi_select_failed(&s));
    TEST_ASSERT_EQUAL_INT(WIFI_NET_BACKUP, wifi_select_current(&s));
}

//without a backup network: the behaviour from before the backup existed

static void test_without_backup_keeps_the_primary_forever(void) {
    wifi_select_init(&s, false);
    TEST_ASSERT_EQUAL_INT(0, fail(1000));
    TEST_ASSERT_EQUAL_INT(WIFI_NET_PRIMARY, wifi_select_current(&s));
    wifi_select_connected(&s, 0);
    TEST_ASSERT_FALSE(wifi_select_failed(&s));
    TEST_ASSERT_EQUAL_INT(0, fail(1000));
    TEST_ASSERT_EQUAL_INT(WIFI_NET_PRIMARY, wifi_select_current(&s));
}

static void test_without_backup_never_leaves_for_a_missing_broker(void) {
    wifi_select_init(&s, false);
    wifi_select_connected(&s, 0);
    TEST_ASSERT_FALSE(wifi_select_broker(&s, false, WAIT));
    TEST_ASSERT_FALSE(wifi_select_broker(&s, false, 100LL * WAIT));
    TEST_ASSERT_EQUAL_INT(WIFI_NET_PRIMARY, wifi_select_current(&s));
    //the link is still counted as working, its loss is not an attempt
    TEST_ASSERT_FALSE(wifi_select_failed(&s));
}

static void test_without_backup_refuses_the_backup_and_keeps_the_primary(void) {
    bool leave = true;
    wifi_select_init(&s, false);
    wifi_select_connected(&s, 0);
    TEST_ASSERT_FALSE(force(WIFI_MODE_BACKUP, 0, &leave));
    TEST_ASSERT_FALSE(leave);
    TEST_ASSERT_EQUAL_INT(WIFI_MODE_AUTO, wifi_select_mode(&s));
    TEST_ASSERT_TRUE(force(WIFI_MODE_PRIMARY, 0, &leave));
    TEST_ASSERT_FALSE(leave);
    TEST_ASSERT_TRUE(force(WIFI_MODE_AUTO, 0, &leave));
    TEST_ASSERT_FALSE(leave);
    TEST_ASSERT_EQUAL_INT(WIFI_NET_PRIMARY, wifi_select_current(&s));
}

//the broker decides the network

static void test_leaves_after_sixty_seconds_without_broker(void) {
    wifi_select_connected(&s, 1000);
    TEST_ASSERT_FALSE(wifi_select_broker(&s, false, 1000));
    TEST_ASSERT_FALSE(wifi_select_broker(&s, false, 1000 + WAIT - 1));
    TEST_ASSERT_EQUAL_INT(WIFI_NET_PRIMARY, wifi_select_current(&s));
    TEST_ASSERT_TRUE(wifi_select_broker(&s, false, 1000 + WAIT));
    TEST_ASSERT_EQUAL_INT(WIFI_NET_BACKUP, wifi_select_current(&s));
}

static void test_session_restarts_the_wait(void) {
    wifi_select_connected(&s, 0);
    TEST_ASSERT_FALSE(wifi_select_broker(&s, true, WAIT - 1));
    TEST_ASSERT_FALSE(wifi_select_broker(&s, false, WAIT));
    TEST_ASSERT_FALSE(wifi_select_broker(&s, false, 2LL * WAIT - 2));
    TEST_ASSERT_TRUE(wifi_select_broker(&s, false, 2LL * WAIT - 1));
}

static void test_lost_session_starts_a_new_wait(void) {
    wifi_select_connected(&s, 0);
    for (int64_t t = 0; t <= 10LL * WAIT; t += 1000) {
        TEST_ASSERT_FALSE(wifi_select_broker(&s, true, t));
    }
    //the laptop went to the other network at 10 waits
    TEST_ASSERT_FALSE(wifi_select_broker(&s, false, 11LL * WAIT - 1000 - 1));
    TEST_ASSERT_TRUE(wifi_select_broker(&s, false, 11LL * WAIT));
}

static void test_leaving_is_not_a_failed_attempt(void) {
    wifi_select_connected(&s, 0);
    TEST_ASSERT_TRUE(wifi_select_broker(&s, false, WAIT));
    //no second leave before the disconnect
    TEST_ASSERT_FALSE(wifi_select_broker(&s, false, 5LL * WAIT));
    TEST_ASSERT_FALSE(wifi_select_failed(&s));
    //the backup still gets all its attempts
    TEST_ASSERT_EQUAL_INT(0, fail(WIFI_SELECT_ATTEMPTS - 1));
    TEST_ASSERT_EQUAL_INT(WIFI_NET_BACKUP, wifi_select_current(&s));
}

static void test_no_wait_without_wifi(void) {
    TEST_ASSERT_FALSE(wifi_select_broker(&s, false, 10LL * WAIT));
    fail(1);
    TEST_ASSERT_FALSE(wifi_select_broker(&s, false, 20LL * WAIT));
    TEST_ASSERT_EQUAL_INT(WIFI_NET_PRIMARY, wifi_select_current(&s));
}

static void test_the_wait_starts_when_the_wifi_connects(void) {
    wifi_select_connected(&s, 0);
    TEST_ASSERT_FALSE(wifi_select_failed(&s));
    //a long reconnect on the same network does not use up the wait
    wifi_select_connected(&s, 5LL * WAIT);
    TEST_ASSERT_FALSE(wifi_select_broker(&s, false, 6LL * WAIT - 1));
    TEST_ASSERT_TRUE(wifi_select_broker(&s, false, 6LL * WAIT));
}

static void test_follows_the_laptop_both_ways(void) {
    //at home with the broker
    wifi_select_connected(&s, 0);
    TEST_ASSERT_FALSE(wifi_select_broker(&s, true, 1000));
    //the laptop moves to the hotspot
    TEST_ASSERT_TRUE(wifi_select_broker(&s, false, 1000 + WAIT));
    TEST_ASSERT_FALSE(wifi_select_failed(&s));
    wifi_select_connected(&s, 70000);
    TEST_ASSERT_EQUAL_INT(WIFI_NET_BACKUP, wifi_select_current(&s));
    TEST_ASSERT_FALSE(wifi_select_broker(&s, true, 75000));
    //the laptop goes home, the hotspot stays on
    TEST_ASSERT_TRUE(wifi_select_broker(&s, false, 75000 + WAIT));
    TEST_ASSERT_FALSE(wifi_select_failed(&s));
    wifi_select_connected(&s, 150000);
    TEST_ASSERT_EQUAL_INT(WIFI_NET_PRIMARY, wifi_select_current(&s));
}

static void test_stays_on_the_backup_while_it_has_a_session(void) {
    connect_on_backup(0);
    //no scan and no look back: the primary is not tried while the broker answers here
    for (int64_t t = 0; t <= 200LL * WAIT; t += 1000) {
        TEST_ASSERT_FALSE(wifi_select_broker(&s, true, t));
    }
    TEST_ASSERT_EQUAL_INT(WIFI_NET_BACKUP, wifi_select_current(&s));
}

static void test_backup_lost_goes_home_after_three_failures(void) {
    connect_on_backup(0);
    TEST_ASSERT_FALSE(wifi_select_broker(&s, true, 1000));
    //the hotspot is turned off
    TEST_ASSERT_FALSE(wifi_select_failed(&s));
    TEST_ASSERT_EQUAL_INT(1, fail(WIFI_SELECT_ATTEMPTS));
    TEST_ASSERT_EQUAL_INT(WIFI_NET_PRIMARY, wifi_select_current(&s));
}

static void test_laptop_off_keeps_cycling(void) {
    //home without a broker, then a hotspot that is off, then home again
    wifi_select_connected(&s, 0);
    TEST_ASSERT_TRUE(wifi_select_broker(&s, false, WAIT));
    TEST_ASSERT_FALSE(wifi_select_failed(&s));
    TEST_ASSERT_EQUAL_INT(1, fail(WIFI_SELECT_ATTEMPTS));
    TEST_ASSERT_EQUAL_INT(WIFI_NET_PRIMARY, wifi_select_current(&s));
    wifi_select_connected(&s, 2LL * WAIT);
    TEST_ASSERT_TRUE(wifi_select_broker(&s, false, 3LL * WAIT));
    TEST_ASSERT_EQUAL_INT(WIFI_NET_BACKUP, wifi_select_current(&s));
}

//forcing a network for tests

static void test_force_backup_leaves_the_primary(void) {
    bool leave = false;
    wifi_select_connected(&s, 0);
    TEST_ASSERT_TRUE(force(WIFI_MODE_BACKUP, 1000, &leave));
    TEST_ASSERT_TRUE(leave);
    TEST_ASSERT_EQUAL_INT(WIFI_MODE_BACKUP, wifi_select_mode(&s));
    TEST_ASSERT_EQUAL_INT(WIFI_NET_BACKUP, wifi_select_current(&s));
    //the disconnect it causes is not a failed attempt
    TEST_ASSERT_FALSE(wifi_select_failed(&s));
}

static void test_force_on_the_same_network_does_not_leave(void) {
    bool leave = true;
    wifi_select_connected(&s, 0);
    TEST_ASSERT_TRUE(force(WIFI_MODE_PRIMARY, 0, &leave));
    TEST_ASSERT_FALSE(leave);
    TEST_ASSERT_EQUAL_INT(WIFI_NET_PRIMARY, wifi_select_current(&s));
}

static void test_forced_network_ignores_failures(void) {
    bool leave;
    force(WIFI_MODE_BACKUP, 0, &leave);
    TEST_ASSERT_EQUAL_INT(0, fail(100));
    TEST_ASSERT_EQUAL_INT(WIFI_NET_BACKUP, wifi_select_current(&s));
}

static void test_forced_network_ignores_the_broker(void) {
    bool leave;
    force(WIFI_MODE_PRIMARY, 0, &leave);
    wifi_select_connected(&s, 0);
    TEST_ASSERT_FALSE(wifi_select_broker(&s, false, 100LL * WAIT));
    TEST_ASSERT_EQUAL_INT(WIFI_NET_PRIMARY, wifi_select_current(&s));
}

static void test_force_while_trying_drops_the_attempt(void) {
    bool leave = false;
    fail(1);
    TEST_ASSERT_TRUE(force(WIFI_MODE_BACKUP, 0, &leave));
    TEST_ASSERT_TRUE(leave);
    //the aborted attempt is not counted in the forced mode either
    TEST_ASSERT_FALSE(wifi_select_failed(&s));
    TEST_ASSERT_EQUAL_INT(WIFI_NET_BACKUP, wifi_select_current(&s));
}

static void test_auto_resumes_from_the_current_network_with_a_full_wait(void) {
    bool leave = true;
    force(WIFI_MODE_BACKUP, 0, &leave);
    wifi_select_failed(&s);
    wifi_select_connected(&s, 1000);
    TEST_ASSERT_TRUE(force(WIFI_MODE_AUTO, 10LL * WAIT, &leave));
    TEST_ASSERT_FALSE(leave);
    TEST_ASSERT_EQUAL_INT(WIFI_MODE_AUTO, wifi_select_mode(&s));
    TEST_ASSERT_EQUAL_INT(WIFI_NET_BACKUP, wifi_select_current(&s));
    TEST_ASSERT_FALSE(wifi_select_broker(&s, false, 11LL * WAIT - 1));
    TEST_ASSERT_TRUE(wifi_select_broker(&s, false, 11LL * WAIT));
    TEST_ASSERT_EQUAL_INT(WIFI_NET_PRIMARY, wifi_select_current(&s));
}

static void test_auto_counts_failures_again(void) {
    bool leave;
    force(WIFI_MODE_PRIMARY, 0, &leave);
    fail(10);
    force(WIFI_MODE_AUTO, 0, &leave);
    TEST_ASSERT_EQUAL_INT(0, fail(WIFI_SELECT_ATTEMPTS - 1));
    TEST_ASSERT_TRUE(wifi_select_failed(&s));
    TEST_ASSERT_EQUAL_INT(WIFI_NET_BACKUP, wifi_select_current(&s));
}

int main(void) {
    UNITY_BEGIN();
    RUN_TEST(test_starts_with_the_primary_in_auto);
    RUN_TEST(test_switches_after_three_failures);
    RUN_TEST(test_cycles_between_both_networks);
    RUN_TEST(test_success_resets_the_count);
    RUN_TEST(test_lost_link_gets_three_attempts_on_the_same_network);
    RUN_TEST(test_without_backup_keeps_the_primary_forever);
    RUN_TEST(test_without_backup_never_leaves_for_a_missing_broker);
    RUN_TEST(test_without_backup_refuses_the_backup_and_keeps_the_primary);
    RUN_TEST(test_leaves_after_sixty_seconds_without_broker);
    RUN_TEST(test_session_restarts_the_wait);
    RUN_TEST(test_lost_session_starts_a_new_wait);
    RUN_TEST(test_leaving_is_not_a_failed_attempt);
    RUN_TEST(test_no_wait_without_wifi);
    RUN_TEST(test_the_wait_starts_when_the_wifi_connects);
    RUN_TEST(test_follows_the_laptop_both_ways);
    RUN_TEST(test_stays_on_the_backup_while_it_has_a_session);
    RUN_TEST(test_backup_lost_goes_home_after_three_failures);
    RUN_TEST(test_laptop_off_keeps_cycling);
    RUN_TEST(test_force_backup_leaves_the_primary);
    RUN_TEST(test_force_on_the_same_network_does_not_leave);
    RUN_TEST(test_forced_network_ignores_failures);
    RUN_TEST(test_forced_network_ignores_the_broker);
    RUN_TEST(test_force_while_trying_drops_the_attempt);
    RUN_TEST(test_auto_resumes_from_the_current_network_with_a_full_wait);
    RUN_TEST(test_auto_counts_failures_again);
    return UNITY_END();
}
