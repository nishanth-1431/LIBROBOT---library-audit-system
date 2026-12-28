"""Environment-driven configuration for the Libro-Bot vision service."""

from __future__ import annotations

from pydantic import Field
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    """Runtime settings loaded from environment variables (or optional .env)."""

    model_config = SettingsConfigDict(
        env_file=".env",
        env_file_encoding="utf-8",
        extra="ignore",
        case_sensitive=False,
    )

    # Server
    vision_host: str = "127.0.0.1"
    vision_service_port: int = Field(default=8000, ge=1, le=65535)
    vision_cors_origins: str = "http://localhost:3000,http://127.0.0.1:3000"

    # Core platform publisher
    core_url: str = "http://localhost:8080"
    agent_api_key: str | None = None
    publisher_timeout_seconds: float = Field(default=3.0, gt=0.0)
    publisher_max_retries: int = Field(default=3, ge=0, le=10)
    publisher_backoff_base_seconds: float = Field(default=0.5, gt=0.0)
    publisher_backoff_max_seconds: float = Field(default=15.0, gt=0.0)
    publisher_poll_interval_seconds: float = Field(default=0.5, gt=0.0)
    publisher_batch_size: int = Field(default=20, ge=1, le=500)

    # Camera defaults
    camera_index: int = Field(default=0, ge=0)
    camera_width: int = Field(default=640, ge=160, le=3840)
    camera_height: int = Field(default=480, ge=120, le=2160)
    camera_source_id: str = "camera-0"
    camera_read_interval_seconds: float = Field(default=0.01, ge=0.0)
    camera_reconnect_base_seconds: float = Field(default=0.5, gt=0.0)
    camera_reconnect_max_seconds: float = Field(default=2.0, gt=0.0)

    # Decode & debounce
    decode_interval_seconds: float = Field(default=0.05, ge=0.0)
    debounce_seconds: float = Field(default=3.0, ge=0.0)
    decode_max_upload_bytes: int = Field(default=10 * 1024 * 1024, ge=1024)

    # Durable local SQLite event buffer
    buffer_db_path: str = "data/scan_events_buffer.db"
    buffer_max_events: int = Field(default=10_000, ge=1)

    @property
    def cors_origins_list(self) -> list[str]:
        """Parse comma-separated CORS origins into a clean list."""
        return [origin.strip() for origin in self.vision_cors_origins.split(",") if origin.strip()]
