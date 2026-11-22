import { Suspense } from "react";
import type { Metadata } from "next";
import { AccountPage } from "../../components/auth/AccountPage";
import { getTranslator } from "../../lib/i18n/server";

export async function generateMetadata(): Promise<Metadata> {
  const { t } = await getTranslator();
  return { title: t("meta.login.title") };
}

export default function LoginPage() { return <Suspense><AccountPage mode="login" /></Suspense>; }
