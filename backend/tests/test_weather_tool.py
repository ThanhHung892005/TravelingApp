"""Kiểm thử tool get_weather_forecast (Open-Meteo + Redis cache + fail-safe + giới hạn 16 ngày)."""
from __future__ import annotations

from datetime import timedelta

from app import cache
from app import models as m
from app import rules
from app.agent import weather
from app.agent.guardrails import GuardrailGate
from app.agent.tools import tool_get_weather_forecast
from app.db import SessionLocal
from tests.test_redis_cache import FakeRedis


def _sample_open_meteo(start, end):
    days = []
    cur = start
    while cur <= end:
        days.append(cur.isoformat())
        cur += timedelta(days=1)
    return {
        "daily": {
            "time": days,
            "weathercode": [1] * len(days),
            "temperature_2m_min": [14.5] * len(days),
            "temperature_2m_max": [23.2] * len(days),
            "precipitation_probability_max": [25] * len(days),
        }
    }


def test_weather_forecast_by_vietnam_city_and_redis_cache():
    fake_redis = FakeRedis()
    cache.set_client_override(fake_redis)
    calls = {"n": 0}

    def fake_fetcher(lat, lon, start, end):
        calls["n"] += 1
        return _sample_open_meteo(start, end)

    weather.set_weather_fetcher_override(fake_fetcher)
    try:
        sd = (rules.today() + timedelta(days=1)).isoformat()
        ed = (rules.today() + timedelta(days=2)).isoformat()
        with SessionLocal() as db:
            r1 = tool_get_weather_forecast(db, location="da lat", start_date=sd, end_date=ed, locale="vi")
            r2 = tool_get_weather_forecast(db, location="Đà Lạt", start_date=sd, end_date=ed, locale="vi")

        assert r1["available"] is True and r1["cached"] is False
        assert r1["location"] == "Đà Lạt"
        assert len(r1["days"]) == 2
        assert r1["days"][0]["summary"] == "Ít mây, nắng nhẹ"
        assert r1["days"][0]["tempMinC"] == 14.5 and r1["days"][0]["rainChancePercent"] == 25

        # Lần 2 trúng Redis cache -> không gọi lại Open-Meteo
        assert r2["available"] is True and r2["cached"] is True
        assert calls["n"] == 1
    finally:
        weather.set_weather_fetcher_override(None)


def test_weather_forecast_by_listing_id_and_guardrail_allowed():
    assert GuardrailGate.check_tool_call(
        tool_name="get_weather_forecast", role="GUEST", locked=False, iterations_used=0
    ).allowed is True

    weather.set_weather_fetcher_override(lambda lat, lon, start, end: _sample_open_meteo(start, end))
    try:
        with SessionLocal() as db:
            domestic = next(l for l in db.query(m.Listing).all() if rules.is_vietnam(l.location))
            res = tool_get_weather_forecast(db, listing_id=domestic.id, locale="en")
        assert res["available"] is True
        assert len(res["days"]) == 3
        assert res["days"][0]["summary"] == "Partly cloudy"
    finally:
        weather.set_weather_fetcher_override(None)


def test_weather_forecast_out_of_range_unknown_location_and_failsafe():
    far_start = (rules.today() + timedelta(days=30)).isoformat()
    far_end = (rules.today() + timedelta(days=32)).isoformat()

    weather.set_weather_fetcher_override(lambda lat, lon, start, end: None)
    try:
        with SessionLocal() as db:
            # Quá 16 ngày -> không bịa
            r_far = tool_get_weather_forecast(db, location="Đà Nẵng", start_date=far_start, end_date=far_end)
            assert r_far["available"] is False and r_far["reasonCode"] == "OUT_OF_FORECAST_RANGE"

            # Địa điểm lạ -> LOCATION_NOT_FOUND
            r_loc = tool_get_weather_forecast(db, location="Sao Hỏa")
            assert r_loc["available"] is False and r_loc["reasonCode"] == "LOCATION_NOT_FOUND"

            # Open-Meteo lỗi -> UNAVAILABLE (fail-safe)
            r_err = tool_get_weather_forecast(db, location="Phú Quốc")
            assert r_err["available"] is False and r_err["reasonCode"] == "UNAVAILABLE"
    finally:
        weather.set_weather_fetcher_override(None)
