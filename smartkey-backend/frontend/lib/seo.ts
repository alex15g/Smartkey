//meta descriptions are short, the owner text is flattened and cut at a word boundary
export function metaDescription(text: string | null | undefined, max = 160): string {
  const flat = (text ?? "").replace(/\s+/g, " ").trim();
  if (flat.length <= max) return flat;
  const cut = flat.slice(0, max - 1);
  const lastSpace = cut.lastIndexOf(" ");
  return `${(lastSpace > max / 2 ? cut.slice(0, lastSpace) : cut).trimEnd()}…`;
}

//private and account pages are never indexed
export const noIndexMetadata = { robots: { index: false, follow: false } };
