"""FastAPI entrypoint exposing the Libro-Bot vision service API (Section 6.1)."""

from __future__ import annotations

import asyncio
import logging
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager

from fastapi import FastAPI, File, HTTPException, Request, UploadFile, status
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import StreamingResponse

from app.config import Settings
from app.decoders.barcode import DecoderUnavailableError, InvalidImageError
from app.models import (
    CameraControlRequest,
    CameraControlResponse,
    DecodeResponse,
    HealthResponse,
    SessionRequest,
    SessionResponse,
)
from app.service import VisionService

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s %(levelname)s [%(name)s] %(message)s",
)


def create_app(
    settings: Settings | None = None,
    service: VisionService | None = None,
) -> FastAPI:
    """Create and configure the FastAPI application instance."""
    resolved_settings = settings or Settings()
    resolved_service = service or VisionService(resolved_settings)

    @asynccontextmanager
    async def lifespan(_app: FastAPI) -> AsyncIterator[None]:
        resolved_service.start()
        try:
            yield
        finally:
            resolved_service.stop()

    app = FastAPI(
        title="Libro-Bot Vision Service",
        version="0.1.0",
        description=(
            "Edge perception service owning camera capture, barcode decoding, MJPEG streaming, "
            "and resilient buffered scan-event delivery to the Spring Boot core platform."
        ),
        lifespan=lifespan,
    )

    app.state.vision_service = resolved_service

    app.add_middleware(
        CORSMiddleware,
        allow_origins=resolved_settings.cors_origins_list,
        allow_credentials=False,
        allow_methods=["GET", "POST", "OPTIONS"],
        allow_headers=["*"],
    )

    @app.get("/health", response_model=HealthResponse, tags=["Ops"])
    def get_health() -> HealthResponse:
        """Report service liveness, camera state, active session, and buffer metrics."""
        return resolved_service.health()

    @app.get("/video_feed", tags=["Camera"])
    async def video_feed(request: Request) -> StreamingResponse:
        """Stream annotated JPEG frames as MJPEG (multipart/x-mixed-replace)."""

        async def frame_stream() -> AsyncIterator[bytes]:
            while not await request.is_disconnected():
                jpeg = resolved_service.camera.get_annotated_jpeg()
                if jpeg is not None:
                    yield (
                        b"--frame\r\n"
                        b"Content-Type: image/jpeg\r\n\r\n" + jpeg + b"\r\n"
                    )
                    await asyncio.sleep(0.03)
                else:
                    await asyncio.sleep(0.1)

        return StreamingResponse(
            frame_stream(),
            media_type="multipart/x-mixed-replace; boundary=frame",
        )

    @app.post("/camera/control", response_model=CameraControlResponse, tags=["Camera"])
    def camera_control(payload: CameraControlRequest) -> CameraControlResponse:
        """Start, pause, or stop the camera worker and optionally adjust resolution/index."""
        return resolved_service.control_camera(payload)

    @app.post("/v1/decode", response_model=DecodeResponse, tags=["Decoding"])
    async def decode_image(file: UploadFile = File(...)) -> DecodeResponse:
        """Decode barcodes from an uploaded image (used by tests and future browser upload)."""
        max_bytes = resolved_settings.decode_max_upload_bytes
        raw = await file.read(max_bytes + 1)
        if len(raw) > max_bytes:
            raise HTTPException(
                status_code=status.HTTP_413_REQUEST_ENTITY_TOO_LARGE,
                detail=f"Uploaded image exceeds maximum allowed size of {max_bytes} bytes.",
            )
        try:
            return resolved_service.decode_bytes(raw)
        except InvalidImageError as exc:
            raise HTTPException(
                status_code=status.HTTP_400_BAD_REQUEST,
                detail=str(exc),
            ) from exc
        except DecoderUnavailableError as exc:
            raise HTTPException(
                status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
                detail=str(exc),
            ) from exc

    @app.get("/session", response_model=SessionResponse, tags=["Session"])
    def get_session() -> SessionResponse:
        """Return the currently bound audit session ID (or null if idle)."""
        return SessionResponse(sessionId=resolved_service.get_session_id())

    @app.post("/session", response_model=SessionResponse, tags=["Session"])
    def set_session(payload: SessionRequest) -> SessionResponse:
        """Set or clear the active audit session ID carried on emitted scan events."""
        active = resolved_service.set_session_id(payload.sessionId)
        return SessionResponse(sessionId=active)

    return app


app = create_app()
