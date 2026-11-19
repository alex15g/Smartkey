export type FacilityIconKey = "wifi" | "parking" | "spa" | "fireplace" | "kitchen" | "ac" | "pets" | "tv" | "default";

const rules: { key: FacilityIconKey; pattern: RegExp }[] = [
  { key: "wifi", pattern: /wi-?fi|internet/ },
  { key: "parking", pattern: /parcare|parking/ },
  { key: "spa", pattern: /sauna|jacuzzi|hot tub|ciubar|\bspa\b/ },
  { key: "fireplace", pattern: /semineu|soba|fireplace/ },
  { key: "kitchen", pattern: /bucatarie|kitchen/ },
  { key: "ac", pattern: /aer conditionat|climatizare|air condition/ },
  { key: "pets", pattern: /animale|\bpets?\b|\bcaini\b|\bdogs?\b/ },
  { key: "tv", pattern: /\btv\b|televizor|television/ },
];

//match is case and diacritics insensitive, unknown facilities get the default icon
export function facilityIconKey(facility: string): FacilityIconKey {
  const normalized = facility.normalize("NFD").replace(/[̀-ͯ]/g, "").toLowerCase();
  return rules.find((rule) => rule.pattern.test(normalized))?.key ?? "default";
}
