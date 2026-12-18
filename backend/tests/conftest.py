import os

os.environ["DATABASE_URL"] = "postgresql+psycopg2://travel@localhost:5433/traveling_test"

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import text

from app.agent.embeddings import MockEmbedder, set_embedder_override
from app.db import Base, SessionLocal, engine
from app.main import app, init_db

# Ensure pytest never calls live Gemini Embedding API during fresh_db() / init_db()
set_embedder_override(MockEmbedder())


@pytest.fixture(autouse=True)
def fresh_db():
    """Mỗi test bắt đầu với CSDL mẫu mới."""
    Base.metadata.drop_all(engine)
    init_db()
    yield


@pytest.fixture()
def client():
    return TestClient(app)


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
