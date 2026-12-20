"""Cấu hình đọc từ biến môi trường (hoặc file .env)."""
import secrets
from pathlib import Path

from pydantic import AwareDatetime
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
    # Gửi OTP qua email thật (Gmail: dùng "Mật khẩu ứng dụng" 16 ký tự, KHÔNG dùng mật khẩu đăng nhập). Để trống = chỉ in mã ra log
    smtp_host: str = "smtp.gmail.com"
    smtp_port: int = 465
    smtp_user: str = ""
    smtp_password: str = ""
    smtp_from: str = ""
    smtp_timeout_seconds: float = 10.0
    # Web client ID của Google (công khai, trùng strings.xml của app); token phải cấp cho đúng ID này
    google_client_id: str = "774056046558-k53ruo728pgahltti8gg2hnm83q2kp43.apps.googleusercontent.com"
    # Cấu hình Google ADK / Gemini (chỉ lưu trong backend/.env, không đưa vào APK)
    gemini_api_key: str = ""
    gemini_fallback_api_keys: str = ""   # danh sách key dự phòng, cách nhau bởi dấu phẩy
    gemini_model: str = "gemini-3.5-flash-lite"
    gemini_fallback_models: str = "gemini-flash-lite-latest,gemini-3-flash-preview,gemini-3.1-flash-lite"
    gemini_embedding_model: str = "gemini-embedding-001"
    gemini_quota_cooldown_seconds: int = 90
    gemini_auth_cooldown_seconds: int = 900
    gemini_max_attempts_per_turn: int = 6
    # Trợ lý AI: giới hạn lượt gọi mỗi người và thời gian chờ Gemini (app nên đặt thời gian chờ đọc lớn hơn số này)
    agent_per_minute: int = 8
    agent_per_hour: int = 60
    agent_timeout_seconds: float = 25.0
    # Redis (tái sử dụng cho cache, rate-limit, thu hồi JWT, chặn chạy lặp; để trống = chế độ fallback)
    redis_url: str = ""
    login_max_attempts: int = 10
    login_window_seconds: int = 900
    vnpay_tmn_code: str = ""
    vnpay_hash_secret: str = ""
    vnpay_public_base_url: str = ""
    vnpay_server_ip: str = "127.0.0.1"
    demo_expires_at: AwareDatetime | None = None

    model_config = SettingsConfigDict(env_file=".env")

    def all_gemini_api_keys(self) -> list[str]:
        """Trả về danh sách [key chính, *key dự phòng] đã bỏ rỗng và bỏ trùng."""
        raw = [self.gemini_api_key, *(self.gemini_fallback_api_keys or "").split(",")]
        out: list[str] = []
        for k in raw:
            cleaned = (k or "").strip()
            if cleaned and cleaned not in out:
                out.append(cleaned)
        return out


def _local_secret() -> str:
    """Khoá ký JWT riêng của máy này (không đưa lên git)."""
    f = Path(__file__).resolve().parent.parent / ".jwt_secret"
    if not f.exists():
        f.touch(mode=0o600)
        f.write_text(secrets.token_hex(32))
    return f.read_text().strip()


settings = Settings()
if not settings.jwt_secret:
    if settings.demo_expires_at is not None:
        raise RuntimeError("JWT_SECRET is required for the hosted demo")
    settings.jwt_secret = _local_secret()
