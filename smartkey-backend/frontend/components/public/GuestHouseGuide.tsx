"use client";

import { useT } from "@/lib/i18n/context";

//shown only on the private guest reservation page, the backend sends it for confirmed stays only
export function GuestHouseGuide({ sections }: { sections: { title: string; body: string }[] }) {
  const t = useT();
  if (!sections.length) return null;
  return <div className="mt-6 border-t border-stone-200 pt-5">
    <h3 className="font-bold">{t("guide.title")}</h3>
    <div className="mt-3 grid gap-3">
      {sections.map((section, index) => <details key={`${section.title}-${index}`} className="rounded-xl bg-stone-50 p-4">
        <summary className="cursor-pointer font-bold">{section.title}</summary>
        <p className="mt-2 whitespace-pre-wrap text-sm leading-6 text-stone-700">{section.body}</p>
      </details>)}
    </div>
  </div>;
}
