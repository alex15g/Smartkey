import Link from "next/link";
import { getTranslator } from "@/lib/i18n/server";

export default async function NotFound() {
  const { t } = await getTranslator();
  return <main className="container max-w-2xl py-20 md:py-28">
    <h1 className="font-display text-3xl font-semibold text-emerald-950 md:text-4xl">{t("notFound.title")}</h1>
    <p className="mt-4 text-lg leading-8 text-stone-600">{t("notFound.body")}</p>
    <Link className="button mt-8" href="/">{t("notFound.home")}</Link>
  </main>;
}
