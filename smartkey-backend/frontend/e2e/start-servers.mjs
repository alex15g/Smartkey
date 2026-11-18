import { spawn } from "node:child_process";
import { setTimeout as delay } from "node:timers/promises";
import { fileURLToPath } from "node:url";

const root = fileURLToPath(new URL("../", import.meta.url));
const children = [];
let stopping = false;

function start(script, env = process.env) {
  const child = spawn(process.execPath, [script], { cwd: root, env, stdio: "inherit" });
  children.push(child);
  return child;
}

async function waitFor(url, child) {
  const deadline = Date.now() + 60000;
  while (Date.now() < deadline) {
    if (child.exitCode !== null) throw new Error(`server process exited before ${url} was ready`);
    try {
      await fetch(url);
      return;
    } catch {
      await delay(250);
    }
  }
  throw new Error(`server did not become ready: ${url}`);
}

async function stop(code = 0) {
  if (stopping) return;
  stopping = true;
  for (const child of children) {
    if (child.exitCode === null) child.kill();
  }
  await delay(250);
  process.exit(code);
}

process.on("SIGINT", () => void stop(0));
process.on("SIGTERM", () => void stop(0));

try {
  const mock = start("e2e/mock-api.mjs");
  await waitFor("http://127.0.0.1:8081/ready", mock);
  const next = start("node_modules/next/dist/bin/next", {
    ...process.env,
    SMARTKEY_API_URL: "http://127.0.0.1:8081",
  });
  await waitFor("http://localhost:3000", next);
  next.once("exit", (code) => { if (!stopping) void stop(code ?? 1); });
  mock.once("exit", (code) => { if (!stopping) void stop(code ?? 1); });
  await new Promise(() => {});
} catch (error) {
  process.stderr.write(`${error instanceof Error ? error.message : "E2E server startup failed"}\n`);
  await stop(1);
}
