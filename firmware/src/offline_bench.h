#ifndef OFFLINE_BENCH_H
#define OFFLINE_BENCH_H

//dev only, built when OFFLINE_BENCH_ITERATIONS in app_config.h is above 0
//times every pbkdf2 variant on a fixed fake input, at priority 0 and at the task's own priority
void offline_bench_run(void);

#endif
