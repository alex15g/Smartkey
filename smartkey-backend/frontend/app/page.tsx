import Link from "next/link";
import { getTranslator } from "@/lib/i18n/server";

export default async function HomePage() {
  const { t } = await getTranslator();
  return <main className="container py-20 md:py-32">
    <h1 className="font-display max-w-3xl text-4xl font-semibold leading-[1.1] text-emerald-950 md:text-6xl">{t("home.title")}</h1>
    <p className="mt-6 max-w-2xl text-lg leading-8 text-stone-600">{t("home.body")}</p>
    <Link className="button mt-9" href="/login">{t("home.cta")}</Link>
  </main>;
}
