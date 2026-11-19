import type { NextConfig } from "next";

const nextConfig: NextConfig = {
  //the docker image runs the minimal standalone server
  //no /api rewrite: browser api calls must reach the app/api route handler, which reads SMARTKEY_API_URL at runtime
  output: "standalone",
  async headers() {
    return [{
      source: "/reservations/:token*",
      headers: [
        { key: "Cache-Control", value: "no-store, private" },
        { key: "Referrer-Policy", value: "no-referrer" },
        { key: "X-Robots-Tag", value: "noindex, nofollow" },
      ],
    }];
  },
};

export default nextConfig;
