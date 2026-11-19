import type { Metadata } from "next";
import Link from "next/link";
import "./globals.css";
import { LanguageSwitcher } from "../components/LanguageSwitcher";
import { AuthProvider } from "../lib/auth";
import { LocaleProvider } from "../lib/i18n/context";
import { getTranslator } from "../lib/i18n/server";
import { siteUrl } from "../lib/site";

export async function generateMetadata(): Promise<Metadata> {
  const { t } = await getTranslator();
  return {
    metadataBase: new URL(siteUrl()),
    title: { default: t("meta.site.title"), template: "%s | SmartKey Stays" },
    description: t("meta.site.description"),
    openGraph: { siteName: "SmartKey Stays", type: "website" },
  };
}

export default async function RootLayout({ children }: Readonly<{ children: React.ReactNode }>) {
  const { locale, t } = await getTranslator();
  return <html lang={locale}><body><LocaleProvider locale={locale}><div className="page-shell">
    <header className="header"><div className="container header-inner">
      <Link className="brand" href="/">{t("brand")}</Link>
      <Link className="text-sm font-bold text-emerald-900 underline" href="/login">{t("nav.owner")}</Link>
      <span className="text-sm text-stone-600">{t("header.tagline")}</span>
      <LanguageSwitcher />
    </div></header>
    <AuthProvider>{children}</AuthProvider>
    <footer className="mt-20 border-t border-stone-200 bg-white py-8 text-sm text-stone-600">
      <div className="container flex flex-wrap justify-between gap-3"><span>{t("footer.name")}</span><span>{t("footer.tagline")}</span></div>
    </footer>
  </div></LocaleProvider></body></html>;
}
