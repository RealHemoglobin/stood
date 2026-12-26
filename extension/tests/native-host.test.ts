import { afterEach, describe, expect, it, vi } from "vitest";
import {
  NATIVE_HOST_NAME,
  classifyNativeMessagingError,
  queryNativeHostStatus,
  sendNativeHostCommand,
  startLocalServerViaNativeHost,
  stopLocalServerViaNativeHost,
} from "../src/shared/native-host";

afterEach(() => {
  vi.unstubAllGlobals();
  vi.useRealTimers();
});

describe("classifyNativeMessagingError", () => {
  it("classifies missing host error", () => {
    const res = classifyNativeMessagingError("Specified native messaging host not found.");
    expect(res.availability).toBe("not_installed");
    expect(res.errorCode).toBe("not_installed");
  });

  it("classifies forbidden origin error", () => {
    const res = classifyNativeMessagingError(
      "Access to the specified native messaging host is forbidden.",
    );
    expect(res.availability).toBe("forbidden_origin");
    expect(res.errorCode).toBe("forbidden_origin");
  });

  it("classifies host exit and generic errors", () => {
    expect(classifyNativeMessagingError("Native host has exited.").errorCode).toBe("host_exited");
    expect(classifyNativeMessagingError("Unexpected failure").errorCode).toBe("host_error");
  });
});

describe("sendNativeHostCommand", () => {
  it("resolves available response on ok payload", async () => {
    const sendNativeMessage = vi.fn(
      (
        host: string,
        message: unknown,
        callback: (response: unknown) => void,
      ) => {
        expect(host).toBe(NATIVE_HOST_NAME);
        expect(message).toEqual({ action: "status", server_url: "http://127.0.0.1:8765" });
        callback({ ok: true, action: "status", running: true, managed_by: "systemd" });
      },
    );

    vi.stubGlobal("chrome", {
      runtime: {
        lastError: undefined,
        sendNativeMessage,
      },
    });

    const result = await queryNativeHostStatus("http://127.0.0.1:8765");
    expect(result.ok).toBe(true);
    expect(result.availability).toBe("available");
    expect(result.response?.running).toBe(true);
  });

  it("reports not_installed when chrome.runtime.lastError says host not found", async () => {
    const sendNativeMessage = vi.fn(
      (_host: string, _msg: unknown, callback: (response: unknown) => void) => {
        (globalThis as unknown as { chrome: { runtime: { lastError?: { message: string } } } })
          .chrome.runtime.lastError = {
          message: "Specified native messaging host not found.",
        };
        callback(undefined);
      },
    );

    vi.stubGlobal("chrome", {
      runtime: {
        lastError: undefined,
        sendNativeMessage,
      },
    });

    const result = await startLocalServerViaNativeHost("http://127.0.0.1:8765");
    expect(result.ok).toBe(false);
    expect(result.availability).toBe("not_installed");
    expect(result.errorCode).toBe("not_installed");
  });

  it("reports host error payload when response.ok is false", async () => {
    const sendNativeMessage = vi.fn(
      (_host: string, _msg: unknown, callback: (response: unknown) => void) => {
        callback({ ok: false, error_code: "stop_timeout", error: "Still running" });
      },
    );

    vi.stubGlobal("chrome", {
      runtime: {
        lastError: undefined,
        sendNativeMessage,
      },
    });

    const result = await stopLocalServerViaNativeHost("http://127.0.0.1:8765");
    expect(result.ok).toBe(false);
    expect(result.availability).toBe("available");
    expect(result.errorCode).toBe("stop_timeout");
  });

  it("times out cleanly when host never calls back", async () => {
    vi.useFakeTimers();
    const sendNativeMessage = vi.fn();
    vi.stubGlobal("chrome", {
      runtime: {
        lastError: undefined,
        sendNativeMessage,
      },
    });

    const promise = sendNativeHostCommand({ action: "version" }, 200);
    await vi.advanceTimersByTimeAsync(250);
    const result = await promise;
    expect(result.ok).toBe(false);
    expect(result.errorCode).toBe("timeout");
  });
});
