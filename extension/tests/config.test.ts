import { describe, expect, it } from "vitest";
import {
  clampSyncOffsetMs,
  clampVolume,
  DEFAULT_SERVER_RELEASES_URL,
  isValidSyncMode,
  resolveServerReleasesUrl,
  sanitizeSettings,
  SERVER_RELEASES_URL,
  toWebSocketDubUrl,
  validateLocalServerUrl,
} from "../src/shared/config";

describe("validateLocalServerUrl", () => {
  it("accepts 127.0.0.1 and localhost HTTP origins", () => {
    expect(validateLocalServerUrl("http://127.0.0.1:8765")).toEqual({
      valid: true,
      normalizedUrl: "http://127.0.0.1:8765",
    });
    expect(validateLocalServerUrl("  http://localhost:9000/  ")).toEqual({
      valid: true,
      normalizedUrl: "http://localhost:9000",
    });
  });

  it("rejects remote domains, https, paths, and credentials", () => {
    expect(validateLocalServerUrl("http://example.com:8765").valid).toBe(false);
    expect(validateLocalServerUrl("https://127.0.0.1:8765").valid).toBe(false);
    expect(validateLocalServerUrl("http://127.0.0.1:8765/api").valid).toBe(false);
    expect(validateLocalServerUrl("http://user:pass@127.0.0.1:8765").valid).toBe(false);
    expect(validateLocalServerUrl("ftp://127.0.0.1:8765").valid).toBe(false);
    expect(validateLocalServerUrl("").valid).toBe(false);
  });
});

describe("toWebSocketDubUrl", () => {
  it("derives ws://<host>:<port>/ws/dub from valid HTTP local origin", () => {
    expect(toWebSocketDubUrl("http://127.0.0.1:8765")).toBe("ws://127.0.0.1:8765/ws/dub");
    expect(toWebSocketDubUrl("http://localhost:8080")).toBe("ws://localhost:8080/ws/dub");
  });

  it("throws on non-local URLs", () => {
    expect(() => toWebSocketDubUrl("http://remote.server:8765")).toThrow();
  });
});

describe("sanitizeSettings & clampVolume", () => {
  it("clamps volume to [0, 1]", () => {
    expect(clampVolume(-0.2)).toBe(0);
    expect(clampVolume(0.45)).toBe(0.45);
    expect(clampVolume(2.5)).toBe(1);
    expect(clampVolume(Number.NaN)).toBe(0);
  });

  it("falls back to safe defaults for invalid fields", () => {
    const clean = sanitizeSettings({
      serverUrl: "https://evil.example.com",
      sourceLang: "xx",
      targetLang: "auto", // auto is not allowed for target
      originalVolume: 4,
      dubVolume: -0.5,
      syncMode: "invalid" as "auto",
      syncOffsetMs: 9999,
    });
    expect(clean).toEqual({
      serverUrl: "http://127.0.0.1:8765",
      sourceLang: "auto",
      targetLang: "es",
      originalVolume: 1,
      dubVolume: 0,
      syncMode: "auto",
      syncOffsetMs: 2000,
      autoStartServer: true,
    });

    const withDefaultDub = sanitizeSettings({});
    expect(withDefaultDub.dubVolume).toBe(0.7);
  });

  it("validates syncMode and clamps/rounds syncOffsetMs", () => {
    expect(isValidSyncMode("auto")).toBe(true);
    expect(isValidSyncMode("sync")).toBe(true);
    expect(isValidSyncMode("live")).toBe(true);
    expect(isValidSyncMode("turbo")).toBe(false);

    expect(clampSyncOffsetMs(-5000)).toBe(-2000);
    expect(clampSyncOffsetMs(5000)).toBe(2000);
    expect(clampSyncOffsetMs(240)).toBe(200);
    expect(clampSyncOffsetMs(-260)).toBe(-300);
    expect(clampSyncOffsetMs(Number.NaN)).toBe(0);
  });

  it("exposes the official GitHub Releases URL for downloading the local server", () => {
    expect(SERVER_RELEASES_URL).toBe(DEFAULT_SERVER_RELEASES_URL);
    expect(DEFAULT_SERVER_RELEASES_URL).toBe(
      "https://github.com/RealHemoglobin/stood/releases/latest",
    );
  });

  it("resolves VITE_STOOD_DUB_RELEASES_URL safely (https only)", () => {
    expect(resolveServerReleasesUrl(undefined)).toBe(DEFAULT_SERVER_RELEASES_URL);
    expect(resolveServerReleasesUrl("   ")).toBe(DEFAULT_SERVER_RELEASES_URL);
    expect(
      resolveServerReleasesUrl("https://github.com/example/custom-stood/releases/latest"),
    ).toBe("https://github.com/example/custom-stood/releases/latest");
    expect(resolveServerReleasesUrl("http://insecure.example.com/releases")).toBe(
      DEFAULT_SERVER_RELEASES_URL,
    );
    expect(resolveServerReleasesUrl("https://user:pass@example.com/releases")).toBe(
      DEFAULT_SERVER_RELEASES_URL,
    );
    expect(resolveServerReleasesUrl("not-a-valid-url")).toBe(DEFAULT_SERVER_RELEASES_URL);
  });
});
