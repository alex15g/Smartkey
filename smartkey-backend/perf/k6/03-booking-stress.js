//booking stress: price quotes (read) and public bookings (write) at the same time
//20 percent of the booking attempts target one "hot" stay (same cabin, same dates): exactly one of them may succeed,
//the rest must be refused with 409; the database exclusion constraint and the cabin lock decide, never the test
//with the default rate limits most attempts end in 429, which proves the protection; raise the limits with
//perf/stack.ps1 up -BookingIpLimit N -BookingCabinLimit N to measure the database instead
import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';
import { BASE_URL, SLUG, CABIN_IDS, JSON_HEADERS, VUS, rampStages, randomInt, pick, stay } from './lib/config.js';
import { summarize } from './lib/summary.js';

const QUOTE_VUS = Number(__ENV.QUOTE_VUS || Math.max(1, Math.round(VUS / 2)));
const BOOKING_VUS = Number(__ENV.BOOKING_VUS || Math.max(1, Math.round(VUS / 2)));

const created = new Counter('booking_201_created');
const conflicts = new Counter('booking_409_conflict');
const limited = new Counter('booking_429_rate_limited');
const unexpected = new Counter('booking_unexpected_status');
const hotCreated = new Counter('hot_slot_201_created');
const hotConflicts = new Counter('hot_slot_409_conflict');

export const options = {
    scenarios: {
        quotes: { executor: 'ramping-vus', stages: rampStages(QUOTE_VUS), exec: 'quote' },
        bookings: { executor: 'ramping-vus', stages: rampStages(BOOKING_VUS), exec: 'book' },
    },
    summaryTrendStats: ['avg', 'min', 'med', 'max', 'p(90)', 'p(95)', 'p(99)'],
    thresholds: {
        'http_req_failed{scenario:quotes}': ['rate<0.01'],
        'http_req_duration{scenario:quotes}': ['p(95)<300'],
        'http_req_failed{scenario:bookings}': ['rate<0.01'],
        'http_req_duration{scenario:bookings}': ['p(95)<300'],
        booking_unexpected_status: ['count==0'],
        hot_slot_201_created: ['count<=1'],
    },
};

const BOOKED_OK = http.expectedStatuses(201, 409, 429);
const HOT_CABIN = CABIN_IDS[0];
const HOT_START_DAY = 800;

export function quote() {
    const window = stay(randomInt(45, 600), randomInt(2, 5));
    const response = http.get(BASE_URL + '/api/public/cabins/' + pick(CABIN_IDS) + '/quote?checkIn=' + window.checkIn +
        '&checkOut=' + window.checkOut + '&guests=' + randomInt(1, 4), { tags: { name: 'quote' } });
    check(response, { 'quote is 200': (r) => r.status === 200 });
}

export function book() {
    const hot = Math.random() < 0.2;
    const cabinId = hot ? HOT_CABIN : pick(CABIN_IDS);
    //the seeded confirmed stays end about 390 days from now, so free dates start after that
    const window = hot ? stay(HOT_START_DAY, 2) : stay(randomInt(395, 760), randomInt(2, 3));
    const unique = __VU + '-' + __ITER + '-' + Date.now();
    const body = JSON.stringify({
        propertySlug: SLUG,
        cabinId: cabinId,
        guestName: 'Perf Guest ' + unique,
        guestEmail: 'perf-' + unique + '@example.test',
        guestCount: 2,
        checkIn: window.checkIn,
        checkOut: window.checkOut,
        paymentMethod: 'CASH',
        termsVersion: 'demo-v1',
        cancellationPolicyVersion: 'demo-cancel-v1',
        termsAccepted: true,
        cancellationPolicyAccepted: true,
        privacyAccepted: true,
    });
    const response = http.post(BASE_URL + '/api/public/properties/' + SLUG + '/reservations', body, {
        headers: Object.assign({ 'Idempotency-Key': 'perf-' + unique }, JSON_HEADERS),
        tags: { name: hot ? 'booking_hot' : 'booking' },
        responseCallback: BOOKED_OK,
    });
    if (response.status === 201) {
        created.add(1);
        if (hot) hotCreated.add(1);
    } else if (response.status === 409) {
        conflicts.add(1);
        if (hot) hotConflicts.add(1);
    } else if (response.status === 429) {
        limited.add(1);
    } else {
        unexpected.add(1);
        if (__ENV.DEBUG) console.log('unexpected ' + response.status + ' ' + response.body);
    }
}

export function handleSummary(data) {
    return summarize(__ENV.RESULT_NAME || 'k6-03-booking-stress', data);
}
