export const paymentStatusLabels: Record<string, string> = {
  NOT_RECORDED: "Neplătit",
  PENDING: "În așteptare",
  PARTIAL: "Plătit parțial",
  DEPOSIT_PAID: "Avans plătit",
  PAID: "Achitat",
};

export function paymentStatusLabel(status: string) {
  return paymentStatusLabels[status] ?? status;
}
