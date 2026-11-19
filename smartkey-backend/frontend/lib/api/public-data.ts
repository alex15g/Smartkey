import { cache } from "react";
import { serverGet } from "./client";
import type { PublicCabin, PublicProperty } from "./types";

//cached for one render, so the page and generateMetadata share a single request
export const getPublicProperty = cache((slug: string) =>
  serverGet<PublicProperty>(`/public/properties/${encodeURIComponent(slug)}`));

export const getPublicCabins = cache((slug: string) =>
  serverGet<PublicCabin[]>(`/public/properties/${encodeURIComponent(slug)}/cabins`));

export const getPublicCabin = cache((slug: string, cabinId: string) =>
  serverGet<PublicCabin>(`/public/properties/${encodeURIComponent(slug)}/cabins/${encodeURIComponent(cabinId)}`));
