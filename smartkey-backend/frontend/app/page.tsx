import { getTranslator } from "@/lib/i18n/server";

export default async function HomePage() {
  const { t } = await getTranslator();
  return <main className="container py-20 md:py-28">
    <p className="eyebrow">{t("home.eyebrow")}</p>
    <h1 className="mt-4 max-w-3xl text-4xl font-bold leading-tight text-emerald-950 md:text-6xl">{t("home.title")}</h1>
    <p className="mt-6 max-w-2xl text-lg leading-8 text-stone-600">{t("home.body")}</p>
  </main>;
}
