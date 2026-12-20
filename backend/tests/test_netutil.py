from types import SimpleNamespace

from app import netutil


def fake(headers, host="10.0.0.1"):
    return SimpleNamespace(headers=headers, client=SimpleNamespace(host=host))


def test_local_ignores_forwarded_header(monkeypatch):
    monkeypatch.delenv("VERCEL", raising=False)
    assert netutil.client_ip(fake({"x-forwarded-for": "1.2.3.4"})) == "10.0.0.1"


def test_vercel_uses_first_forwarded_ip(monkeypatch):
    monkeypatch.setenv("VERCEL", "1")
    assert netutil.client_ip(fake({"x-forwarded-for": "1.2.3.4, 9.9.9.9"})) == "1.2.3.4"


def test_vercel_without_header_falls_back(monkeypatch):
    monkeypatch.setenv("VERCEL", "1")
    assert netutil.client_ip(fake({})) == "10.0.0.1"
