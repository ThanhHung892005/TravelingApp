import os

test_db_host = os.getenv("TEST_DATABASE_HOST", "localhost")
test_db_port = os.getenv("TEST_DATABASE_PORT", "5433")
os.environ["DATABASE_URL"] = f"postgresql+psycopg2://travel@{test_db_host}:{test_db_port}/traveling_test"
os.environ["OTP_DEV_ECHO"] = "true"        # test cần đọc mã OTP
os.environ["REDIS_URL"] = ""               # mặc định pytest chạy chế độ fallback không cần Redis server

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import text

from datetime import date

from app import cache
from app import models as m
from app import rules
from app.agent import ratelimit
from app.agent.embeddings import MockEmbedder, set_embedder_override
from app.db import Base, SessionLocal, engine
from app.main import app, init_db

# Ensure pytest never calls live Gemini Embedding API during fresh_db() / init_db()
set_embedder_override(MockEmbedder())


@pytest.fixture(autouse=True)
def fresh_db():
    """Mỗi test bắt đầu với CSDL mẫu mới."""
    cache.set_client_override(None)
    cache.reset_local_state()
    Base.metadata.drop_all(engine)
    init_db()
    ratelimit.reset()
    yield
    cache.set_client_override(None)
    cache.reset_local_state()


@pytest.fixture()
def client():
    return TestClient(app)


def paid(body, **extra):
    """Điền phần thanh toán bắt buộc vào yêu cầu đặt phòng."""
    with SessionLocal() as db:
        l = db.get(m.Listing, body["listingId"])
        n = (date.fromisoformat(body["checkOut"]) - date.fromisoformat(body["checkIn"])).days
        return {"paymentMethod": "qr-demo", "expectedTotal": rules.total(l.price, max(n, 0)) if l else 0,
                "policyVersion": l.policy_version if l else "", "policyReviewed": True, **body, **extra}


def login(client, email, password="1234"):
    r = client.post("/api/v1/auth/login", json={"email": email, "password": password})
    assert r.status_code == 200, r.text
    return {"Authorization": "Bearer " + r.json()["token"]}


@pytest.fixture()
def demo(client):
    return login(client, "demo@gmail.com")


@pytest.fixture()
def john(client):
    return login(client, "john@gmail.com")


@pytest.fixture()
def admin(client):
    return login(client, "admin@gmail.com", "admin123")


@pytest.fixture()
def eli(client):
    return login(client, "elizabeth@gmail.com")
