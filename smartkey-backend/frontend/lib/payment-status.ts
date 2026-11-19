import { DEFAULT_LOCALE, hasMessage, translate, type Locale } from "./i18n";

//unknown statuses are shown as they come from the api
export function paymentStatusLabel(status: string, locale: Locale = DEFAULT_LOCALE) {
  const key = `payStatus.${status}`;
  return hasMessage(key) ? translate(locale, key) : status;
}
