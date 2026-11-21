//writes the full k6 summary as json and prints a short table with the values that go into docs/performance-report.md
//the container mounts perf/results as /results
const TIMES = ['med', 'p(95)', 'p(99)', 'avg', 'max'];

function ms(value) {
    return value === undefined ? '-' : value.toFixed(1);
}

export function summarize(name, data) {
    const lines = [];
    lines.push('=== ' + name + ' ===');
    const duration = data.state && data.state.testRunDurationMs ? data.state.testRunDurationMs / 1000 : 0;
    lines.push('test run duration: ' + duration.toFixed(1) + ' s');
    const requests = data.metrics.http_reqs;
    if (requests) {
        lines.push('requests: ' + requests.values.count + ', throughput: ' + requests.values.rate.toFixed(1) + ' req/s');
    }
    const failed = data.metrics.http_req_failed;
    if (failed) {
        lines.push('failed (unexpected status): ' + (failed.values.rate * 100).toFixed(2) + ' %');
    }
    lines.push('');
    lines.push('latency in ms (' + TIMES.join(' / ') + ')');
    Object.keys(data.metrics).sort().forEach(function (key) {
        if (key.indexOf('http_req_duration') !== 0) return;
        const values = data.metrics[key].values;
        const flags = data.metrics[key].thresholds
            ? ' ' + Object.keys(data.metrics[key].thresholds).map(function (t) {
                return t + (data.metrics[key].thresholds[t].ok ? ' OK' : ' FAILED');
            }).join(', ')
            : '';
        lines.push('  ' + key + ': ' + TIMES.map(function (t) { return ms(values[t]); }).join(' / ') + flags);
    });
    lines.push('');
    Object.keys(data.metrics).sort().forEach(function (key) {
        const metric = data.metrics[key];
        if (metric.type === 'counter' && key.indexOf('http_') !== 0 && key.indexOf('data_') !== 0 && key.indexOf('iteration') !== 0) {
            lines.push('  ' + key + ': ' + metric.values.count);
        }
    });
    const files = {};
    files['/results/' + name + '.json'] = JSON.stringify(data, null, 2);
    files.stdout = lines.join('\n') + '\n';
    return files;
}
