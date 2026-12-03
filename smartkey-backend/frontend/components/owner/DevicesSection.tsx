"use client";

import { useState } from "react";
import type { Dispatch, SetStateAction } from "react";
import { useLocale, useT } from "../../lib/i18n/context";
import { historyFields, historyRows } from "./device-history";
import { KeyBoxPanel, type HistoryKind } from "./KeyBoxPanel";
import { messageLogRows } from "./message-log";
import { MessageTemplate, MessageTemplatesPanel } from "./MessageTemplatesPanel";
import { Rows } from "./OwnerFormParts";
import type { Box, OwnerContext, Row } from "./owner-shared";

type Props = { ctx: OwnerContext; boxes: Box[]; setBoxes: Dispatch<SetStateAction<Box[]>>; templates: MessageTemplate[]; setTemplates: Dispatch<SetStateAction<MessageTemplate[]>>; messages: Row[] };

export function DevicesSection({ ctx, boxes, setBoxes, templates, setTemplates, messages }: Props) {
  const { request, cabins } = ctx;
  const t = useT();
  const locale = useLocale();
  const [history, setHistory] = useState<{ kind: HistoryKind; rows: Row[] }>({ kind: "events", rows: [] });
  return <section className="mt-6 grid gap-5"><div className="grid grid-cols-1 gap-5 lg:grid-cols-2"><KeyBoxPanel boxes={boxes} cabins={cabins} request={request} onBoxesChange={setBoxes} onShowHistory={async (boxId, kind) => setHistory({ kind, rows: await request<Row[]>(`key-boxes/${boxId}/${kind}?limit=50`) })} /><article className="card p-5"><h2 className="text-xl font-bold">{t("owner.dv.messages")}</h2><p className="mt-1 text-sm text-stone-500">{t("owner.dv.messagesHint")}</p><Rows rows={messageLogRows(messages, locale)} empty={t("owner.dv.noMessages")} stack fields={["type", "status", "scheduledAt", "sentAt", "attempts", "lastError"]} badges={{ status: "message" }} /><MessageTemplatesPanel templates={templates} request={request} onTemplatesChange={setTemplates} /></article></div><article className="card p-5"><h2 className="text-lg font-bold">{t("owner.dv.selected")}</h2>{history.kind !== "commands" && history.rows.some((row) => row.late === true) && <p className="notice mt-3 text-sm">{t("owner.dv.lateHint")}</p>}<Rows rows={historyRows(history.rows, history.kind, locale)} empty={t("owner.dv.selectHistory")} fields={historyFields(history.kind)} /></article></section>;
}
