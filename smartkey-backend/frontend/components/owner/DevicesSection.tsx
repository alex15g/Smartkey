"use client";

import { useState } from "react";
import type { Dispatch, SetStateAction } from "react";
import { KeyBoxPanel } from "./KeyBoxPanel";
import { MessageTemplate, MessageTemplatesPanel } from "./MessageTemplatesPanel";
import { Rows } from "./OwnerFormParts";
import type { Box, OwnerContext, Row } from "./owner-shared";

type Props = { ctx: OwnerContext; boxes: Box[]; setBoxes: Dispatch<SetStateAction<Box[]>>; templates: MessageTemplate[]; setTemplates: Dispatch<SetStateAction<MessageTemplate[]>>; messages: Row[] };

export function DevicesSection({ ctx, boxes, setBoxes, templates, setTemplates, messages }: Props) {
  const { request, cabins } = ctx;
  const [events, setEvents] = useState<Row[]>([]);
  return <section className="mt-6 grid gap-5"><div className="grid gap-5 lg:grid-cols-2"><KeyBoxPanel boxes={boxes} cabins={cabins} request={request} onBoxesChange={setBoxes} onShowHistory={async (boxId, kind) => setEvents(await request<Row[]>(`key-boxes/${boxId}/${kind}?limit=50`))} /><article className="card p-5"><h2 className="text-xl font-bold">Mesaje către oaspeți</h2><p className="mt-1 text-sm text-stone-500">Jurnalul expune status și metadate, fără corpul criptat sau PIN-uri.</p><Rows rows={messages} empty="Nu există mesaje în jurnal." fields={["type", "status", "scheduledAt", "sentAt", "attempts", "lastError"]} /><MessageTemplatesPanel templates={templates} request={request} onTemplatesChange={setTemplates} /></article></div><article className="card p-5"><h2 className="text-lg font-bold">Istoric selectat</h2><Rows rows={events} empty="Selectează evenimente, alerte sau comenzi de la un dispozitiv." fields={["eventType", "occurredAt", "status", "detail", "createdAt"]} /></article></section>;
}
