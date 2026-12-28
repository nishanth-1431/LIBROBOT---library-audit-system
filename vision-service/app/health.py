"""Health evaluation logic for the Libro-Bot vision service."""

from __future__ import annotations

from app.models import CameraState, HealthResponse, HealthStatus, PublisherStats


def evaluate_health(
    *,
    camera_state: CameraState,
    camera_connected: bool,
    active_session_id: str | None,
    publisher_stats: PublisherStats,
) -> HealthResponse:
    """Compute overall service health status from camera and publisher state."""
    if camera_state == CameraState.PLAYING and not camera_connected:
        status = HealthStatus.CAMERA_DISCONNECTED
    elif publisher_stats.bufferedEvents > 0:
        status = HealthStatus.DEGRADED
    else:
        status = HealthStatus.UP

    return HealthResponse(
        status=status,
        cameraState=camera_state,
        cameraConnected=camera_connected,
        activeSessionId=active_session_id,
        publisher=publisher_stats,
    )
