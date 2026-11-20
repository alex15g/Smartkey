import { DEFAULT_LOCALE, translate, type Locale, type MessageKey } from "../../lib/i18n";
import { useLocale, useT } from "../../lib/i18n/context";
import { StatusBadge } from "../ui/StatusBadge";

const keyLabels: Record<string, MessageKey> = {
  IN_BOX: "owner.ds.keyInBox",
  WITH_GUEST: "owner.ds.keyWithGuest",
};
const doorLabels: Record<string, MessageKey> = {
  CLOSED: "owner.ds.doorClosed",
  OPEN: "owner.ds.doorOpen",
};
const modeLabels: Record<string, MessageKey> = {
  ONLINE: "owner.ds.modeOnline",
  DEGRADED: "owner.ds.modeDegraded",
};

//null, unknown and unrecognised values all fall back to the unknown label
export function keyStateLabel(state?: string | null, locale: Locale = DEFAULT_LOCALE) {
  return translate(locale, (state && keyLabels[state]) || "owner.ds.keyUnknown");
}

export function doorStateLabel(state?: string | null, locale: Locale = DEFAULT_LOCALE) {
  return translate(locale, (state && doorLabels[state]) || "owner.ds.doorUnknown");
}

export function modeLabel(mode?: string | null, locale: Locale = DEFAULT_LOCALE) {
  return translate(locale, (mode && modeLabels[mode]) || "owner.ds.modeUnknown");
}

export function firmwareLabel(version?: string | null, locale: Locale = DEFAULT_LOCALE) {
  const clean = version?.trim();
  return clean ? translate(locale, "owner.ds.firmware", { version: clean }) : translate(locale, "owner.ds.firmwareUnknown");
}

export function SlotStateLine({ slotNumber, cabinName, keyState, doorState }: {
  slotNumber: number; cabinName?: string | null; keyState?: string | null; doorState?: string | null;
}) {
  const t = useT();
  const locale = useLocale();
  return (
    <li data-testid={`slot-${slotNumber}`}>
      {t("owner.ds.slot", { n: slotNumber, cabin: cabinName ?? t("owner.ds.unassigned"), key: keyStateLabel(keyState, locale), door: doorStateLabel(doorState, locale) })}
    </li>
  );
}

export function ReservationDeviceState({ online, firmwareVersion, keyState, doorState }: {
  online: boolean; firmwareVersion?: string | null; keyState?: string | null; doorState?: string | null;
}) {
  const t = useT();
  const locale = useLocale();
  return (
    <div className="sm:col-span-2" data-testid="reservation-device-state">
      <h3 className="font-bold">{t("owner.ds.keyAndDoor")}</h3>
      <p className="mt-1">
        {keyStateLabel(keyState, locale)} · {doorStateLabel(doorState, locale)} · <StatusBadge kind="device" status={online ? "ONLINE" : "OFFLINE"} label={online ? t("owner.ds.boxOnline") : t("owner.ds.boxOffline")} /> · {firmwareLabel(firmwareVersion, locale)}
      </p>
    </div>
  );
}
