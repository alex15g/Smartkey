import type { MessageKey } from "../../lib/i18n";

//each item is [section id, message key of its title], the titles are translated where they are shown
export const sectionGroups = [
  { titleKey: "owner.group.operations", items: [
    ["overview", "owner.section.overview"], ["reservations", "owner.section.reservations"],
    ["availability-check", "owner.section.availability-check"], ["cleaning", "owner.section.cleaning"],
    ["maintenance", "owner.section.maintenance"], ["recurring", "owner.section.recurring"], ["incidents", "owner.section.incidents"],
  ] },
  { titleKey: "owner.group.property", items: [
    ["property", "owner.section.property"], ["cabins", "owner.section.cabins"], ["pricing", "owner.section.pricing"],
    ["house-guide", "owner.section.house-guide"], ["faq", "owner.section.faq"],
  ] },
  { titleKey: "owner.group.access", items: [
    ["devices", "owner.section.devices"], ["ical", "owner.section.ical"], ["team", "owner.section.team"], ["contacts", "owner.section.contacts"],
  ] },
  { titleKey: "owner.group.finance", items: [
    ["payments", "owner.section.payments"], ["expenses", "owner.section.expenses"], ["deposits", "owner.section.deposits"],
    ["reports", "owner.section.reports"], ["notifications", "owner.section.notifications"], ["audit", "owner.section.audit"],
  ] },
] as const satisfies readonly { titleKey: MessageKey; items: readonly (readonly [string, MessageKey])[] }[];

export type OwnerSectionId = (typeof sectionGroups)[number]["items"][number][0];
