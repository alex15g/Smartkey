"use client";

import { useT } from "@/lib/i18n/context";

export default function ErrorPage({ reset }: { error: Error & { digest?: string }; reset: () => void }) {
  const t = useT();
  return <main className="container max-w-2xl py-20 md:py-28">
    <h1 className="font-display text-3xl font-semibold text-emerald-950 md:text-4xl">{t("error.title")}</h1>
    <p className="mt-4 text-lg leading-8 text-stone-600">{t("error.body")}</p>
    <button type="button" className="button mt-8" onClick={reset}>{t("error.retry")}</button>
  </main>;
}
