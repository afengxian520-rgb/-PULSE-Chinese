#!/usr/bin/env python3
"""Load the compressed Snapdragon 7 Gen 3 patch from checked-in payload parts."""
import base64
import zlib
from pathlib import Path

payload_dir = Path(__file__).resolve().parent / "snapdragon_payload"
parts = sorted(payload_dir.glob("part*.b64"))
if len(parts) != 5:
    raise SystemExit(f"Expected 5 Snapdragon payload parts, found {len(parts)}")
payload = "".join(part.read_text(encoding="ascii").strip() for part in parts)
try:
    source = zlib.decompress(base64.b64decode(payload, validate=True))
except Exception as exc:
    raise SystemExit(f"Snapdragon patch payload is invalid: {exc}") from exc
exec(compile(source, __file__, "exec"), globals())
