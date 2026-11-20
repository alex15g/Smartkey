import type { Metadata } from "next";
import { Figtree, Fraunces } from "next/font/google";
import Link from "next/link";
import "./globals.css";
import { LanguageSwitcher } from "../components/LanguageSwitcher";
import { ToastProvider } from "../components/ui/Toast";
import { AuthProvider } from "../lib/auth";
import { LocaleProvider } from "../lib/i18n/context";
import { getTranslator } from "../lib/i18n/server";
import { siteUrl } from "../lib/site";

//latin-ext is needed for the romanian letters ă, ș and ț
const fraunces = Fraunces({ subsets: ["latin", "latin-ext"], variable: "--font-fraunces", display: "swap" });
const figtree = Figtree({ subsets: ["latin", "latin-ext"], variable: "--font-figtree", display: "swap" });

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
  return <html lang={locale} className={`${fraunces.variable} ${figtree.variable}`}><body><LocaleProvider locale={locale}><ToastProvider><div className="page-shell">
    <a className="skip-link" href="#main-content">{t("skip.content")}</a>
    <header className="header"><div className="container header-inner">
      <Link className="brand" href="/">{t("brand")}</Link>
      <span className="hidden text-sm text-stone-600 lg:inline">{t("header.tagline")}</span>
      <div className="header-actions"><Link className="header-link" href="/login">{t("nav.owner")}</Link><LanguageSwitcher /></div>
    </div></header>
    <div id="main-content" tabIndex={-1}><AuthProvider>{children}</AuthProvider></div>
    <footer className="mt-20 border-t border-stone-200 bg-white py-8 text-sm text-stone-600">
      <div className="container flex flex-wrap justify-between gap-3"><span>{t("footer.name")}</span><span>{t("footer.tagline")}</span></div>
    </footer>
  </div></ToastProvider></LocaleProvider></body></html>;
}
