import type { ExtensionSettings } from "./config";

export type SessionPhase =
  | "idle"
  | "starting"
  | "capturing_reference"
  | "dubbing"
  | "error";

export interface LastSegmentInfo {
  segmentIndex: number;
  sourceText: string;
  translatedText: string;
  detectedLang: string;
  totalS: number;
  durationS: number;
}

export interface SessionState {
  phase: SessionPhase;
  activeTabId: number | null;
  activeTabTitle: string | null;
  sessionId: string | null;
  referenceReady: boolean;
  referenceDurationS: number;
  lastSegment: LastSegmentInfo | null;
  errorMessage: string | null;
  queueDrops: number;
}

export const INITIAL_SESSION_STATE: SessionState = {
  phase: "idle",
  activeTabId: null,
  activeTabTitle: null,
  sessionId: null,
  referenceReady: false,
  referenceDurationS: 0,
  lastSegment: null,
  errorMessage: null,
  queueDrops: 0,
};

// Messages sent from Popup -> Service Worker
export type PopupToBackgroundMessage =
  | { type: "GET_STATE" }
  | { type: "START_DUBBING"; tabId: number; tabTitle?: string; settings?: Partial<ExtensionSettings> }
  | { type: "STOP_DUBBING" }
  | { type: "UPDATE_SETTINGS"; patch: Partial<ExtensionSettings> }
  | { type: "SET_VOLUME"; volume: number }
  | { type: "RECAPTURE_VOICE" };

// Messages sent from Service Worker -> Offscreen Document
export type BackgroundToOffscreenMessage =
  | {
      type: "OFFSCREEN_START";
      tabId: number;
      streamId: string;
      settings: ExtensionSettings;
    }
  | { type: "OFFSCREEN_STOP" }
  | { type: "OFFSCREEN_SET_VOLUME"; volume: number }
  | { type: "OFFSCREEN_UPDATE_CONFIG"; sourceLang: string; targetLang: string }
  | { type: "OFFSCREEN_RECAPTURE" };

// Messages sent from Offscreen Document -> Service Worker
export type OffscreenToBackgroundMessage =
  | { type: "OFFSCREEN_STATE"; state: Partial<SessionState> }
  | { type: "OFFSCREEN_STOPPED"; reason?: string }
  | { type: "OFFSCREEN_ERROR"; message: string; recoverable?: boolean };

// Broadcast from Service Worker -> Popup
export interface StateBroadcastMessage {
  type: "STATE_UPDATED";
  state: SessionState;
}

export type BackgroundResponse<T = unknown> =
  | { ok: true; data: T }
  | { ok: false; error: string };
