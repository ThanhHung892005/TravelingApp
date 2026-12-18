"""Cấu hình đọc từ biến môi trường (hoặc file .env)."""
import secrets
from pathlib import Path

from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    # Cụm PostgreSQL dev chạy ở cổng 5433 (xem README.md)
    database_url: str = "postgresql+psycopg2://travel@localhost:5433/traveling"
    jwt_secret: str = ""            # để trống: tự sinh khoá ngẫu nhiên, lưu ở backend/.jwt_secret
    jwt_days: int = 7
    # true: trả mã OTP trong response (CHỈ khi test): ai gọi API cũng đổi được mật khẩu người khác.
    otp_dev_echo: bool = False
    otp_minutes: int = 5
    otp_max_tries: int = 5
    otp_resend_seconds: int = 60     # chờ tối thiểu giữa 2 lần xin mã
    otp_max_per_hour: int = 5
    # Web client ID của Google (công khai, trùng strings.xml của app); token phải cấp cho đúng ID này
    google_client_id: str = "774056046558-k53ruo728pgahltti8gg2hnm83q2kp43.apps.googleusercontent.com"
    # Cấu hình Google ADK / Gemini (chỉ lưu trong backend/.env, không đưa vào APK)
    gemini_api_key: str = ""
    gemini_model: str = "gemini-3.5-flash-lite"
    gemini_embedding_model: str = "gemini-embedding-001"
    # Trợ lý AI: giới hạn lượt gọi mỗi người và thời gian chờ Gemini (app nên đặt thời gian chờ đọc lớn hơn số này)
    agent_per_minute: int = 8
    agent_per_hour: int = 60
    agent_timeout_seconds: float = 25.0

    model_config = SettingsConfigDict(env_file=".env")


def _local_secret() -> str:
    """Khoá ký JWT riêng của máy này (không đưa lên git)."""
    f = Path(__file__).resolve().parent.parent / ".jwt_secret"
    if not f.exists():
        f.touch(mode=0o600)
        f.write_text(secrets.token_hex(32))
    return f.read_text().strip()


settings = Settings()
if not settings.jwt_secret:
    settings.jwt_secret = _local_secret()
