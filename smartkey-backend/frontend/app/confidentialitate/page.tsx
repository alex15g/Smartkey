import type { Metadata } from "next";
import { getTranslator } from "@/lib/i18n/server";

export async function generateMetadata(): Promise<Metadata> {
  const { t } = await getTranslator();
  return { title: t("privacy.title"), robots: { index: false, follow: false } };
}

//placeholder only, the real notice must come from the legal review (DEC-11)
export default async function PrivacyNoticePage() {
  const { t } = await getTranslator();
  return <main className="container py-12">
    <h1 className="text-3xl font-bold text-emerald-950">{t("privacy.title")}</h1>
    <p className="notice mt-6" role="note">{t("privacy.placeholder")}</p>
  </main>;
}
