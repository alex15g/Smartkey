import { facilityIconKey, type FacilityIconKey } from "@/lib/facility-icons";

const paths: Record<FacilityIconKey, string[]> = {
  wifi: ["M5 12.55a11 11 0 0 1 14 0", "M8.5 16.4a6 6 0 0 1 7 0", "M12 20h.01", "M2 8.8a15 15 0 0 1 20 0"],
  parking: ["M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z", "M9 17V7h4a3 3 0 0 1 0 6H9"],
  spa: ["M8 4c-1 2 1 3 0 5", "M12 4c-1 2 1 3 0 5", "M16 4c-1 2 1 3 0 5", "M4 14h16", "M6 14v2a3 3 0 0 0 3 3h6a3 3 0 0 0 3-3v-2"],
  fireplace: ["M12 3c1 3 5 5 5 10a5 5 0 0 1-10 0c0-2 1-3 2-4 0 2 1 3 2 3 0-3-1-6 1-9z"],
  kitchen: ["M7 3v8", "M4 3v5a3 3 0 0 0 6 0V3", "M7 11v10", "M17 3c-2 2-3 5-3 8h3v10"],
  ac: ["M12 2v20", "M4.9 7l14.2 10", "M4.9 17l14.2-10"],
  pets: ["M12 14c-3 0-5 2-5 4 0 1.5 1.5 2 3 2h4c1.5 0 3-.5 3-2 0-2-2-4-5-4z", "M6 9.5h.01", "M10 6.5h.01", "M14 6.5h.01", "M18 9.5h.01"],
  tv: ["M3 7h18v12H3z", "M8 3l4 4 4-4"],
  default: ["M20 6L9 17l-5-5"],
};

export function FacilityIcon({ facility }: { facility: string }) {
  const key = facilityIconKey(facility);
  return <svg data-icon={key} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth={2}
    strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" className="h-4 w-4 shrink-0 text-emerald-800">
    {paths[key].map((d) => <path key={d} d={d} />)}
  </svg>;
}
