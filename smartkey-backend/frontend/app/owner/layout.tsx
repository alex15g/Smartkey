import type { Metadata } from "next";
import Link from "next/link";
import { LanguageSwitcher } from "@/components/LanguageSwitcher";
import { getTranslator } from "@/lib/i18n/server";
import { noIndexMetadata } from "@/lib/seo";

export const metadata: Metadata = noIndexMetadata;

//the portal replaces the public header with a slim brand bar, the marker lets the stylesheet hide the public one
export default async function PrivateLayout({ children }: { children: React.ReactNode }) {
  const { t } = await getTranslator();
  return <div id="owner-root">
    <div className="owner-topbar"><div className="owner-topbar-inner">
      <Link className="brand" href="/">{t("brand")}</Link>
      <LanguageSwitcher />
    </div></div>
    {children}
  </div>;
}
