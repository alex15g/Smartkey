//shared settings and helpers for the CT15 load tests, every value comes from -e variables set by run.ps1
export const BASE_URL = __ENV.BASE_URL || 'http://host.docker.internal:8080';
export const SLUG = __ENV.PROPERTY_SLUG || 'cabana-molid-apuseni';
export const CABIN_IDS = (__ENV.CABIN_IDS || '').split(',').filter((id) => id.length > 0);

//cursors arrive as "pos|at|id;pos|at|id", the same shape for events and alerts
export function parseCursors(text) {
    return (text || '').split(';').filter((item) => item.length > 0).map((item) => {
        const parts = item.split('|');
        return { pos: Number(parts[0]), at: parts[1], id: parts[2] };
    });
}
export const VUS = Number(__ENV.VUS || 20);
export const DURATION = __ENV.DURATION || '60s';

//ramp up, hold, ramp down: the numbers in the report come from the hold phase and the ramps together
export function rampStages(vus = VUS) {
    return [
        { duration: '15s', target: vus },
        { duration: DURATION, target: vus },
        { duration: '10s', target: 0 },
    ];
}

export function randomInt(min, max) {
    return Math.floor(Math.random() * (max - min + 1)) + min;
}

export function pick(list) {
    return list[randomInt(0, list.length - 1)];
}

function pad(value) {
    return value < 10 ? '0' + value : '' + value;
}

export function isoDate(daysFromToday) {
    const date = new Date(Date.now() + daysFromToday * 86400000);
    return date.getUTCFullYear() + '-' + pad(date.getUTCMonth() + 1) + '-' + pad(date.getUTCDate());
}

function lastSunday(year, monthIndex) {
    const lastDay = new Date(Date.UTC(year, monthIndex + 1, 0));
    return new Date(Date.UTC(year, monthIndex, lastDay.getUTCDate() - lastDay.getUTCDay()));
}

//Europe/Bucharest: UTC+3 from the last Sunday of March to the last Sunday of October, UTC+2 otherwise
function bucharestOffsetHours(date) {
    const year = date.getUTCFullYear();
    const summerStart = lastSunday(year, 2);
    const summerEnd = lastSunday(year, 9);
    return date >= summerStart && date < summerEnd ? 3 : 2;
}

function localInstant(daysFromToday, hour) {
    const day = new Date(Date.now() + daysFromToday * 86400000);
    const utcHour = hour - bucharestOffsetHours(day);
    return day.getUTCFullYear() + '-' + pad(day.getUTCMonth() + 1) + '-' + pad(day.getUTCDate()) + 'T' + pad(utcHour) + ':00:00Z';
}

//the property accepts only its own local check-in (15:00) and check-out (11:00) times
export function stay(startDay, nights) {
    return { checkIn: localInstant(startDay, 15), checkOut: localInstant(startDay + nights, 11) };
}

export const JSON_HEADERS = { 'Content-Type': 'application/json' };
