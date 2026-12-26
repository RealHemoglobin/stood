export interface LanguageOption {
  readonly code: string;
  readonly label: string;
}

export const SUPPORTED_LANGUAGES: readonly LanguageOption[] = [
  { code: "en", label: "English" },
  { code: "es", label: "Español" },
  { code: "fr", label: "Français" },
  { code: "de", label: "Deutsch" },
  { code: "pt", label: "Português" },
  { code: "it", label: "Italiano" },
  { code: "zh", label: "中文" },
  { code: "ja", label: "日本語" },
  { code: "ko", label: "한국어" },
] as const;

export const SOURCE_LANGUAGE_OPTIONS: readonly LanguageOption[] = [
  { code: "auto", label: "Detección automática" },
  ...SUPPORTED_LANGUAGES,
] as const;

const VALID_TARGET_CODES = new Set(SUPPORTED_LANGUAGES.map((l) => l.code));
const VALID_SOURCE_CODES = new Set(["auto", ...VALID_TARGET_CODES]);

export function isValidTargetLang(code: string): boolean {
  return VALID_TARGET_CODES.has(code);
}

export function isValidSourceLang(code: string): boolean {
  return VALID_SOURCE_CODES.has(code);
}

export function getLanguageLabel(code: string): string {
  if (code === "auto") {
    return "Detección automática";
  }
  return SUPPORTED_LANGUAGES.find((l) => l.code === code)?.label ?? code;
}
