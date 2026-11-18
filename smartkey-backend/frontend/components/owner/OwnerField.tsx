import type { InputHTMLAttributes, TextareaHTMLAttributes } from "react";

type SharedFieldProps = {
  name: string;
  label: string;
  required?: boolean;
  error?: string;
  hint?: string;
  span?: boolean;
  onValueChange?: () => void;
};

type InputFieldProps = SharedFieldProps & Omit<InputHTMLAttributes<HTMLInputElement>, "name" | "required">;
type TextFieldProps = SharedFieldProps & Omit<TextareaHTMLAttributes<HTMLTextAreaElement>, "name" | "required">;

export function OwnerField({ name, label, required = false, error, hint, span = false,
  onValueChange, className = "", ...inputProps }: InputFieldProps) {
  const descriptionId = error ? `${name}-error` : hint ? `${name}-hint` : undefined;
  return <div className={`field ${span ? "sm:col-span-2" : ""}`}>
    <label htmlFor={name}>{label}{required && <span className="ml-1 text-red-700" aria-hidden="true">*</span>}</label>
    <input {...inputProps} id={name} name={name} required={required} aria-invalid={error ? true : undefined}
      aria-describedby={descriptionId} onChange={(event) => { inputProps.onChange?.(event); onValueChange?.(); }}
      className={`${className} ${error ? "border-red-400 focus:border-red-500 focus:outline-red-100" : ""}`.trim()} />
    {error && <p className="text-sm text-red-700" id={`${name}-error`}>{error}</p>}
    {!error && hint && <p className="text-xs text-stone-500" id={`${name}-hint`}>{hint}</p>}
  </div>;
}

export function OwnerTextField({ name, label, required = false, error, hint, span = false,
  onValueChange, className = "", ...textareaProps }: TextFieldProps) {
  const descriptionId = error ? `${name}-error` : hint ? `${name}-hint` : undefined;
  return <div className={`field ${span ? "sm:col-span-2" : ""}`}>
    <label htmlFor={name}>{label}{required && <span className="ml-1 text-red-700" aria-hidden="true">*</span>}</label>
    <textarea {...textareaProps} id={name} name={name} required={required} aria-invalid={error ? true : undefined}
      aria-describedby={descriptionId} onChange={(event) => { textareaProps.onChange?.(event); onValueChange?.(); }}
      className={`${className} ${error ? "border-red-400 focus:border-red-500 focus:outline-red-100" : ""}`.trim()} />
    {error && <p className="text-sm text-red-700" id={`${name}-error`}>{error}</p>}
    {!error && hint && <p className="text-xs text-stone-500" id={`${name}-hint`}>{hint}</p>}
  </div>;
}
