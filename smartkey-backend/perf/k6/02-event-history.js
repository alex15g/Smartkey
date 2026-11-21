//owner event history: GET /api/key-boxes/{id}/events and /alerts at several depths of a 1,000,000 row box
//the cursors (beforeAt, beforeId) are read from the database by stack.ps1 because walking 990,000 rows through the api
//would take longer than the test; every iteration requests one page at a randomly chosen depth
import http from 'k6/http';
import { check } from 'k6';
import { BASE_URL, JSON_HEADERS, rampStages, pick, parseCursors } from './lib/config.js';
import { summarize } from './lib/summary.js';

const KEY_BOX_ID = __ENV.KEY_BOX_ID;
//MAX_DEPTH limits the pages to the first N rows (0 = all depths), used to separate shallow load from deep pages
const MAX_DEPTH = Number(__ENV.MAX_DEPTH || 0);
const withinDepth = (cursor) => MAX_DEPTH === 0 || cursor.pos <= MAX_DEPTH;
const EVENT_CURSORS = [{ pos: 0 }].concat(parseCursors(__ENV.EVENT_CURSORS)).filter(withinDepth);
const ALERT_CURSORS = [{ pos: 0 }].concat(parseCursors(__ENV.ALERT_CURSORS)).filter(withinDepth);

const thresholds = { http_req_failed: ['rate<0.01'], 'http_req_duration{kind:events}': ['p(95)<200'], 'http_req_duration{kind:alerts}': ['p(95)<200'] };
EVENT_CURSORS.forEach((c) => { thresholds['http_req_duration{kind:events,depth:' + c.pos + '}'] = ['p(95)<200']; });
ALERT_CURSORS.forEach((c) => { thresholds['http_req_duration{kind:alerts,depth:' + c.pos + '}'] = ['p(95)<200']; });

export const options = {
    stages: rampStages(),
    summaryTrendStats: ['avg', 'min', 'med', 'max', 'p(90)', 'p(95)', 'p(99)'],
    thresholds: thresholds,
    setupTimeout: '60s',
};

export function setup() {
    const login = http.post(BASE_URL + '/api/auth/login',
        JSON.stringify({ email: __ENV.OWNER_EMAIL, password: __ENV.OWNER_PASSWORD }), { headers: JSON_HEADERS });
    if (login.status !== 200) throw new Error('login failed with status ' + login.status);
    return { token: login.json('accessToken') };
}

function page(kind, cursor, token) {
    let url = BASE_URL + '/api/key-boxes/' + KEY_BOX_ID + '/' + kind + '?limit=50';
    if (cursor.pos > 0) url += '&beforeAt=' + encodeURIComponent(cursor.at) + '&beforeId=' + cursor.id;
    return http.get(url, {
        headers: { Authorization: 'Bearer ' + token },
        tags: { name: kind, kind: kind, depth: '' + cursor.pos },
    });
}

export default function (data) {
    const alerts = Math.random() < 0.25;
    const response = alerts ? page('alerts', pick(ALERT_CURSORS), data.token) : page('events', pick(EVENT_CURSORS), data.token);
    check(response, {
        'status is 200': (r) => r.status === 200,
        'page has rows': (r) => r.status === 200 && r.json().length > 0,
    });
}

export function handleSummary(data) {
    return summarize(__ENV.RESULT_NAME || 'k6-02-event-history', data);
}
