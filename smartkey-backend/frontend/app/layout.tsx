import type { Metadata } from "next";
import Link from "next/link";
import "./globals.css";
import { AuthProvider } from "../lib/auth";

export const metadata: Metadata = {
  title: "SmartKey | Cazări în natură",
  description: "Descoperă cabane și rezervă direct la proprietar.",
};

export default function RootLayout({ children }: Readonly<{ children: React.ReactNode }>) {
  return <html lang="ro"><body><div className="page-shell">
    <header className="header"><div className="container header-inner">
      <Link className="brand" href="/">SMARTKEY STAYS</Link>
      <Link className="text-sm font-bold text-emerald-900 underline" href="/login">Portal proprietar</Link>
      <span className="text-sm text-stone-600">Rezervări directe, fără complicații</span>
    </div></header>
    <AuthProvider>{children}</AuthProvider>
    <footer className="mt-20 border-t border-stone-200 bg-white py-8 text-sm text-stone-600">
      <div className="container flex flex-wrap justify-between gap-3"><span>SmartKey Stays</span><span>Rezervare directă cu informații clare despre sejur.</span></div>
    </footer>
  </div></body></html>;
}
