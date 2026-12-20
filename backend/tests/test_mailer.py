"""Gửi OTP qua SMTP: dùng SMTP giả, không gửi mail thật."""
import smtplib

from app import mailer
from app.config import settings


class FakeSMTP:
    sent = []
    fail = False

    def __init__(self, *a, **k): pass
    def __enter__(self): return self
    def __exit__(self, *a): return False
    def login(self, u, p): pass
    def starttls(self, **k): pass

    def send_message(self, msg):
        if FakeSMTP.fail:
            raise smtplib.SMTPAuthenticationError(535, b"bad")
        FakeSMTP.sent.append(msg)


def _on(monkeypatch):
    monkeypatch.setattr(settings, "smtp_user", "app@gmail.com")
    monkeypatch.setattr(settings, "smtp_password", "x" * 16)
    monkeypatch.setattr(mailer.smtplib, "SMTP_SSL", FakeSMTP)
    FakeSMTP.sent, FakeSMTP.fail = [], False


def test_chua_cau_hinh_thi_khong_gui(monkeypatch):
    monkeypatch.setattr(settings, "smtp_user", "")
    assert not mailer.is_configured()


def test_noi_dung_mail_co_ma(monkeypatch):
    _on(monkeypatch)
    msg = mailer.build_message("a@gmail.com", "123456", "RESET")
    assert "123456" in msg["Subject"] and "123456" in msg.get_content()
    assert "đặt lại mật khẩu" in msg.get_content()


def test_gui_otp_qua_route(client, monkeypatch):
    _on(monkeypatch)
    r = client.post("/api/v1/auth/otp/send", json={"email": "mailtest1@gmail.com", "purpose": "REGISTER"})
    assert r.status_code == 200
    assert len(FakeSMTP.sent) == 1 and FakeSMTP.sent[0]["To"] == "mailtest1@gmail.com"


def test_gui_loi_thi_502_va_khong_ton_luot(client, monkeypatch):
    _on(monkeypatch)
    FakeSMTP.fail = True
    body = {"email": "mailtest2@gmail.com", "purpose": "REGISTER"}
    assert client.post("/api/v1/auth/otp/send", json=body).status_code == 502
    FakeSMTP.fail = False                      # lỗi không lưu mã nên xin lại ngay được (không dính chờ 60s)
    assert client.post("/api/v1/auth/otp/send", json=body).status_code == 200
