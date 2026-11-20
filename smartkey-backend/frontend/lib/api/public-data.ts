import { cache } from "react";
import { serverGet } from "./client";
import type { PublicCabin, PublicExtra, PublicProperty } from "./types";

//cached for one render, so the page and generateMetadata share a single request
export const getPublicProperty = cache((slug: string) =>
  serverGet<PublicProperty>(`/public/properties/${encodeURIComponent(slug)}`));

export const getPublicCabins = cache((slug: string) =>
  serverGet<PublicCabin[]>(`/public/properties/${encodeURIComponent(slug)}/cabins`));

export const getPublicCabin = cache((slug: string, cabinId: string) =>
  serverGet<PublicCabin>(`/public/properties/${encodeURIComponent(slug)}/cabins/${encodeURIComponent(cabinId)}`));

//the extras are optional, so a failure here must not break the cabin page
export const getPublicExtras = cache((cabinId: string) =>
  serverGet<PublicExtra[]>(`/public/cabins/${encodeURIComponent(cabinId)}/extras`).catch(() => [] as PublicExtra[]));
