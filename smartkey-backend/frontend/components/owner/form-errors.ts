export type FieldErrors = Record<string, string>;

export function formFieldName(target: EventTarget | null) {
  return target instanceof HTMLInputElement || target instanceof HTMLTextAreaElement || target instanceof HTMLSelectElement
    ? target.name : "";
}

export function backendFieldErrors(error: unknown): FieldErrors {
  if (!error || typeof error !== "object" || !("problem" in error)) return {};
  const problem = (error as { problem?: Record<string, unknown> }).problem;
  if (!problem) return {};
  const result: FieldErrors = {};
  const fields = problem.fieldErrors ?? problem.errors ?? problem.validationErrors;
  if (Array.isArray(fields)) {
    for (const item of fields) {
      if (!item || typeof item !== "object") continue;
      const value = item as Record<string, unknown>;
      if (typeof value.field !== "string") continue;
      const field = value.field.split(/[.[\]]/).filter(Boolean).at(-1);
      const message = value.message ?? value.defaultMessage;
      if (field && typeof message === "string") result[field] = message;
    }
  } else if (fields && typeof fields === "object") {
    for (const [field, message] of Object.entries(fields)) {
      if (typeof message === "string") result[field.split(/[.[\]]/).filter(Boolean).at(-1) ?? field] = message;
    }
  }
  return result;
}

export function backendMessage(error: unknown, fallback: string) {
  return error instanceof Error && error.message.trim() ? error.message : fallback;
}
