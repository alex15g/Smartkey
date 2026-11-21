//public site read path: cabin list, cabin detail, availability calendar and cabin search (no login, no rate limit)
import http from 'k6/http';
import { check } from 'k6';
import { BASE_URL, SLUG, CABIN_IDS, rampStages, randomInt, pick, isoDate } from './lib/config.js';
import { summarize } from './lib/summary.js';

export const options = {
    stages: rampStages(),
    summaryTrendStats: ['avg', 'min', 'med', 'max', 'p(90)', 'p(95)', 'p(99)'],
    thresholds: {
        http_req_failed: ['rate<0.01'],
        'http_req_duration{name:cabins}': ['p(95)<300'],
        'http_req_duration{name:cabin}': ['p(95)<300'],
        'http_req_duration{name:availability}': ['p(95)<300'],
        'http_req_duration{name:search}': ['p(95)<300'],
    },
};

const PUBLIC = BASE_URL + '/api/public/properties/' + SLUG;

function listCabins() {
    return http.get(PUBLIC + '/cabins', { tags: { name: 'cabins' } });
}

function cabinDetail() {
    return http.get(PUBLIC + '/cabins/' + pick(CABIN_IDS), { tags: { name: 'cabin' } });
}

//a month of the calendar, starting somewhere in the next ten months
function availability() {
    const from = randomInt(1, 300);
    return http.get(PUBLIC + '/cabins/' + pick(CABIN_IDS) + '/availability?from=' + isoDate(from) + '&to=' + isoDate(from + 31),
        { tags: { name: 'availability' } });
}

function search() {
    const checkIn = randomInt(1, 330);
    const nights = randomInt(2, 7);
    return http.get(PUBLIC + '/search?checkIn=' + isoDate(checkIn) + '&checkOut=' + isoDate(checkIn + nights) + '&guests=' + randomInt(1, 4),
        { tags: { name: 'search' } });
}

export default function () {
    //mix: 15 percent list, 10 percent detail, 35 percent calendar, 40 percent search
    const roll = Math.random();
    const response = roll < 0.15 ? listCabins() : roll < 0.25 ? cabinDetail() : roll < 0.60 ? availability() : search();
    check(response, { 'status is 200': (r) => r.status === 200 });
    //run with -e DEBUG=1 to see which requests were refused
    if (response.status !== 200 && __ENV.DEBUG) console.log(response.status + ' ' + response.url + ' ' + response.body);
}

export function handleSummary(data) {
    return summarize(__ENV.RESULT_NAME || 'k6-01-public-availability', data);
}
