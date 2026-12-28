# Libro-Bot — Vision Service (FastAPI)

Edge computer vision service for **Libro-Bot 3.0**. It only *sees*: it owns camera capture, barcode decoding, MJPEG streaming, and buffered delivery of scan events to the Spring Boot Core Platform (`core-platform/`). It never talks to MySQL or implements audit classification rules.

## Stack
- Python 3.11+ (tested target: Python 3.12), FastAPI, Pydantic v2, `pydantic-settings`
- OpenCV (`VideoCapture` behind `FrameSource`) + PyZbar
- Bounded durable SQLite write-ahead buffer (`pending_scan_events`) with strict FIFO replay
- `httpx` publisher with timeouts, exponential backoff, and optional `X-Agent-Key` header
- `pytest` + `ruff`

## Endpoints
| Method | Path | Purpose |
| :--- | :--- | :--- |
| `GET` | `/health` | Liveness, camera status (`UP`, `DEGRADED`, `CAMERA_DISCONNECTED`), active session, and publisher buffer metrics |
| `GET` | `/video_feed` | MJPEG stream (`multipart/x-mixed-replace; boundary=frame`) with bounding boxes |
| `POST` | `/camera/control` | `{ "action": "START" \| "PAUSE" \| "STOP", "index"?, "width"?, "height"? }` |
| `POST` | `/v1/decode` | Multipart image upload → decoded barcode array (`ocr` / `colorHint` are `null` until Phase 5) |
| `GET` / `POST` | `/session` | Read, set, or clear the active audit `sessionId` |

## Run natively on Windows (recommended for USB webcam)
```powershell
cd d:\projects\final_lib\vision-service
python -m venv .venv
.\.venv\Scripts\Activate.ps1
pip install -r requirements.txt
uvicorn app.main:app --host 127.0.0.1 --port 8000
```

> **Linux / Docker:** USB webcams can be passed into the container with `--device /dev/video0:/dev/video0`. On Windows Docker Desktop, run the vision service natively so it can access DirectShow webcams.

## Environment Variables
| Variable | Default | Description |
| :--- | :--- | :--- |
| `VISION_HOST` | `127.0.0.1` | Bind host |
| `VISION_SERVICE_PORT` | `8000` | HTTP port |
| `CORE_URL` | `http://localhost:8080` | Spring Boot Core base URL |
| `AGENT_API_KEY` | *(empty)* | Optional `X-Agent-Key` header (used in Phase 7) |
| `CAMERA_INDEX` | `0` | OpenCV camera index |
| `CAMERA_WIDTH` / `CAMERA_HEIGHT` | `640` / `480` | Capture resolution |
| `CAMERA_SOURCE_ID` | `camera-0` | Source identifier attached to scan events |
| `DEBOUNCE_SECONDS` | `3.0` | Cooldown window suppressing repeat reads of the same barcode |
| `BUFFER_DB_PATH` | `data/scan_events_buffer.db` | Local SQLite buffer path |
| `BUFFER_MAX_EVENTS` | `10000` | Max queued events before oldest are evicted |
| `VISION_CORS_ORIGINS` | `http://localhost:3000,http://127.0.0.1:3000` | Allowed frontend origins |

## Tests & Lint
```powershell
pytest
ruff check app tests
```
