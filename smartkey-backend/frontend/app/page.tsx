import Link from "next/link";
import { RidgeScene } from "@/components/public/RidgeScene";
import { getTranslator } from "@/lib/i18n/server";

export default async function HomePage() {
  const { t } = await getTranslator();
  return <main className="public-surface">
    <section className="home-hero surface-dark">
      <div className="container home-hero-inner">
        <div className="home-hero-copy">
          <h1 className="font-display home-hero-title">{t("home.title")}</h1>
          <p className="home-hero-body">{t("home.body")}</p>
          <Link className="button button-light mt-9" href="/login">{t("home.cta")}</Link>
        </div>
        <div className="home-hero-art"><RidgeScene className="home-hero-scene" /></div>
      </div>
    </section>
  </main>;
}
