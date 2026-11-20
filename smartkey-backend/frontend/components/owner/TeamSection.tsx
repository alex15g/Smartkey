"use client";

import { useCallback, useEffect, useState } from "react";
import { Field, Rows, SelectField } from "./OwnerFormParts";
import type { OwnerContext, Row } from "./owner-shared";

export function TeamSection({ ctx }: { ctx: OwnerContext }) {
  const { accessToken, request, cabins, setError, setNotice } = ctx;
  const [team, setTeam] = useState<{ grants: Row[]; invitations: Row[] }>({ grants: [], invitations: [] });
  const [staffInviteLink, setStaffInviteLink] = useState("");
  const loadTeam = useCallback(async () => {
    setTeam(await request<{ grants: Row[]; invitations: Row[] }>("owner/team"));
  }, [request]);
  useEffect(() => {
    if (!accessToken) return;
    const timer = window.setTimeout(() => { void loadTeam().catch((e) => setError(e.message)); }, 0);
    return () => window.clearTimeout(timer);
  }, [accessToken, loadTeam, setError]);

  return <section className="mt-6 grid gap-5"><form className="card grid gap-3 p-5 sm:grid-cols-3" onSubmit={async (event) => { event.preventDefault(); const data = new FormData(event.currentTarget); try { const invitation = await request<{ path: string }>("owner/team/invitations", { method: "POST", body: JSON.stringify({ email: String(data.get("email")), cabinId: String(data.get("cabinId")), permission: String(data.get("permission")) }) }); setStaffInviteLink(`${window.location.origin}${invitation.path}`); await loadTeam(); setNotice("Invitatia a fost creata. Trimite manual linkul persoanei."); } catch (error) { setError(error instanceof Error ? error.message : "Invitatia nu a putut fi creata."); } }}><h2 className="text-lg font-bold sm:col-span-3">Invita personal</h2><Field name="email" label="Email" type="email" /><SelectField name="cabinId" label="Cabana" options={cabins.map((cabin) => [cabin.id, cabin.name])} /><SelectField name="permission" label="Permisiune" options={[["CLEANING", "Curatenie"], ["RESERVATIONS", "Citire rezervari"]]} /><p className="text-sm text-stone-600 sm:col-span-2">SmartKey nu trimite invitatii prin email. Linkul apare o singura data si expira in 7 zile.</p><button className="button">Creeaza invitatia</button>{staffInviteLink && <label className="field sm:col-span-3"><span>Link privat de invitatie</span><input readOnly value={staffInviteLink} onFocus={(event) => event.currentTarget.select()} /></label>}</form><article className="card p-5"><h2 className="text-xl font-bold">Permisiuni active</h2>{team.grants.length === 0 && <p className="notice mt-3">Nu exista conturi de personal active.</p>}{team.grants.map((grant) => <div key={String(grant.id)} className="mt-3 flex flex-wrap items-center justify-between gap-3 rounded-lg bg-stone-50 p-3"><span>{String(grant.email)} � {String(grant.cabinName)} � {String(grant.permission)}</span><button className="text-sm text-red-700 underline" onClick={async () => { await request(`owner/team/grants/${String(grant.id)}`, { method: "DELETE" }); await loadTeam(); }}>Revoca accesul</button></div>)}</article><article className="card p-5"><h2 className="text-xl font-bold">Invitatii in asteptare</h2><Rows rows={team.invitations} empty="Nu exista invitatii active." fields={["email", "cabinName", "permission", "expiresAt"]} />{team.invitations.map((invitation) => <button key={String(invitation.id)} className="mr-3 mt-3 text-sm text-red-700 underline" onClick={async () => { await request(`owner/team/invitations/${String(invitation.id)}`, { method: "DELETE" }); await loadTeam(); }}>Revoca invitatia pentru {String(invitation.email)}</button>)}</article></section>;
}
