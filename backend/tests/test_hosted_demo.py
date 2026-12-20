from datetime import datetime, timedelta, timezone

from app.config import settings


def test_hosted_demo_stops_serving_after_expiration(client, monkeypatch):
    monkeypatch.setattr(settings, "demo_expires_at", datetime.now(timezone.utc) - timedelta(seconds=1))
    assert client.get("/health").status_code == 410
    assert client.get("/api/v1/listings").headers["Cache-Control"] == "no-store"


def test_hosted_demo_uses_prepared_accounts(client, monkeypatch):
    monkeypatch.setattr(settings, "demo_expires_at", datetime.now(timezone.utc) + timedelta(hours=1))
    assert client.get("/health").status_code == 200
    assert client.post("/api/v1/auth/otp/send", json={}).status_code == 403
    assert client.post("/api/v1/auth/login", json={"email": "demo@gmail.com", "password": "1234"}).status_code == 200
