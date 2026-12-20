"""Dịch vụ dự báo thời tiết cho AI Travel Agent (Open-Meteo miễn phí + Redis cache 30 phút).

Thiết kế chỉ-đọc, fail-safe:
- Hỗ trợ tra theo tên điểm đến Việt Nam (có/không dấu) hoặc theo toạ độ `Listing.coordinates`.
- Giới hạn dự báo tối đa 16 ngày tới (tối đa 7 ngày/lần gọi để giữ context LLM gọn).
- Cache kết quả theo (lat, lon, start_date, end_date) trên Redis với TTL 30 phút.
"""
from __future__ import annotations

import logging
from datetime import date, timedelta
from typing import Callable

from .. import cache
from .. import rules

logger = logging.getLogger(__name__)

MAX_FORECAST_DAYS_AHEAD = 16
MAX_RANGE_DAYS = 7
WEATHER_TIMEOUT_SECONDS = 4.0
WEATHER_CACHE_TTL_SECONDS = 1800  # 30 phút

# Toạ độ (lat, lon, tên hiển thị) cho các điểm du lịch Việt Nam phổ biến
_VN_DESTINATIONS: tuple[tuple[tuple[str, ...], float, float, str], ...] = (
    (("da lat", "dalat", "lam dong"), 11.9404, 108.4583, "Đà Lạt"),
    (("da nang", "danang"), 16.0544, 108.2022, "Đà Nẵng"),
    (("phu quoc", "phuquoc", "kien giang"), 10.2899, 103.9840, "Phú Quốc"),
    (("nha trang", "nhatrang", "khanh hoa"), 12.2388, 109.1967, "Nha Trang"),
    (("sa pa", "sapa", "lao cai"), 22.3364, 103.8438, "Sa Pa"),
    (("ha long", "halong", "quang ninh"), 20.9599, 107.0425, "Hạ Long"),
    (("hoi an", "hoian", "quang nam"), 15.8801, 108.3380, "Hội An"),
    (("hue", "thua thien hue"), 16.4637, 107.5909, "Huế"),
    (("vung tau", "vungtau", "ba ria"), 10.3460, 107.0843, "Vũng Tàu"),
    (("mui ne", "muine", "phan thiet", "binh thuan"), 10.9333, 108.2872, "Mũi Né"),
    (("quy nhon", "quynhon", "binh dinh"), 13.7830, 109.2197, "Quy Nhơn"),
    (("ninh binh", "trang an", "tam coc"), 20.2506, 105.9745, "Ninh Bình"),
    (("cat ba", "catba", "hai phong"), 20.7278, 107.0482, "Cát Bà"),
    (("moc chau", "mocchau", "son la"), 20.8481, 104.6400, "Mộc Châu"),
    (("ha giang", "hagiang", "dong van"), 22.8233, 104.9836, "Hà Giang"),
    (("can tho", "cantho"), 10.0452, 105.7469, "Cần Thơ"),
    (("con dao", "condao"), 8.6833, 106.6000, "Côn Đảo"),
    (("tam dao", "tamdao", "vinh phuc"), 21.4566, 105.6424, "Tam Đảo"),
    (("ha noi", "hanoi"), 21.0285, 105.8542, "Hà Nội"),
    (("ho chi minh", "sai gon", "saigon", "tphcm", "hcm"), 10.8231, 106.6297, "TP. Hồ Chí Minh"),
)

# Kiểu hàm fetcher để có thể mock trong pytest (không gọi mạng thật)
WeatherFetcher = Callable[[float, float, date, date], dict | None]
_fetcher_override: WeatherFetcher | None = None


def set_weather_fetcher_override(fetcher: WeatherFetcher | None) -> None:
    """Dùng cho pytest để tiêm mock Open-Meteo response."""
    global _fetcher_override
    _fetcher_override = fetcher


def parse_coordinates(raw: str | None) -> tuple[float, float] | None:
    """Đọc chuỗi 'lat,lon' từ cột Listing.coordinates."""
    if not raw or "," not in raw:
        return None
    parts = [p.strip() for p in raw.split(",", 1)]
    try:
        lat, lon = float(parts[0]), float(parts[1])
    except ValueError:
        return None
    if not (-90.0 <= lat <= 90.0 and -180.0 <= lon <= 180.0):
        return None
    return lat, lon


def resolve_vietnam_coords(location: str | None) -> tuple[float, float, str] | None:
    """Tra toạ độ (lat, lon, tên hiển thị) từ tên địa điểm Việt Nam (hỗ trợ không dấu)."""
    norm = " ".join(rules.strip_accents((location or "").strip()).lower().split())
    if not norm:
        return None
    for aliases, lat, lon, display in _VN_DESTINATIONS:
        for alias in aliases:
            if alias in norm:
                return lat, lon, display
    return None


