"""FastAPI REST endpoints and bidirectional WebSocket (/ws/dub) for Stood Dub."""

from __future__ import annotations

import asyncio
import json
import logging
import time
from contextlib import asynccontextmanager
from typing import Any

from fastapi import FastAPI, HTTPException, WebSocket, WebSocketDisconnect
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel, Field

from stood_dub import __version__
from stood_dub.audio import STT_SAMPLE_RATE
from stood_dub.engine import ServerConfig, SharedDubbingEngine, get_process_rss_mb
from stood_dub.session import SessionManager
from stood_dub.vram import get_vram_used_mb

logger = logging.getLogger("stood_dub.api")


class ConfigPatchRequest(BaseModel):
    """Subset of server configuration fields allowed to be updated at runtime."""

    source_lang: str | None = None
    target_lang: str | None = None
    whisper_model: str | None = None
    cpu_threads: int | None = Field(default=None, ge=0)
    vad_threshold: float | None = Field(default=None, gt=0.0, lt=1.0)
    vad_min_speech_ms: int | None = Field(default=None, ge=0)
    vad_min_silence_ms: int | None = Field(default=None, ge=0)
    vad_speech_pad_ms: int | None = Field(default=None, ge=0)
    vad_max_segment_s: float | None = Field(default=None, gt=0.0)
    ref_min_seconds: float | None = Field(default=None, gt=0.0)
    ref_max_seconds: float | None = Field(default=None, gt=0.0)
    max_queue_segments: int | None = Field(default=None, ge=1)
    idle_unload_seconds: int | None = Field(default=None, ge=0)


class IdleUnloadMonitor:
    """Schedules automatic model unloading after a configurable idle period."""

    def __init__(self, engine: SharedDubbingEngine, sessions: SessionManager) -> None:
        self.engine = engine
        self.sessions = sessions
        self._task: asyncio.Task[None] | None = None
        self._idle_since: float | None = None
        self._stopped = False

    @property
    def idle_seconds(self) -> float:
        if self.sessions.active_count > 0 or self._idle_since is None:
            return 0.0
        return round(max(0.0, time.monotonic() - self._idle_since), 2)

    def cancel(self) -> None:
        if self._task is not None and not self._task.done():
            self._task.cancel()
        self._task = None

    def mark_active(self) -> None:
        self._idle_since = None
        self.engine.last_activity_at = time.monotonic()
        self.cancel()

    def schedule_if_idle(self) -> None:
        if self._stopped or self.sessions.active_count > 0:
            self._idle_since = None
            self.cancel()
            return
        if self._idle_since is None:
            self._idle_since = time.monotonic()
        self.cancel()
        timeout = float(self.engine.config.idle_unload_seconds)
        if timeout <= 0.0 or not self.engine.any_model_loaded():
            return
        try:
            loop = asyncio.get_running_loop()
        except RuntimeError:
            return
        self._task = loop.create_task(self._wait_and_unload(timeout))

    async def _wait_and_unload(self, delay_s: float) -> None:
        try:
            await asyncio.sleep(delay_s)
            if self._stopped or self.sessions.active_count > 0:
                return
            if not self.engine.any_model_loaded():
                return
            rss_before = get_process_rss_mb()
            unloaded = await self.engine.unload_models_async()
            rss_after = get_process_rss_mb()
            if any(unloaded.values()):
                logger.info(
                    "Auto-unloaded idle models (%s). RSS: %s MiB -> %s MiB",
                    ", ".join(k for k, v in unloaded.items() if v),
                    rss_before,
                    rss_after,
                )
        except asyncio.CancelledError:
            return

    def stop(self) -> None:
        self._stopped = True
        self.cancel()


