import { afterEach, describe, expect, it, vi } from "vitest";
import { checkServerHealth } from "../src/shared/health";

describe("checkServerHealth", () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("parses profile and expected_latency_s with server {min, typical, max} keys", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue({
        ok: true,
        json: async () => ({
          status: "ok",
          version: "0.2.0",
          active_sessions: 1,
          profile: "gpu-quality",
          expected_latency_s: {
            min: 4.5,
            typical: 6.5,
            max: 10.0,
          },
        }),
      }),
    );

    const result = await checkServerHealth("http://127.0.0.1:8765");
    expect(result.online).toBe(true);
    expect(result.profile).toBe("gpu-quality");
    expect(result.expectedLatencyS).toEqual({
      minS: 4.5,
      typicalS: 6.5,
      maxS: 10.0,
    });
  });

  it("also parses {min_s, typical_s, max_s} keys if provided", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue({
        ok: true,
        json: async () => ({
          status: "ok",
          version: "0.2.0",
          active_sessions: 1,
          profile: "gpu-quality",
          expected_latency_s: {
            min_s: 3.5,
            typical_s: 10.5,
            max_s: 16.0,
          },
        }),
      }),
    );

    const result = await checkServerHealth("http://127.0.0.1:8765");
    expect(result.online).toBe(true);
    expect(result.profile).toBe("gpu-quality");
    expect(result.expectedLatencyS).toEqual({
      minS: 3.5,
      typicalS: 10.5,
      maxS: 16.0,
    });
  });

  it("stays backwards compatible when profile and expected_latency_s are missing or invalid", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue({
        ok: true,
        json: async () => ({
          status: "ok",
          version: "0.1.0",
        }),
      }),
    );

    const missing = await checkServerHealth("http://127.0.0.1:8765");
    expect(missing.online).toBe(true);
    expect(missing.profile).toBeUndefined();
    expect(missing.expectedLatencyS).toBeUndefined();

    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue({
        ok: true,
        json: async () => ({
          status: "ok",
          profile: "   ",
          expected_latency_s: {
            min_s: -1,
            typical_s: 5,
            max_s: "bad",
          },
        }),
      }),
    );

    const invalid = await checkServerHealth("http://127.0.0.1:8765");
    expect(invalid.online).toBe(true);
    expect(invalid.profile).toBeUndefined();
    expect(invalid.expectedLatencyS).toBeUndefined();
  });
});
