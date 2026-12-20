"""Gửi email OTP qua SMTP (mặc định Gmail, dùng smtplib có sẵn của Python, không thêm thư viện)."""
import smtplib
import ssl
from email.message import EmailMessage

from .config import settings


class MailError(Exception):
    """Gửi mail thất bại (sai mật khẩu ứng dụng, mất mạng, hết thời gian chờ...)."""


def is_configured() -> bool:
    return bool(settings.smtp_user and settings.smtp_password)


_PURPOSE_TEXT = {"REGISTER": "đăng ký tài khoản", "RESET": "đặt lại mật khẩu"}


def build_message(to: str, code: str, purpose: str) -> EmailMessage:
    what = _PURPOSE_TEXT.get(purpose, "xác minh")
    msg = EmailMessage()
    msg["Subject"] = f"Mã xác minh Traveling: {code}"
    msg["From"] = f"Traveling <{settings.smtp_from or settings.smtp_user}>"
    msg["To"] = to
    msg.set_content(
        f"Mã xác minh để {what} của bạn là: {code}\n\n"
        f"Mã có hiệu lực trong {settings.otp_minutes} phút. "
        "Không chia sẻ mã này cho bất kỳ ai.\n"
        "Nếu bạn không yêu cầu, hãy bỏ qua email này.")
    return msg


def send_otp_email(to: str, code: str, purpose: str) -> None:
    """Gửi mã OTP; ném MailError nếu không gửi được."""
    msg = build_message(to, code, purpose)
    try:
        if settings.smtp_port == 465:
            with smtplib.SMTP_SSL(settings.smtp_host, 465, timeout=settings.smtp_timeout_seconds,
                                  context=ssl.create_default_context()) as s:
                s.login(settings.smtp_user, settings.smtp_password)
                s.send_message(msg)
        else:
            with smtplib.SMTP(settings.smtp_host, settings.smtp_port, timeout=settings.smtp_timeout_seconds) as s:
                s.starttls(context=ssl.create_default_context())
                s.login(settings.smtp_user, settings.smtp_password)
                s.send_message(msg)
    except (smtplib.SMTPException, OSError) as e:
        raise MailError(type(e).__name__) from e
