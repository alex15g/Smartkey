import { act, cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ToastProvider, useToast } from "@/components/ui/Toast";

function Trigger({ message, tone }: { message: string; tone?: "ok" | "danger" | "info" }) {
  const { notify } = useToast();
  return <button type="button" onClick={() => notify(message, tone)}>show {message}</button>;
}

beforeEach(() => vi.useFakeTimers());
afterEach(() => { cleanup(); vi.useRealTimers(); });

describe("Toast", () => {
  it("keeps an empty polite live region mounted from the start", () => {
    const { container } = render(<ToastProvider><p>page</p></ToastProvider>);
    const viewport = container.querySelector(".toast-viewport");
    expect(viewport).toHaveAttribute("aria-live", "polite");
    expect(viewport).toBeEmptyDOMElement();
    expect(screen.queryByRole("status")).not.toBeInTheDocument();
  });

  it("shows a success message without an alert role and removes it after a few seconds", () => {
    render(<ToastProvider><Trigger message="saved" /></ToastProvider>);
    fireEvent.click(screen.getByText("show saved"));
    expect(screen.getByTestId("toast")).toHaveTextContent("saved");
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
    act(() => { vi.advanceTimersByTime(5100); });
    expect(screen.queryByTestId("toast")).not.toBeInTheDocument();
  });

  it("announces an error with the alert role and keeps it until it is closed by hand", () => {
    render(<ToastProvider><Trigger message="boom" tone="danger" /></ToastProvider>);
    fireEvent.click(screen.getByText("show boom"));
    expect(screen.getByRole("alert")).toHaveTextContent("boom");
    act(() => { vi.advanceTimersByTime(60_000); });
    expect(screen.getByRole("alert")).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Închide notificarea" }));
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it("pauses the countdown while the pointer is over the toast and restarts it afterwards", () => {
    render(<ToastProvider><Trigger message="saved" /></ToastProvider>);
    fireEvent.click(screen.getByText("show saved"));
    const toast = screen.getByTestId("toast");
    fireEvent.mouseEnter(toast);
    act(() => { vi.advanceTimersByTime(20_000); });
    expect(screen.getByTestId("toast")).toBeInTheDocument();
    fireEvent.mouseLeave(toast);
    act(() => { vi.advanceTimersByTime(5100); });
    expect(screen.queryByTestId("toast")).not.toBeInTheDocument();
  });

  it("pauses the countdown while the keyboard focus is inside the toast", () => {
    render(<ToastProvider><Trigger message="saved" tone="info" /></ToastProvider>);
    fireEvent.click(screen.getByText("show saved"));
    const close = screen.getByRole("button", { name: "Închide notificarea" });
    fireEvent.focus(close);
    act(() => { vi.advanceTimersByTime(20_000); });
    expect(screen.getByTestId("toast")).toBeInTheDocument();
    fireEvent.blur(close);
    act(() => { vi.advanceTimersByTime(5100); });
    expect(screen.queryByTestId("toast")).not.toBeInTheDocument();
  });

  it("can be dismissed by hand", () => {
    render(<ToastProvider><Trigger message="note" tone="info" /></ToastProvider>);
    fireEvent.click(screen.getByText("show note"));
    fireEvent.click(screen.getByRole("button", { name: "Închide notificarea" }));
    expect(screen.queryByTestId("toast")).not.toBeInTheDocument();
  });

  it("ignores empty messages and keeps at most four toasts", () => {
    render(<ToastProvider>
      <Trigger message="" /><Trigger message="a" /><Trigger message="b" /><Trigger message="c" /><Trigger message="d" /><Trigger message="e" />
    </ToastProvider>);
    fireEvent.click(screen.getByRole("button", { name: "show" }));
    expect(screen.queryByTestId("toast")).not.toBeInTheDocument();
    for (const name of ["a", "b", "c", "d", "e"]) fireEvent.click(screen.getByText(`show ${name}`));
    const toasts = screen.getAllByTestId("toast");
    expect(toasts).toHaveLength(4);
    expect(toasts[0]).toHaveTextContent("b");
    expect(toasts[3]).toHaveTextContent("e");
  });

  it("shows an identical message only once", () => {
    render(<ToastProvider><Trigger message="not found" tone="danger" /></ToastProvider>);
    for (let index = 0; index < 4; index += 1) fireEvent.click(screen.getByText("show not found"));
    expect(screen.getAllByTestId("toast")).toHaveLength(1);
  });

  it("does nothing without a provider", () => {
    render(<Trigger message="lost" />);
    fireEvent.click(screen.getByText("show lost"));
    expect(screen.queryByTestId("toast")).not.toBeInTheDocument();
  });
});
