import { defineConfig, devices } from "@playwright/test";

process.env.SMARTKEY_API_URL ??= "http://127.0.0.1:8081";

export default defineConfig({
  testDir: "./e2e",
  use: { baseURL: process.env.PLAYWRIGHT_BASE_URL ?? "http://127.0.0.1:3000", ...devices["Desktop Chrome"] },
  webServer: process.env.PLAYWRIGHT_BASE_URL ? undefined : [
    { command: "node e2e/mock-api.mjs", url: "http://127.0.0.1:8081/ready", reuseExistingServer: !process.env.CI,
      timeout: 120_000 },
    { command: "node node_modules/next/dist/bin/next dev --hostname 127.0.0.1", url: "http://127.0.0.1:3000",
      env: { SMARTKEY_API_URL: "http://127.0.0.1:8081" }, reuseExistingServer: !process.env.CI, timeout: 120_000 },
  ],
});
