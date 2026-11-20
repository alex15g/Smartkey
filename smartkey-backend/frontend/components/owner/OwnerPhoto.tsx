"use client";

import { useEffect, useState } from "react";
import Image from "next/image";
import { useAuth } from "../../lib/auth";
import { useT } from "../../lib/i18n/context";

export function OwnerPhoto({ src, alt }: { src: string; alt: string }) {
  const { accessToken, refresh } = useAuth();
  const t = useT();
  const [imageUrl, setImageUrl] = useState("");
  const [error, setError] = useState(false);

  useEffect(() => {
    let active = true;
    let objectUrl = "";

    async function load() {
      setError(false);
      try {
        const headers = new Headers();
        if (accessToken) headers.set("Authorization", `Bearer ${accessToken}`);
        let response = await fetch(src, { headers, cache: "no-store" });
        if (response.status === 401) {
          const refreshed = await refresh();
          if (refreshed) {
            headers.set("Authorization", `Bearer ${refreshed}`);
            response = await fetch(src, { headers, cache: "no-store" });
          }
        }
        if (!response.ok) throw new Error("image request failed");
        objectUrl = URL.createObjectURL(await response.blob());
        if (active) setImageUrl(objectUrl);
      } catch {
        if (active) setError(true);
      }
    }

    void load();
    return () => {
      active = false;
      if (objectUrl) URL.revokeObjectURL(objectUrl);
    };
  }, [accessToken, refresh, src]);

  if (error) return <div role="img" aria-label={t("owner.op.failedAlt", { alt })}
    className="flex aspect-[4/3] items-center justify-center bg-stone-100 p-3 text-center text-sm text-stone-600">
    {t("owner.op.failed")}
  </div>;
  if (!imageUrl) return <div role="status" className="flex aspect-[4/3] items-center justify-center bg-stone-100 text-sm text-stone-500">
    {t("owner.op.loading")}
  </div>;
  return <Image src={imageUrl} alt={alt} width={800} height={600}
    className="aspect-[4/3] w-full object-cover" unoptimized />;
}
