"""Điểm vào cho Vercel: Vercel tìm biến `app` ở file này (main.py dùng import tương đối nên không gọi trực tiếp)."""
from app.main import app  # noqa: F401
