"""Hồ sơ sở thích người dùng (Preference Memory) rút trích từ mục Yêu thích (`favorites`).

- Chỉ kích hoạt khi người dùng đã lưu từ 2 chỗ ở trở lên (tránh gán nhãn gu quá sớm).
- Các chỗ mới thả tim gần đây có trọng số cao hơn.
- Lưu cache JSON trên Redis (`pref:user:{user_id}`, TTL 1 giờ) và tự xoá khi người dùng thả/bỏ tim.
"""
from __future__ import annotations

from collections import Counter

from sqlalchemy import select
from sqlalchemy.orm import Session

from .. import cache
from .. import models as m
from .. import rules, services
from ..db import SessionLocal

MIN_FAVORITES_FOR_PROFILE = 2
PREF_CACHE_TTL_SECONDS = 3600       # 1 giờ
EMPTY_CACHE_TTL_SECONDS = 300       # 5 phút khi chưa đủ 2 chỗ yêu thích


def _pref_key(user_id: int) -> str:
    return f"pref:user:{user_id}"


def invalidate_user_preferences(user_id: int) -> None:
    """Xoá cache hồ sơ sở thích ngay khi người dùng thả hoặc bỏ tim."""
    cache.cache_delete(_pref_key(user_id))


def _top_keys(weights: dict[str, float], limit: int) -> list[str]:
    ranked = sorted(weights.items(), key=lambda kv: (-kv[1], kv[0]))
    return [k for k, _ in ranked[:limit]]


def compute_user_preferences(db: Session, user_id: int) -> dict | None:
    """Tổng hợp Preference Facts từ bảng favorites + listings (chỉ chỗ ở Việt Nam đang hoạt động)."""
    q = (
        select(m.Listing)
        .join(m.Favorite, m.Favorite.listing_id == m.Listing.id)
        .where(
            m.Favorite.user_id == user_id,
            m.Listing.hidden.is_(False),
            services.host_active(),
            services.domestic_listing(),
        )
        .order_by(m.Favorite.created_at.desc(), m.Listing.id.desc())
    )
    rows = list(db.scalars(q).all())
    if len(rows) < MIN_FAVORITES_FOR_PROFILE:
        return None

    cat_w: dict[str, float] = Counter()
    type_w: dict[str, float] = Counter()
    loc_w: dict[str, float] = Counter()
    amen_w: dict[str, float] = Counter()
    prices: list[int] = []
    fav_ids: list[int] = []

    for idx, l in enumerate(rows):
        # Chỗ ở mới lưu gần đây có trọng số cao hơn (recency boost)
        w = 1.0 + (0.5 / (idx + 1))
        fav_ids.append(l.id)
        prices.append(int(l.price))
        if l.category:
            cat_w[l.category] += w
        if l.type:
            type_w[l.type] += w
        loc = rules.locality_name(l.location)
        if loc:
            loc_w[loc] += w
        for raw_a in (l.amenities or "").split(","):
            a = raw_a.strip()
            if a:
                amen_w[a] += w

    return {
        "favoriteCount": len(rows),
        "favoritedIds": fav_ids[:20],
        "topCategories": _top_keys(cat_w, 2),
        "topTypes": _top_keys(type_w, 2),
        "topLocations": _top_keys(loc_w, 3),
        "topAmenities": _top_keys(amen_w, 4),
        "priceMinVnd": rules.to_vnd(min(prices)),
        "priceMaxVnd": rules.to_vnd(max(prices)),
    }


def get_user_preferences(db: Session | None, user_id: int) -> dict | None:
    """Đọc hồ sơ sở thích (ưu tiên Redis cache, miss thì tính từ DB rồi lưu cache)."""
    if user_id <= 0:
        return None
    key = _pref_key(user_id)
    cached = cache.cache_get_json(key)
    if isinstance(cached, dict):
        return None if cached.get("empty") else cached

    if db is not None:
        profile = compute_user_preferences(db, user_id)
    else:
        with SessionLocal() as short_db:
            profile = compute_user_preferences(short_db, user_id)

    if profile is None:
        cache.cache_set_json(key, {"empty": True}, EMPTY_CACHE_TTL_SECONDS)
        return None
    cache.cache_set_json(key, profile, PREF_CACHE_TTL_SECONDS)
    return profile


def format_preferences_prompt(profile: dict | None, locale: str = "vi") -> str:
    """Chuyển Preference Facts thành đoạn chỉ dẫn ngắn gọn (soft prior, chống lặp chỗ cũ)."""
    if not profile or profile.get("empty"):
        return ""
    cats = profile.get("topCategories") or []
    types = profile.get("topTypes") or []
    locs = profile.get("topLocations") or []
    amens = profile.get("topAmenities") or []
    fav_ids = profile.get("favoritedIds") or []
    p_min = profile.get("priceMinVnd", 0)
    p_max = profile.get("priceMaxVnd", 0)

    if locale != "en":
        cats_txt = ", ".join(rules.CATEGORY_VI.get(c, c) for c in cats)
        types_txt = ", ".join(rules.TYPE_VI.get(t, t) for t in types)
        amens_txt = ", ".join(rules.AMENITY_VI.get(a, a) for a in amens)
    else:
        cats_txt = ", ".join(cats)
        types_txt = ", ".join(types)
        amens_txt = ", ".join(amens)
    locs_txt = ", ".join(locs)

    return (
        "\n- USER PREFERENCE MEMORY (inferred from user's saved Favorites — SOFT PRIOR ONLY):\n"
        f"  * Liked styles: {cats_txt or 'varied'} ({types_txt or 'varied'}); frequent areas: {locs_txt or 'varied'}; "
        f"typical budget: {p_min:,} - {p_max:,} ₫/night; common amenities: {amens_txt or 'varied'}.\n"
        f"  * Already favorited listing IDs: {fav_ids}.\n"
        "  * RULES FOR USING MEMORY:\n"
        "    1) CURRENT INTENT ALWAYS WINS: If the user explicitly asks for a specific location, category, or budget that differs from memory, IGNORE memory and follow their exact request.\n"
        "    2) DISCOVER NEW PLACES (NO REPETITION): For open-ended recommendations (e.g. 'gợi ý chỗ đi chơi'), pass `exclude_ids` with the already-favorited IDs to `search_listings` so you suggest NEW stays matching their taste (~2 matching + 1 fresh alternative) instead of repeating places they already saved.\n"
        "    3) Only recommend or check the already-favorited IDs if the user explicitly asks about their saved/favorited stays."
    )
