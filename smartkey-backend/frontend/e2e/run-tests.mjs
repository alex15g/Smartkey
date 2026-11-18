import { spawn } from "node:child_process";
import { setTimeout as delay } from "node:timers/promises";

const processes = [];
const baseUrl = "http://127.0.0.1:3000";
const apiUrl = "http://127.0.0.1:8081";
let shuttingDown = false;

function start(args, env = process.env) {
  const child = spawn(process.execPath, args, { env, stdio: "inherit", windowsHide: true });
  processes.push(child);
  return child;
}

async function waitFor(url, child, timeoutMs = 120_000) {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    if (child.exitCode !== null) throw new Error(`server exited before becoming ready: ${url}`);
    try {
      const response = await fetch(url);
      if (response.ok) return;
    } catch {
      //retry while the local test server starts
    }
    await delay(250);
  }
  throw new Error(`server did not become ready: ${url}`);
}

async function stop(child) {
  if (child.exitCode !== null) return;
  if (process.platform === "win32") {
    await new Promise((resolve) => {
      const killer = spawn("taskkill", ["/PID", String(child.pid), "/T", "/F"], {
        stdio: "ignore",
        windowsHide: true,
      });
      killer.once("error", resolve);
      killer.once("exit", resolve);
    });
  } else {
    child.kill("SIGTERM");
  }
  await Promise.race([
    new Promise((resolve) => child.once("exit", resolve)),
    delay(5_000),
  ]);
  if (child.exitCode === null) child.kill("SIGKILL");
}

async function shutdown() {
  if (shuttingDown) return;
  shuttingDown = true;
  await Promise.all(processes.slice().reverse().map(stop));
}

process.once("SIGINT", () => { void shutdown().finally(() => process.exit(130)); });
process.once("SIGTERM", () => { void shutdown().finally(() => process.exit(143)); });

try {
  const env = { ...process.env, SMARTKEY_API_URL: apiUrl };
  const mockApi = start(["e2e/mock-api.mjs"], env);
  await waitFor(`${apiUrl}/ready`, mockApi);
  const nextServer = start(["node_modules/next/dist/bin/next", "dev", "--hostname", "127.0.0.1"], env);
  await waitFor(baseUrl, nextServer);
  const testEnv = { ...env, PLAYWRIGHT_BASE_URL: baseUrl };
  const runner = start(["node_modules/@playwright/test/cli.js", "test", ...process.argv.slice(2)], testEnv);
  const exitCode = await new Promise((resolve, reject) => {
    runner.once("error", reject);
    runner.once("exit", (code, signal) => resolve(code ?? (signal ? 1 : 0)));
  });
  await shutdown();
  process.exitCode = exitCode;
} catch (error) {
  console.error(error instanceof Error ? error.message : "end-to-end test runner failed");
  await shutdown();
  process.exitCode = 1;
}
