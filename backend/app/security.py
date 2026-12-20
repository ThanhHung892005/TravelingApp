"""Băm mật khẩu (PBKDF2-SHA256 có muối), JWT, băm OTP."""
import hashlib
import hmac
import os
from datetime import datetime, timedelta, timezone

import jwt

from .config import settings

ITER = 200_000


def hash_password(password: str) -> str:
    salt = os.urandom(16)
    h = hashlib.pbkdf2_hmac("sha256", password.encode(), salt, ITER)
    return f"pbkdf2${ITER}${salt.hex()}${h.hex()}"


def verify_password(password: str, stored: str) -> bool:
    try:
        _, it, salt, h = stored.split("$")
        calc = hashlib.pbkdf2_hmac("sha256", password.encode(), bytes.fromhex(salt), int(it))
        return hmac.compare_digest(calc.hex(), h)
    except ValueError:
        return False


def hash_otp(email: str, code: str) -> str:
    return hashlib.sha256(f"{settings.jwt_secret}|{email}|{code}".encode()).hexdigest()


def make_token(user_id: int) -> str:
    now_dt = datetime.now(timezone.utc)
    exp = now_dt + timedelta(days=settings.jwt_days)
    iat_ms = int(now_dt.timestamp() * 1000)
    return jwt.encode({"sub": str(user_id), "iat": int(now_dt.timestamp()), "iat_ms": iat_ms, "exp": exp},
                      settings.jwt_secret, algorithm="HS256")


def read_token_info(token: str) -> tuple[int, int] | None:
    """Trả về (user_id, iat_ms) nếu JWT hợp lệ."""
    try:
        payload = jwt.decode(token, settings.jwt_secret, algorithms=["HS256"])
        uid = int(payload["sub"])
        iat_ms = int(payload.get("iat_ms") or int(payload.get("iat", 0)) * 1000)
        return uid, iat_ms
    except (jwt.PyJWTError, KeyError, ValueError, TypeError):
        return None


def read_token(token: str) -> int | None:
    info = read_token_info(token)
    return info[0] if info is not None else None
