import Link from "next/link";
import { notFound } from "next/navigation";
import { serverGet } from "@/lib/api/client";
import type { PublicProperty } from "@/lib/api/types";

export const dynamic = "force-dynamic";

export default async function ContactPage({ params }: { params: Promise<{ slug: string }> }) {
  const { slug } = await params;
  let property: PublicProperty;
  try {
    property = await serverGet<PublicProperty>(`/public/properties/${encodeURIComponent(slug)}`);
  } catch {
    notFound();
  }
  const faq = property.faq ?? [];
  return <main className="container max-w-3xl py-10 md:py-16">
    <Link className="text-sm font-bold text-emerald-900 underline underline-offset-4" href={`/p/${encodeURIComponent(slug)}`}>← Înapoi la {property.name}</Link>
    <p className="eyebrow mt-6">Contact</p>
    <h1 className="mt-2 text-3xl font-bold text-emerald-950">{property.name}</h1>
    <section className="card mt-7 p-6 md:p-8">
      <p className="text-stone-600">{property.location}</p>
      {property.publicEmail || property.publicPhone
        ? <ul className="mt-4 grid gap-2">
          {property.publicEmail && <li>Email: <a className="font-bold text-emerald-900 underline underline-offset-4" href={`mailto:${property.publicEmail}`}>{property.publicEmail}</a></li>}
          {property.publicPhone && <li>Telefon: <a className="font-bold text-emerald-900 underline underline-offset-4" href={`tel:${property.publicPhone}`}>{property.publicPhone}</a></li>}
        </ul>
        : <p className="notice mt-4">Gazda nu a publicat încă datele de contact.</p>}
    </section>
    <section className="mt-10">
      <h2 className="text-2xl font-bold text-emerald-950">Întrebări frecvente</h2>
      {faq.length
        ? <div className="mt-4 grid gap-3">{faq.map((item, index) => <details key={`${item.question}-${index}`} className="card p-5">
          <summary className="cursor-pointer font-bold">{item.question}</summary>
          <p className="mt-3 whitespace-pre-wrap text-sm leading-6 text-stone-600">{item.answer}</p>
        </details>)}</div>
        : <p className="notice mt-4">Nu există încă întrebări frecvente.</p>}
    </section>
  </main>;
}
