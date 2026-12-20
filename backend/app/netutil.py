"""Tiện ích mạng: lấy IP thật của người dùng."""
import os

from fastapi import Request


def client_ip(request: Request, default: str = "unknown") -> str:
    """IP người dùng. Trên Vercel (có biến VERCEL) máy chủ đứng sau proxy nên lấy từ X-Forwarded-For
    (Vercel tự ghi đè header này, người dùng không giả được). Chạy local thì dùng IP kết nối trực tiếp,
    không tin header để tránh bị giả mạo."""
    if os.environ.get("VERCEL"):
        first = request.headers.get("x-forwarded-for", "").split(",")[0].strip()
        if first:
            return first
    return request.client.host if request.client else default
