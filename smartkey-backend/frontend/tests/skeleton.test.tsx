import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { Skeleton, SkeletonGroup } from "@/components/ui/Skeleton";
import { LocaleProvider } from "@/lib/i18n/context";

afterEach(() => cleanup());

describe("Skeleton", () => {
  it("is hidden from assistive technology", () => {
    const { container } = render(<Skeleton className="h-8 w-20" />);
    const block = container.querySelector(".skeleton");
    expect(block).toHaveAttribute("aria-hidden", "true");
    expect(block).toHaveClass("h-8", "w-20");
  });

  it("groups the placeholders under one busy region with a single label", () => {
    render(<SkeletonGroup rows={4} />);
    expect(screen.getByTestId("skeleton-group")).toHaveAttribute("aria-busy", "true");
    expect(screen.getByTestId("skeleton-group").querySelectorAll(".skeleton")).toHaveLength(4);
    expect(screen.getByText("Se încarcă…")).toHaveClass("sr-only");
    expect(screen.queryByRole("status")).not.toBeInTheDocument();
  });

  it("translates the label", () => {
    render(<LocaleProvider locale="en"><SkeletonGroup /></LocaleProvider>);
    expect(screen.getByText("Loading…")).toBeInTheDocument();
  });
});
