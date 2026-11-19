"use client";

import { useRouter } from "next/navigation";
import { LOCALES, storeLocale, type Locale } from "@/lib/i18n";
import { useLocale, useT } from "@/lib/i18n/context";

//stores the choice in a cookie and asks the server components to render again
export function LanguageSwitcher() {
  const router = useRouter();
  const current = useLocale();
  const t = useT();

  function choose(locale: Locale) {
    if (locale === current) return;
    storeLocale(locale);
    router.refresh();
  }

  return <div role="group" aria-label={t("lang.label")} className="flex gap-1 text-sm">
    {LOCALES.map((locale) => <button key={locale} type="button" lang={locale} aria-pressed={locale === current}
      onClick={() => choose(locale)}
      className={`rounded px-2 py-1 font-bold ${locale === current ? "bg-emerald-900 text-white" : "text-emerald-900 underline"}`}>
      {locale.toUpperCase()}</button>)}
  </div>;
}
