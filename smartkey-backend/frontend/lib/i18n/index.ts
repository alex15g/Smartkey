import { en } from "./en";
import { ro } from "./ro";

export const LOCALES = ["ro", "en"] as const;
export type Locale = (typeof LOCALES)[number];
export type MessageKey = keyof typeof ro;
export type Translate = (key: MessageKey, vars?: Record<string, string | number>) => string;

export const DEFAULT_LOCALE: Locale = "ro";
export const LANG_COOKIE = "lang";
export const LANG_COOKIE_MAX_AGE = 60 * 60 * 24 * 365;

const dictionaries: Record<Locale, Record<MessageKey, string>> = { ro, en };
const intlLocales: Record<Locale, string> = { ro: "ro-RO", en: "en-GB" };

//anything that is not a supported language falls back to romanian
export function normalizeLocale(value: string | null | undefined): Locale {
  return (LOCALES as readonly string[]).includes(value ?? "") ? (value as Locale) : DEFAULT_LOCALE;
}

export function intlLocale(locale: Locale) {
  return intlLocales[locale];
}

export function translate(locale: Locale, key: MessageKey, vars?: Record<string, string | number>) {
  const text = dictionaries[locale][key];
  return vars ? text.replace(/\{(\w+)\}/g, (match, name: string) => (name in vars ? String(vars[name]) : match)) : text;
}

export function makeT(locale: Locale): Translate {
  return (key, vars) => translate(locale, key, vars);
}

export function hasMessage(key: string): key is MessageKey {
  return key in ro;
}

//reads the language chosen in the browser, used outside react components
export function browserLocale(): Locale {
  if (typeof document === "undefined") return DEFAULT_LOCALE;
  const match = document.cookie.split("; ").find((item) => item.startsWith(`${LANG_COOKIE}=`));
  return normalizeLocale(match?.slice(LANG_COOKIE.length + 1));
}

//remembers the language chosen in the browser, the server reads it from the cookie on the next request
export function storeLocale(locale: Locale) {
  document.cookie = `${LANG_COOKIE}=${locale}; path=/; max-age=${LANG_COOKIE_MAX_AGE}; samesite=lax`;
}
