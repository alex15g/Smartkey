"use client";

import { useCallback, useEffect, useState } from "react";
import { useT } from "../../lib/i18n/context";
import { SkeletonGroup } from "../ui/Skeleton";
import { Field, Rows, SelectField } from "./OwnerFormParts";
import { StaffCardsPanel } from "./StaffCardsPanel";
import type { OwnerContext, Row } from "./owner-shared";

export function TeamSection({ ctx }: { ctx: OwnerContext }) {
  const { accessToken, request, cabins, setError, setNotice } = ctx;
  const t = useT();
  const [team, setTeam] = useState<{ grants: Row[]; invitations: Row[] }>({ grants: [], invitations: [] });
  const [loaded, setLoaded] = useState(false);
  const [staffInviteLink, setStaffInviteLink] = useState("");
  const loadTeam = useCallback(async () => {
    setTeam(await request<{ grants: Row[]; invitations: Row[] }>("owner/team"));
  }, [request]);
  useEffect(() => {
    if (!accessToken) return;
    const timer = window.setTimeout(() => { void loadTeam().catch((e) => setError(e.message)).finally(() => setLoaded(true)); }, 0);
    return () => window.clearTimeout(timer);
  }, [accessToken, loadTeam, setError]);

  return <section className="mt-6 grid gap-5"><form className="card grid gap-3 p-5 sm:grid-cols-3" onSubmit={async (event) => { event.preventDefault(); const data = new FormData(event.currentTarget); try { const invitation = await request<{ path: string }>("owner/team/invitations", { method: "POST", body: JSON.stringify({ email: String(data.get("email")), cabinId: String(data.get("cabinId")), permission: String(data.get("permission")) }) }); setStaffInviteLink(`${window.location.origin}${invitation.path}`); await loadTeam(); setNotice(t("owner.tm.created")); } catch (error) { setError(error instanceof Error ? error.message : t("owner.tm.createFailed")); } }}><h2 className="text-lg font-bold sm:col-span-3">{t("owner.tm.invite")}</h2><Field name="email" label={t("owner.tc.email")} type="email" /><SelectField name="cabinId" label={t("owner.c.cabin")} options={cabins.map((cabin) => [cabin.id, cabin.name])} /><SelectField name="permission" label={t("owner.tm.permission")} options={[["CLEANING", t("owner.tm.cleaning")], ["RESERVATIONS", t("owner.tm.readReservations")]]} /><p className="text-sm text-stone-600 sm:col-span-2">{t("owner.tm.hint")}</p><button className="button">{t("owner.tm.create")}</button>{staffInviteLink && <label className="field sm:col-span-3"><span>{t("owner.tm.privateLink")}</span><input readOnly value={staffInviteLink} onFocus={(event) => event.currentTarget.select()} /></label>}</form><article className="card p-5"><h2 className="text-xl font-bold">{t("owner.tm.active")}</h2>{!loaded && <SkeletonGroup rows={3} className="mt-3" />}{loaded && team.grants.length === 0 && <p className="notice mt-3">{t("owner.tm.noStaff")}</p>}{team.grants.map((grant) => <div key={String(grant.id)} className="mt-3 flex flex-wrap items-center justify-between gap-3 rounded-lg bg-stone-50 p-3"><span>{String(grant.email)} · {String(grant.cabinName)} · {String(grant.permission)}</span><button className="text-sm text-red-700 underline" onClick={async () => { await request(`owner/team/grants/${String(grant.id)}`, { method: "DELETE" }); await loadTeam(); }}>{t("owner.tm.revokeAccess")}</button></div>)}</article><article className="card p-5"><h2 className="text-xl font-bold">{t("owner.tm.pending")}</h2>{loaded ? <Rows rows={team.invitations} empty={t("owner.tm.noInvites")} fields={["email", "cabinName", "permission", "expiresAt"]} /> : <SkeletonGroup rows={3} className="mt-4" />}{team.invitations.map((invitation) => <button key={String(invitation.id)} className="mr-3 mt-3 text-sm text-red-700 underline" onClick={async () => { await request(`owner/team/invitations/${String(invitation.id)}`, { method: "DELETE" }); await loadTeam(); }}>{t("owner.tm.revokeInvite", { email: String(invitation.email) })}</button>)}</article><StaffCardsPanel cabins={cabins} request={request} /></section>;
}