def describe_wmo(code: int | None, locale: str = "vi") -> str:
    """Đổi mã thời tiết WMO (Open-Meteo) sang mô tả ngắn gọn."""
    c = -1 if code is None else int(code)
    en = locale == "en"
    if c == 0:
        return "Clear sky" if en else "Trời quang"
    if c in (1, 2):
        return "Partly cloudy" if en else "Ít mây, nắng nhẹ"
    if c == 3:
        return "Overcast" if en else "Nhiều mây"
    if c in (45, 48):
        return "Foggy" if en else "Có sương mù"
    if c in (51, 53, 55, 56, 57):
        return "Drizzle" if en else "Mưa phùn nhẹ"
    if c in (61, 63, 65, 66, 67):
        return "Rain" if en else "Có mưa"
    if c in (71, 73, 75, 77, 85, 86):
        return "Snow / Cold" if en else "Lạnh / có tuyết"
    if c in (80, 81, 82):
        return "Rain showers" if en else "Mưa rào"
    if c in (95, 96, 99):
        return "Thunderstorm" if en else "Có mưa dông"
    return "Variable weather" if en else "Thời tiết thay đổi"


def _fetch_open_meteo(lat: float, lon: float, start: date, end: date) -> dict | None:
    if _fetcher_override is not None:
        return _fetcher_override(lat, lon, start, end)
    try:
        import httpx

        resp = httpx.get(
            "https://api.open-meteo.com/v1/forecast",
            params={
                "latitude": f"{lat:.4f}",
                "longitude": f"{lon:.4f}",
                "daily": "weathercode,temperature_2m_max,temperature_2m_min,precipitation_probability_max",
                "timezone": "Asia/Ho_Chi_Minh",
                "start_date": start.isoformat(),
                "end_date": end.isoformat(),
            },
            timeout=WEATHER_TIMEOUT_SECONDS,
        )
        resp.raise_for_status()
        return resp.json()
    except Exception as exc:
        logger.warning("Open-Meteo fetch failed (%s): %s", type(exc).__name__, exc)
        return None


def fetch_forecast(
    *,
    lat: float,
    lon: float,
    display_location: str,
    start: date,
    end: date,
    locale: str = "vi",
) -> dict:
    """Lấy dự báo thời tiết (ưu tiên Redis cache 30 phút, miss thì gọi Open-Meteo)."""
    today = rules.today()
    max_date = today + timedelta(days=MAX_FORECAST_DAYS_AHEAD)
    if start > end:
        return {"available": False, "reasonCode": "INVALID_DATE_RANGE", "maxForecastDays": MAX_FORECAST_DAYS_AHEAD}
    if end < today or start > max_date:
        return {"available": False, "reasonCode": "OUT_OF_FORECAST_RANGE", "maxForecastDays": MAX_FORECAST_DAYS_AHEAD}

    # Chặn nhẹ biên ngày vào đúng phạm vi Open-Meteo hỗ trợ và tối đa 7 ngày
    eff_start = max(start, today)
    eff_end = min(end, max_date, eff_start + timedelta(days=MAX_RANGE_DAYS - 1))

    cache_key = f"weather:{lat:.2f}:{lon:.2f}:{eff_start.isoformat()}:{eff_end.isoformat()}:{locale}"
    cached = cache.cache_get_json(cache_key)
    if isinstance(cached, dict) and cached.get("available"):
        return {**cached, "location": display_location, "cached": True}

    raw = _fetch_open_meteo(lat, lon, eff_start, eff_end)
    if not isinstance(raw, dict):
        return {"available": False, "reasonCode": "UNAVAILABLE", "maxForecastDays": MAX_FORECAST_DAYS_AHEAD}

    daily = raw.get("daily") or {}
    times = daily.get("time") or []
    codes = daily.get("weathercode") or []
    t_min = daily.get("temperature_2m_min") or []
    t_max = daily.get("temperature_2m_max") or []
    rain = daily.get("precipitation_probability_max") or []

    days: list[dict] = []
    for i, day_str in enumerate(times):
        days.append({
            "date": day_str,
            "summary": describe_wmo(codes[i] if i < len(codes) else None, locale),
            "tempMinC": round(float(t_min[i]), 1) if i < len(t_min) and t_min[i] is not None else None,
            "tempMaxC": round(float(t_max[i]), 1) if i < len(t_max) and t_max[i] is not None else None,
            "rainChancePercent": int(rain[i]) if i < len(rain) and rain[i] is not None else None,
        })

    if not days:
        return {"available": False, "reasonCode": "UNAVAILABLE", "maxForecastDays": MAX_FORECAST_DAYS_AHEAD}

    result = {
        "available": True,
        "location": display_location,
        "timezone": "Asia/Ho_Chi_Minh",
        "source": "open-meteo",
        "cached": False,
        "days": days,
    }
    cache.cache_set_json(cache_key, result, WEATHER_CACHE_TTL_SECONDS)
    return result
