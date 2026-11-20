const keyLabels: Record<string, string> = {
  IN_BOX: "Cheia este în cutie",
  WITH_GUEST: "Cheia este la oaspete",
};
const doorLabels: Record<string, string> = {
  CLOSED: "Ușa este închisă",
  OPEN: "Ușa este deschisă",
};
const modeLabels: Record<string, string> = {
  ONLINE: "Mod normal",
  DEGRADED: "Mod degradat (verificare locală)",
};

//null, unknown and unrecognised values all fall back to the unknown label
export function keyStateLabel(state?: string | null) {
  return (state && keyLabels[state]) || "Stare cheie necunoscută";
}

export function doorStateLabel(state?: string | null) {
  return (state && doorLabels[state]) || "Stare ușă necunoscută";
}

export function modeLabel(mode?: string | null) {
  return (mode && modeLabels[mode]) || "Mod necunoscut";
}

export function firmwareLabel(version?: string | null) {
  const clean = version?.trim();
  return clean ? `Firmware: ${clean}` : "Firmware: necunoscut";
}

import { StatusBadge } from "../ui/StatusBadge";

export function SlotStateLine({ slotNumber, cabinName, keyState, doorState }: {
  slotNumber: number; cabinName?: string | null; keyState?: string | null; doorState?: string | null;
}) {
  return (
    <li data-testid={`slot-${slotNumber}`}>
      Slot {slotNumber} · {cabinName ?? "neatribuit"} · {keyStateLabel(keyState)} · {doorStateLabel(doorState)}
    </li>
  );
}

export function ReservationDeviceState({ online, firmwareVersion, keyState, doorState }: {
  online: boolean; firmwareVersion?: string | null; keyState?: string | null; doorState?: string | null;
}) {
  return (
    <div className="sm:col-span-2" data-testid="reservation-device-state">
      <h3 className="font-bold">Cheie și ușă</h3>
      <p className="mt-1">
        {keyStateLabel(keyState)} · {doorStateLabel(doorState)} · <StatusBadge kind="device" status={online ? "ONLINE" : "OFFLINE"} label={online ? "Cutie online" : "Cutie offline"} /> · {firmwareLabel(firmwareVersion)}
      </p>
    </div>
  );
}
