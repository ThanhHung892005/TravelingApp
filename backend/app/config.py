"""Cấu hình đọc từ biến môi trường (hoặc file .env)."""
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    # Cụm PostgreSQL dev chạy ở cổng 5433 (xem README.md)
    database_url: str = "postgresql+psycopg2://travel@localhost:5433/traveling"
    jwt_secret: str = "dev-secret-doi-khi-trien-khai-32byte+"
    jwt_days: int = 7
    # true: trả mã OTP trong response để app hiện Toast (chưa có SMTP). Triển khai thật thì đặt false.
    otp_dev_echo: bool = True
    otp_minutes: int = 5
    otp_max_tries: int = 5
    # Web client ID của Google; để trống thì /auth/google tin email app gửi (chỉ dùng khi dev)
    google_client_id: str = ""
    # Cấu hình Google ADK / Gemini (chỉ lưu trong backend/.env, không đưa vào APK)
    gemini_api_key: str = ""
    gemini_model: str = "gemini-3.5-flash-lite"
    gemini_embedding_model: str = "gemini-embedding-001"

    model_config = SettingsConfigDict(env_file=".env")


settings = Settings()
