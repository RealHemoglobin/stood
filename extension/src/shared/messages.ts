import type { ExtensionSettings, SyncMode } from "./config";
import type { NativeHostAvailability } from "./native-host";

export type ServerControlTransition = "idle" | "starting" | "stopping";

export interface ServerControlState {
  availability: NativeHostAvailability;
  transition: ServerControlTransition;
  running: boolean | null;
  managedBy: string | null;
  hostVersion: string | null;
  error: string | null;
}

export const INITIAL_SERVER_CONTROL_STATE: ServerControlState = {
  availability: "unknown",
  transition: "idle",
  running: null,
  managedBy: null,
  hostVersion: null,
  error: null,
};

export type SessionPhase =
  | "idle"
  | "starting"
  | "capturing_reference"
  | "dubbing"
  | "error";

export type EffectiveSyncMode = "sync" | "live";

export type VideoSyncReason =
  | "ok"
  | "live_stream"
  | "drm_protected"
  | "cors_blocked"
  | "no_video"
  | "user_live_mode"
  | "unsupported"
  | "idle";

export interface VideoSyncState {
  active: boolean;
  effectiveMode: EffectiveSyncMode;
  reason: VideoSyncReason;
  targetDelayMs: number;
  bufferedMs: number;
  fps: number;
  isLiveDetected: boolean;
}

export const INITIAL_VIDEO_SYNC_STATE: VideoSyncState = {
  active: false,
  effectiveMode: "live",
  reason: "idle",
  targetDelayMs: 0,
  bufferedMs: 0,
  fps: 0,
  isLiveDetected: false,
};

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
  videoSync: VideoSyncState;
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
  videoSync: { ...INITIAL_VIDEO_SYNC_STATE },
};

// Messages sent from Popup -> Service Worker
export type PopupToBackgroundMessage =
  | { type: "GET_STATE" }
  | { type: "GET_NATIVE_HOST_STATUS" }
  | { type: "START_LOCAL_SERVER" }
  | { type: "STOP_LOCAL_SERVER" }
  | { type: "START_DUBBING"; tabId: number; tabTitle?: string; settings?: Partial<ExtensionSettings> }
  | { type: "STOP_DUBBING" }
  | { type: "UPDATE_SETTINGS"; patch: Partial<ExtensionSettings> }
  | { type: "SET_VOLUME"; volume: number }
  | { type: "SET_DUB_VOLUME"; volume: number }
  | { type: "SET_SYNC_SETTINGS"; syncMode?: SyncMode; syncOffsetMs?: number }
  | { type: "RECAPTURE_VOICE" };

// Messages sent from Service Worker -> Content Script
export type BackgroundToContentMessage =
  | {
      type: "CONTENT_SYNC_START";
      syncMode: SyncMode;
      syncOffsetMs: number;
      baseDelayMs: number;
      maxBufferMs?: number;
    }
  | {
      type: "CONTENT_SYNC_UPDATE";
      syncMode?: SyncMode;
      syncOffsetMs?: number;
      baseDelayMs?: number;
      maxBufferMs?: number;
    }
  | { type: "CONTENT_SYNC_STOP" };

// Messages sent from Content Script -> Service Worker
export interface ContentSyncStatusMessage {
  type: "CONTENT_SYNC_STATUS";
  status: VideoSyncState;
}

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
  | { type: "OFFSCREEN_SET_DUB_VOLUME"; volume: number }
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

export interface ServerControlBroadcastMessage {
  type: "SERVER_CONTROL_UPDATED";
  control: ServerControlState;
}

export type BackgroundResponse<T = unknown> =
  | { ok: true; data: T }
  | { ok: false; error: string };
