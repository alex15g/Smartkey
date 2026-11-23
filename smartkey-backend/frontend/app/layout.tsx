import type { Metadata } from "next";
import { DM_Sans, Fraunces } from "next/font/google";
import Link from "next/link";
import "./globals.css";
import { LanguageSwitcher } from "../components/LanguageSwitcher";
import { ToastProvider } from "../components/ui/Toast";
import { AuthProvider } from "../lib/auth";
import { LocaleProvider } from "../lib/i18n/context";
import { getTranslator } from "../lib/i18n/server";
import { siteUrl } from "../lib/site";

//latin-ext is needed for the romanian letters ă, ș and ț
const fraunces = Fraunces({ subsets: ["latin", "latin-ext"], axes: ["opsz"], variable: "--font-fraunces", display: "swap" });
const dmSans = DM_Sans({ subsets: ["latin", "latin-ext"], variable: "--font-dm-sans", display: "swap" });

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
  return <html lang={locale} className={`${fraunces.variable} ${dmSans.variable}`}><body><LocaleProvider locale={locale}><ToastProvider><div className="page-shell flex min-h-screen flex-col">
    <a className="skip-link" href="#main-content">{t("skip.content")}</a>
    <header className="header"><div className="container header-inner">
      <Link className="brand" href="/">{t("brand")}</Link>
      <span className="header-tagline hidden lg:inline">{t("header.tagline")}</span>
      <div className="header-actions"><Link className="header-link" href="/login">{t("nav.owner")}</Link><LanguageSwitcher /></div>
    </div></header>
    <div id="main-content" tabIndex={-1}><AuthProvider>{children}</AuthProvider></div>
    <footer className="site-footer mt-auto">
      <div className="container site-footer-inner"><span className="site-footer-name">{t("footer.name")}</span><span>{t("footer.tagline")}</span></div>
    </footer>
  </div></ToastProvider></LocaleProvider></body></html>;
}
