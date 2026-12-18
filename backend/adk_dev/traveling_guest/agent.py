"""ADK Web UI agent bound to demo GUEST account (demo@gmail.com)."""
import sys
from pathlib import Path

_ADK_DEV_DIR = Path(__file__).resolve().parent.parent
if str(_ADK_DEV_DIR) not in sys.path:
    sys.path.insert(0, str(_ADK_DEV_DIR))

from _factory import build_dev_agent  # noqa: E402

root_agent = build_dev_agent("traveling_guest", "demo@gmail.com")
