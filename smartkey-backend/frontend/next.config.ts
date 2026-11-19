import type { NextConfig } from "next";

const backend = process.env.SMARTKEY_API_URL ?? "http://localhost:8080";

const nextConfig: NextConfig = {
  //the docker image runs the minimal standalone server, the api rewrite target is fixed at build time
  output: "standalone",
  async rewrites() {
    return [{ source: "/api/:path*", destination: `${backend}/api/:path*` }];
  },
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
