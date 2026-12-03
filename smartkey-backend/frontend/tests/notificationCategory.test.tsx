import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { NotificationsSection } from "@/components/owner/NotificationsSection";
import { notificationLabel, notificationTone } from "@/components/owner/notification-category";
import type { OwnerContext } from "@/components/owner/owner-shared";

afterEach(() => cleanup());

//every category the backend can store, device alerts are "DEVICE_" plus the event type
const ownCategories = ["RESERVATION_REQUEST", "RESERVATION_INSTANT_CONFIRMED", "RESERVATION_CHECKED_IN", "RESERVATION_CHECKED_OUT",
  "RESERVATION_NO_SHOW", "GUEST_CANCELLATION", "STAY_TIME_REQUEST", "GUEST_MESSAGE_FAILED", "CABIN_CLEAN", "INCIDENT_REPORTED",
  "PAYMENT_OVERDUE", "ACCESS_CODES_MISSING", "ICAL_CONFLICT", "ICAL_DATES_CHANGED", "ICAL_REMOVED",
  "DEVICE_POWER_RESTORED", "DEVICE_DOOR_LEFT_OPEN", "DEVICE_ARRIVAL_KEY_MISSING"];
const deviceAlerts = ["TAMPER", "POWER_LOST", "BATTERY_LOW", "UNAUTHORIZED_DOOR_OPEN", "DEVICE_OFFLINE", "COMMAND_FAILED", "ACCESS_LOCKED_OUT",
  "KEY_NOT_RETURNED", "KEY_STATE_CONFLICT", "UNLOCK_UNCONFIRMED", "DEVICE_MESSAGE_REJECTED", "BACKUP_CODE_USED", "SLOT_STATE_RECONCILED",
  "STAFF_CARD_REJECTED"].map((type) => `DEVICE_${type}`);

describe("notification category labels", () => {
  it.each([...ownCategories, ...deviceAlerts])("%s has a label in both languages", (category) => {
    expect(notificationLabel(category, "ro"), category).not.toBe(category);
    expect(notificationLabel(category, "en"), category).not.toBe(category);
  });

  it("shows the new categories with their own wording", () => {
    expect(notificationLabel("RESERVATION_CHECKED_IN", "en")).toBe("Guest checked in");
    expect(notificationLabel("DEVICE_DOOR_LEFT_OPEN", "ro")).toBe("Ușă lăsată deschisă");
    expect(notificationLabel("DEVICE_POWER_RESTORED", "ro")).toBe("Alimentarea cutiei a revenit");
  });

  it("keeps an unknown category as the api sends it and neutral", () => {
    expect(notificationLabel("SOMETHING_NEW", "ro")).toBe("SOMETHING_NEW");
    expect(notificationTone("SOMETHING_NEW")).toBe("neutral");
  });

  it("picks the tone by meaning", () => {
    expect(notificationTone("RESERVATION_CHECKED_IN")).toBe("ok");
    expect(notificationTone("RESERVATION_CHECKED_OUT")).toBe("neutral");
    expect(notificationTone("DEVICE_POWER_RESTORED")).toBe("ok");
    expect(notificationTone("RESERVATION_NO_SHOW")).toBe("warn");
    expect(notificationTone("DEVICE_DOOR_LEFT_OPEN")).toBe("danger");
    expect(notificationTone("DEVICE_ARRIVAL_KEY_MISSING")).toBe("danger");
  });
});

describe("NotificationsSection", () => {
  it("shows the category label as a badge next to the backend text", async () => {
    const items = ["RESERVATION_NO_SHOW", "DEVICE_DOOR_LEFT_OPEN", "MYSTERY"].map((category, index) => ({
      id: `n${index}`, category, title: `Titlu ${index}`, body: "b", entityType: "e", entityId: "i", createdAt: "2026-11-20T10:00:00Z", emailStatus: "SKIPPED",
    }));
    const request = vi.fn(async () => ({ items, unreadCount: 3 }));
    render(<NotificationsSection ctx={{ accessToken: "t", request, setError: vi.fn() } as unknown as OwnerContext} />);
    expect(await screen.findByText("Oaspetele nu s-a prezentat")).toHaveClass("badge-warn");
    expect(screen.getByText("Ușă lăsată deschisă")).toHaveClass("badge-danger");
    expect(screen.getByText("MYSTERY")).toHaveClass("badge-neutral");
    expect(screen.getByText("Titlu 0")).toBeInTheDocument();
  });
});
