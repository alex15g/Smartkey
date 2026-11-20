"use client";

import { useT } from "@/lib/i18n/context";

//decorative placeholder block, size comes from the class
export function Skeleton({ className = "h-4 w-full" }: { className?: string }) {
  return <span className={`skeleton ${className}`} aria-hidden="true" />;
}

//wraps a loading area: screen readers get one label instead of the placeholder blocks
export function SkeletonGroup({ rows = 3, className = "" }: { rows?: number; className?: string }) {
  const t = useT();
  return <div className={`grid gap-3 ${className}`} aria-busy="true" data-testid="skeleton-group">
    <span className="sr-only">{t("common.loading")}</span>
    {Array.from({ length: rows }, (_, index) => <Skeleton key={index} className={index === 0 ? "h-6 w-2/3" : "h-4 w-full"} />)}
  </div>;
}
