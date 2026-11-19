import { cookies } from "next/headers";
import { LANG_COOKIE, makeT, normalizeLocale, type Locale, type Translate } from "./index";

//server components read the language from the cookie, the default is romanian
export async function getLocale(): Promise<Locale> {
  const store = await cookies();
  return normalizeLocale(store.get(LANG_COOKIE)?.value);
}

export async function getTranslator(): Promise<{ locale: Locale; t: Translate }> {
  const locale = await getLocale();
  return { locale, t: makeT(locale) };
}