def create_app(
    config: ServerConfig | None = None,
    engine: SharedDubbingEngine | None = None,
    *,
    own_engine: bool | None = None,
) -> FastAPI:
    """Build the FastAPI app with optional injected config/engine (useful for testing)."""
    cfg = config or (engine.config if engine is not None else ServerConfig.from_env())
    owns_engine = (engine is None) if own_engine is None else own_engine
    dub_engine = engine if engine is not None else SharedDubbingEngine(cfg)
    sessions = SessionManager(dub_engine)
    idle_monitor = IdleUnloadMonitor(dub_engine, sessions)

    @asynccontextmanager
    async def lifespan(app: FastAPI):
        app.state.engine = dub_engine
        app.state.sessions = sessions
        app.state.idle_monitor = idle_monitor
        idle_monitor.schedule_if_idle()
        try:
            yield
        finally:
            idle_monitor.stop()
            await sessions.close_all()
            if owns_engine:
                dub_engine.close()

    app = FastAPI(
        title="Stood Dub Local Server",
        version=__version__,
        description="100% local CPU streaming dubbing server (FastAPI + WebSocket).",
        lifespan=lifespan,
    )
    app.state.engine = dub_engine
    app.state.sessions = sessions
    app.state.idle_monitor = idle_monitor

    app.add_middleware(
        CORSMiddleware,
        allow_origin_regex=r"^(chrome-extension://[a-z]+|https?://(127\.0\.0\.1|localhost)(:\d+)?)$",
        allow_credentials=False,
        allow_methods=["GET", "POST", "PATCH", "DELETE", "OPTIONS"],
        allow_headers=["*"],
    )

    @app.get("/health")
    async def health() -> dict[str, Any]:
        hw = dub_engine.get_hardware_report()
        return {
            "status": "ok",
            "version": __version__,
            "profile": dub_engine.config.profile,
            "recommended_profile": hw.recommended_profile,
            "expected_latency_s": dub_engine.profile_spec.expected_latency_s.to_dict(),
            "hardware_summary": hw.summary(),
            "active_sessions": sessions.active_count,
            "rss_mb": get_process_rss_mb(),
            "vram_used_mb": get_vram_used_mb(),
            "models_loaded": dub_engine.loaded_models(),
            "input_sample_rate": STT_SAMPLE_RATE,
            "output_sample_rate": dub_engine.sample_rate_out,
            "sample_format": "pcm_s16le",
            "idle_unload_seconds": dub_engine.config.idle_unload_seconds,
            "idle_seconds": idle_monitor.idle_seconds,
            "last_unload_at": dub_engine.last_unload_at,
        }

    @app.get("/capabilities")
    async def capabilities() -> dict[str, Any]:
        return dub_engine.get_capabilities()

    @app.get("/models")
    async def models() -> dict[str, Any]:
        return dub_engine.list_models_status()

    @app.post("/models/unload")
    async def unload_models() -> dict[str, Any]:
        if sessions.active_count > 0:
            raise HTTPException(
                status_code=409,
                detail="Cannot unload models while active dubbing sessions are running.",
            )
        rss_before = get_process_rss_mb()
        unloaded = await dub_engine.unload_models_async()
        rss_after = get_process_rss_mb()
        idle_monitor.cancel()
        return {
            "unloaded": unloaded,
            "models_loaded": dub_engine.loaded_models(),
            "rss_mb_before": rss_before,
            "rss_mb": rss_after,
            "last_unload_at": dub_engine.last_unload_at,
        }

    @app.get("/config")
    async def get_config() -> dict[str, Any]:
        return dub_engine.config.to_public_dict()

    @app.patch("/config")
    async def patch_config(payload: ConfigPatchRequest) -> dict[str, Any]:
        updates = payload.model_dump(exclude_none=True)
        try:
            updated = dub_engine.update_config(updates)
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc
        if "idle_unload_seconds" in updates:
            idle_monitor.schedule_if_idle()
        return updated

    @app.get("/sessions")
    async def list_sessions() -> dict[str, Any]:
        items = sessions.list_info()
        return {"active_sessions": len(items), "sessions": items}

    @app.delete("/sessions/{session_id}")
    async def delete_session(session_id: str) -> dict[str, Any]:
        deleted = await sessions.close_session(session_id)
        if not deleted:
            raise HTTPException(status_code=404, detail=f"Session '{session_id}' not found.")
        idle_monitor.schedule_if_idle()
        return {"deleted": True, "session_id": session_id}

    @app.websocket("/ws/dub")
    async def ws_dub(websocket: WebSocket) -> None:
        await websocket.accept()
        send_lock = asyncio.Lock()
        ws_closed = False

        async def send_event(payload: dict[str, Any], audio_bytes: bytes | None = None) -> None:
            nonlocal ws_closed
            if ws_closed:
                return
            async with send_lock:
                if ws_closed:
                    return
                try:
                    await websocket.send_json(payload)
                    if audio_bytes:
                        await websocket.send_bytes(audio_bytes)
                except Exception:
                    ws_closed = True

        idle_monitor.mark_active()
        session = sessions.create(on_output=send_event)
        try:
            await send_event({
                "type": "ready",
                "session_id": session.session_id,
                "input_sample_rate": STT_SAMPLE_RATE,
                "output_sample_rate": dub_engine.sample_rate_out,
                "sample_format": "pcm_s16le",
                "source_lang": session.config.source_lang,
                "target_lang": session.config.target_lang,
                "ref_min_seconds": session.config.ref_min_seconds,
            })

            while not session.is_closed and not ws_closed:
                message = await websocket.receive()
                if message.get("type") == "websocket.disconnect":
                    break

                raw_bytes = message.get("bytes")
                if raw_bytes is not None:
                    await session.push_pcm16(raw_bytes)
                    continue

                raw_text = message.get("text")
                if raw_text is None:
                    continue

                try:
                    data = json.loads(raw_text)
                    if not isinstance(data, dict):
                        raise ValueError("JSON control message must be an object.")
                except Exception as exc:
                    await send_event({
                        "type": "error",
                        "session_id": session.session_id,
                        "code": "invalid_json",
                        "message": str(exc),
                        "recoverable": True,
                    })
                    continue

                msg_type = str(data.get("type", "")).strip().lower()
                if msg_type == "start":
                    try:
                        updated = session.update_config(
                            source_lang=data.get("source_lang"),
                            target_lang=data.get("target_lang"),
                            ref_min_seconds=data.get("ref_min_seconds"),
                            ref_max_seconds=data.get("ref_max_seconds"),
                        )
                        ref_audio_b64 = data.get("ref_audio_b64")
                        if ref_audio_b64:
                            await session.set_manual_reference(
                                ref_audio_b64,
                                ref_text=data.get("ref_text"),
                                sample_rate=int(data.get("ref_sample_rate", STT_SAMPLE_RATE)),
                            )
                        await send_event({
                            "type": "status",
                            "session_id": session.session_id,
                            "state": "started",
                            **updated,
                        })
                    except Exception as exc:
                        await send_event({
                            "type": "error",
                            "session_id": session.session_id,
                            "code": "start_error",
                            "message": str(exc),
                            "recoverable": True,
                        })
                elif msg_type == "config":
                    try:
                        updated = session.update_config(
                            source_lang=data.get("source_lang"),
                            target_lang=data.get("target_lang"),
                            ref_min_seconds=data.get("ref_min_seconds"),
                            ref_max_seconds=data.get("ref_max_seconds"),
                        )
                        await send_event({
                            "type": "status",
                            "session_id": session.session_id,
                            "state": "config_updated",
                            **updated,
                        })
                    except Exception as exc:
                        await send_event({
                            "type": "error",
                            "session_id": session.session_id,
                            "code": "config_error",
                            "message": str(exc),
                            "recoverable": True,
                        })
                elif msg_type == "recapture_reference":
                    await session.recapture_reference()
                elif msg_type == "flush":
                    await session.flush(wait=bool(data.get("wait", False)))
                    await send_event({
                        "type": "status",
                        "session_id": session.session_id,
                        "state": "flushed",
                    })
                elif msg_type in ("cancel", "stop"):
                    await send_event({
                        "type": "status",
                        "session_id": session.session_id,
                        "state": "stopped",
                    })
                    break
                elif msg_type == "ping":
                    await send_event({
                        "type": "pong",
                        "session_id": session.session_id,
                        "rss_mb": get_process_rss_mb(),
                    })
                else:
                    await send_event({
                        "type": "error",
                        "session_id": session.session_id,
                        "code": "unknown_message_type",
                        "message": f"Unsupported message type '{msg_type}'.",
                        "recoverable": True,
                    })
        except WebSocketDisconnect:
            pass
        except Exception as exc:
            logger.exception("WebSocket session %s error: %s", session.session_id, exc)
            await send_event({
                "type": "error",
                "session_id": session.session_id,
                "code": "server_error",
                "message": str(exc),
                "recoverable": False,
            })
        finally:
            ws_closed = True
            await sessions.close_session(session.session_id)
            idle_monitor.schedule_if_idle()

    return app
