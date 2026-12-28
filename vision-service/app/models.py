"""Pydantic models matching docs/api-contract.md and docs/scan-event.schema.json."""

from __future__ import annotations

from datetime import UTC, datetime
from enum import StrEnum

from pydantic import BaseModel, ConfigDict, Field


class CameraState(StrEnum):
    """Operational state of the camera worker."""

    STOPPED = "STOPPED"
    PAUSED = "PAUSED"
    PLAYING = "PLAYING"


class CameraAction(StrEnum):
    """Allowed commands accepted by POST /camera/control."""

    START = "START"
    PAUSE = "PAUSE"
    STOP = "STOP"


class HealthStatus(StrEnum):
    """Health statuses reported by GET /health."""

    UP = "UP"
    DEGRADED = "DEGRADED"
    CAMERA_DISCONNECTED = "CAMERA_DISCONNECTED"


class BarcodeDetection(BaseModel):
    """Single barcode detected in a frame."""

    value: str = Field(min_length=1, max_length=64)
    symbology: str | None = Field(default=None, max_length=32)
    confidence: float | None = Field(default=None, ge=0.0, le=1.0)
    bbox: tuple[int, int, int, int] = Field(description="[x, y, width, height]")


class DecodeResponse(BaseModel):
    """Response returned by POST /v1/decode (Section 6.1 of master plan)."""

    barcodes: list[BarcodeDetection] = Field(default_factory=list)
    ocr: str | None = None
    colorHint: str | None = None  # noqa: N815 - contract JSON key


class CameraConfig(BaseModel):
    """Active camera capture configuration."""

    index: int = Field(ge=0)
    width: int = Field(ge=160, le=3840)
    height: int = Field(ge=120, le=2160)


class CameraControlRequest(BaseModel):
    """Payload accepted by POST /camera/control."""

    action: CameraAction
    index: int | None = Field(default=None, ge=0)
    width: int | None = Field(default=None, ge=160, le=3840)
    height: int | None = Field(default=None, ge=120, le=2160)


class CameraControlResponse(BaseModel):
    """Response returned by POST /camera/control."""

    status: str = "success"
    cameraState: CameraState  # noqa: N815 - contract JSON key
    camera: CameraConfig


class SessionRequest(BaseModel):
    """Payload accepted by POST /session to bind or clear active audit session."""

    model_config = ConfigDict(str_strip_whitespace=True)

    sessionId: str | None = Field(default=None, max_length=36)  # noqa: N815


class SessionResponse(BaseModel):
    """Response returned by GET/POST /session."""

    sessionId: str | None = None  # noqa: N815


class PublisherStats(BaseModel):
    """Counters exposed on /health for observability."""

    bufferedEvents: int = 0  # noqa: N815
    sentEvents: int = 0  # noqa: N815
    failedAttempts: int = 0  # noqa: N815
    droppedOverflowEvents: int = 0  # noqa: N815
    rejectedEvents: int = 0  # noqa: N815
    lastError: str | None = None  # noqa: N815


class HealthResponse(BaseModel):
    """Response returned by GET /health."""

    status: HealthStatus
    cameraState: CameraState  # noqa: N815
    cameraConnected: bool  # noqa: N815
    activeSessionId: str | None = None  # noqa: N815
    publisher: PublisherStats


class ScanEventPayload(BaseModel):
    """Contract payload sent to Core POST /api/v1/internal/scan-events."""

    model_config = ConfigDict(extra="forbid")

    eventId: str = Field(min_length=1, max_length=36)  # noqa: N815
    sessionId: str = Field(min_length=1, max_length=36)  # noqa: N815
    barcode: str = Field(min_length=1, max_length=64)
    symbology: str | None = Field(default=None, max_length=32)
    confidence: float | None = Field(default=None, ge=0.0, le=1.0)
    capturedAt: str = Field(  # noqa: N815
        default_factory=lambda: datetime.now(UTC).isoformat().replace("+00:00", "Z")
    )
    source: str | None = Field(default=None, max_length=64)
    ocr: str | None = None
    colorHint: str | None = None  # noqa: N815
