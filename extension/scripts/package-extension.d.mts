export interface AuditResult {
  errors: string[];
  warnings: string[];
}

export interface DistAuditResult extends AuditResult {
  manifest: Record<string, unknown> | null;
  files: string[];
}

export const ALLOWED_PERMISSIONS: ReadonlySet<string>;
export const FORBIDDEN_PERMISSIONS: ReadonlySet<string>;
export const ALLOWED_HOST_PERMISSIONS: ReadonlySet<string>;

export function auditManifestObject(
  manifest: unknown,
  distFilesSet?: ReadonlySet<string> | null,
): AuditResult;

export function auditDistDirectory(distDir?: string): DistAuditResult;
