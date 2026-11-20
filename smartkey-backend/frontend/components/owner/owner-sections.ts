export const sectionGroups = [
  { title: "Operare", items: [
    ["overview", "Panou de control"], ["reservations", "Calendar & rezervări"], ["availability-check", "Verificator extern"],
    ["cleaning", "Curățenie"], ["maintenance", "Mentenanță"], ["recurring", "Sarcini recurente"], ["incidents", "Incidente"],
  ] },
  { title: "Proprietate & Tarife", items: [
    ["property", "Proprietate"], ["cabins", "Cabane & fotografii"], ["pricing", "Tarife"],
    ["house-guide", "Ghidul casei"], ["faq", "FAQ & contact"],
  ] },
  { title: "Acces & Dispozitive", items: [
    ["devices", "Dispozitive & mesaje"], ["ical", "Sincronizare iCal"], ["team", "Echipă"], ["contacts", "Meseriași"],
  ] },
  { title: "Financiar & Audit", items: [
    ["payments", "Plăți"], ["expenses", "Cheltuieli & profit"], ["deposits", "Garanții"],
    ["reports", "Rapoarte"], ["notifications", "Notificări"], ["audit", "Jurnal audit"],
  ] },
] as const;

export type OwnerSectionId = (typeof sectionGroups)[number]["items"][number][0];
