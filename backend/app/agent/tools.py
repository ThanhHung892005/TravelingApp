"""5 Read-Only Travel Agent Tools delegating strictly to backend/app/services.py and rules.py."""
from contextlib import contextmanager
from datetime import date, timedelta
import re
from typing import Callable

from sqlalchemy import or_, select
from sqlalchemy.orm import Session

from .. import models as m
from .. import rules, services
from ..db import SessionLocal
from . import weather as weather_svc
from .embeddings import Embedder, get_embedder
from .guardrails import GuardrailGate
from .mapper import (
    MAX_BOOKING_RESULTS,
    MAX_LISTING_RESULTS,
    _split_amenities,
    effective_booking_status,
    map_booking_summary,
    map_listing_summary,
    map_policy_clause,
    map_review_snippet,
)
from .schemas import ActionCard, ActionCardType, UserRole

# Canonical amenity names stored in PostgreSQL seed.py -> normalized lookup map
CANONICAL_AMENITIES = (
    "Wifi",
    "Kitchen",
    "Pool",
    "Garden",
    "Washer",
    "Iron",
    "Hair dryer",
    "Gym",
    "Outdoor space",
    "Fireplace",
    "BBQ",
    "Kayak",
)

_AMENITY_ALIASES: dict[str, str] = {
    "wifi": "Wifi",
    "wi-fi": "Wifi",
    "wi fi": "Wifi",
    "internet": "Wifi",
    "kitchen": "Kitchen",
    "bep": "Kitchen",
    "nha bep": "Kitchen",
    "pool": "Pool",
    "swimming pool": "Pool",
    "ho boi": "Pool",
    "be boi": "Pool",
    "garden": "Garden",
    "vuon": "Garden",
    "san vuon": "Garden",
    "washer": "Washer",
    "washing machine": "Washer",
    "may giat": "Washer",
    "iron": "Iron",
    "ban la": "Iron",
    "ban ui": "Iron",
    "hair dryer": "Hair dryer",
    "may say toc": "Hair dryer",
    "gym": "Gym",
    "phong gym": "Gym",
    "outdoor space": "Outdoor space",
    "ngoai troi": "Outdoor space",
    "ban cong": "Outdoor space",
    "fireplace": "Fireplace",
    "lo suoi": "Fireplace",
    "bbq": "BBQ",
    "nuong": "BBQ",
    "tiec nuong": "BBQ",
    "kayak": "Kayak",
    "thuyen kayak": "Kayak",
}


def normalize_amenities(items: list[str] | None) -> list[str]:
    """Normalize VI/EN user amenity terms to canonical PostgreSQL listing amenity strings."""
    if not items:
        return []
    out: list[str] = []
    for raw in items[:10]:
        key = " ".join(rules.strip_accents(raw or "").strip().lower().split())
        if not key:
            continue
        mapped = _AMENITY_ALIASES.get(key, raw.strip())
        if mapped not in out:
            out.append(mapped)
    return out


_CATEGORY_MAP: dict[str, str] = {
    **{c.lower(): c for c in services.CATEGORIES},
    "bien": "Beach",
    "nui": "Mountain",
    "cam trai": "Camping",
}

_CATEGORY_MAP.update({"thanh pho": "City", "nong thon": "Rural"})

_TYPE_MAP: dict[str, str] = {t.lower(): t for t in services.TYPES}
_TYPE_MAP.update({"nguyen can": "Entire place", "phong rieng": "Private room", "phong tap the": "Dormitory"})


def _t(locale: str, vi: str, en: str) -> str:
    """Chọn chữ hiển thị trên thẻ hành động theo ngôn ngữ người dùng."""
    return en if locale == "en" else vi


def _safe_int(val, default: int = 0) -> int:
    if val is None or isinstance(val, bool):
        return default
    try:
        return int(val)
    except (TypeError, ValueError):
        return default


def _parse_iso_date(raw: str | None) -> date | None:
    if not raw or not isinstance(raw, str):
        return None
    try:
        return date.fromisoformat(raw.strip())
    except ValueError:
        return None


# ---------------- Tool 1: search_listings ----------------
def tool_search_listings(
    db: Session,
    *,
    action_cards: list[ActionCard],
    location: str = "",
    query: str = "",
    category: str = "",
    type_: str = "",
    guests: int = 0,
    check_in: str = "",
    check_out: str = "",
    amenities: list[str] | None = None,
    max_price: int = 0,
    sort: str = "rating_desc",
    limit: int = 5,
    children: int = 0,
    locale: str = "vi",
    exclude_ids: list[int] | None = None,
    nights: int = 0,
    max_total_budget: int = 0,
    max_price_per_person: int = 0,
    min_bedrooms: int = 0,
) -> dict:
    ci = _parse_iso_date(check_in) if check_in else None
    co = _parse_iso_date(check_out) if check_out else None
    date_requested = bool((check_in or "").strip() or (check_out or "").strip())
    valid_dates = bool(ci and co and ci < co)
    eff_nights = rules.nights(ci, co) if valid_dates else max(0, _safe_int(nights, 0))
    eff_guests = max(0, _safe_int(guests, 0))
    eff_children = max(0, _safe_int(children, 0))
    room_advice = rules.recommend_room_layout(eff_guests, eff_children) if eff_guests > 0 else None

    # Quy đổi tất cả trần ngân sách về USD nội bộ bằng rules.py (deterministic)
    ceilings: list[int] = []
    if _safe_int(max_price, 0) > 0:
        ceilings.append(_safe_int(max_price, 0))
    if _safe_int(max_total_budget, 0) > 0:
        usd_cap = rules.max_nightly_usd_for_total_budget(_safe_int(max_total_budget, 0), eff_nights or 1)
        if usd_cap <= 0:
            out_low: dict = {"totalMatched": 0, "listings": [], "budgetTooLow": True}
            if room_advice is not None:
                out_low["roomAdvice"] = room_advice
            return out_low
        ceilings.append(usd_cap)
    if _safe_int(max_price_per_person, 0) > 0:
        usd_cap = rules.max_nightly_usd_for_per_person(_safe_int(max_price_per_person, 0), eff_guests or 1)
        if usd_cap <= 0:
            out_low = {"totalMatched": 0, "listings": [], "budgetTooLow": True}
            if room_advice is not None:
                out_low["roomAdvice"] = room_advice
            return out_low
        ceilings.append(usd_cap)
    eff_max_price = min(ceilings) if ceilings else 0

    norm_amenities = normalize_amenities(amenities)
    cat_key = " ".join(rules.strip_accents((category or "").strip()).lower().split())
    cat = _CATEGORY_MAP.get(cat_key, "")
    type_key = " ".join(rules.strip_accents((type_ or "").strip()).lower().split())
    t = _TYPE_MAP.get(type_key, "")
    s = sort if sort in services.SORTS else "rating_desc"
    cap = max(1, min(_safe_int(limit, 5) or 5, MAX_LISTING_RESULTS))

    rows = services.search_listings(
        db,
        category=cat,
        location=(location or "").strip(),
        max_price=eff_max_price,
        type_=t,
        amenities=",".join(norm_amenities),
        guests=eff_guests,
        children=eff_children,
        check_in=ci if valid_dates else None,
        check_out=co if valid_dates else None,
        sort=s,
        query=(query or "").strip(),
        min_bedrooms=max(0, _safe_int(min_bedrooms, 0)),
    )
    if exclude_ids:
        excluded = {_safe_int(x, 0) for x in exclude_ids if _safe_int(x, 0) > 0}
        if excluded:
            rows = [l for l in rows if l.id not in excluded]
    total_matched = len(rows)
    selected = rows[:cap]
    dtos = [map_listing_summary(l) for l in selected]
    if eff_nights > 0 or eff_guests > 0:
        for l, dto in zip(selected, dtos):
            dto["estimatedCost"] = rules.trip_cost_breakdown_vnd(l.price, eff_nights or 1, eff_guests)
    for l, dto in zip(selected, dtos):
        action_cards.append(
            ActionCard(
                type=ActionCardType.OPEN_DETAIL,
                title=l.name,
                subtitle=f"{dto['location']} · {_t(locale, rules.CATEGORY_VI.get(l.category, l.category), l.category)} · ★ {dto['rating']:.1f}",
                priceOrBadge=f"{rules.money(l.price)}{_t(locale, '/đêm', '/night')}",
                image=l.image,
                listingId=l.id,
                checkInDate=ci.isoformat() if valid_dates else None,
                checkOutDate=co.isoformat() if valid_dates else None,
                guestCount=eff_guests,
                childCount=eff_children,
            )
        )
    out: dict = {"totalMatched": total_matched, "listings": dtos}
    if room_advice is not None:
        out["roomAdvice"] = room_advice
        if room_advice["needsMultipleUnits"] and total_matched == 0:
            out["multiUnitHint"] = True
    if date_requested and not valid_dates:
        out["dateFilterIgnored"] = True
    return out


# ---------------- Tool 2: check_availability_and_quote ----------------
def tool_check_availability_and_quote(
    db: Session,
    user: m.User,
    *,
    action_cards: list[ActionCard],
    listing_id: int,
    check_in: str,
    check_out: str,
    guests: int,
    children: int = 0,
    locale: str = "vi",
) -> dict:
    lid = _safe_int(listing_id, 0)
    guest_count = _safe_int(guests, 0)
    child_count = _safe_int(children, 0)
    if lid <= 0:
        return {"listingId": lid, "available": False, "reasonCode": "NOT_FOUND"}
    l = db.get(m.Listing, lid)
    if l is None or not rules.is_vietnam(l.location):
        return {"listingId": lid, "available": False, "reasonCode": "NOT_FOUND"}

    ci, co = _parse_iso_date(check_in), _parse_iso_date(check_out)
    today = rules.today()
    if ci is None or co is None or ci >= co:
        return {"listingId": l.id, "name": l.name, "available": False, "reasonCode": "INVALID_DATE_RANGE"}
    if ci < today:
        return {"listingId": l.id, "name": l.name, "available": False, "reasonCode": "PAST_DATE"}
    if not rules.is_valid_stay(ci, co, today):
        return {"listingId": l.id, "name": l.name, "available": False, "reasonCode": "INVALID_DATE_RANGE"}
    if not services.is_bookable(db, l):
        return {"listingId": l.id, "name": l.name, "available": False, "reasonCode": "HIDDEN_OR_HOST_LOCKED"}
    if l.host_id == user.id:
        return {"listingId": l.id, "name": l.name, "available": False, "reasonCode": "OWN_LISTING"}
    locality = rules.locality_name(l.location)
    if services.guest_capacity_error(l, guest_count, child_count):
        max_adults, max_children = l.max_adults or l.guests_max, l.child_limit
        action_cards.append(
            ActionCard(
                type=ActionCardType.OPEN_DETAIL,
                title=l.name,
                subtitle=_t(locale, f"{locality} · Tối đa {l.guests_max} khách ({max_adults} người lớn, {max_children} trẻ em)",
                            f"{locality} · Max {l.guests_max} guests ({max_adults} adults, {max_children} children)"),
                priceOrBadge=f"{rules.money(l.price)}{_t(locale, '/đêm', '/night')}",
                image=l.image,
                listingId=l.id,
            )
        )
        return {"listingId": l.id, "name": l.name, "available": False, "reasonCode": "EXCEEDS_CAPACITY"}
    # Đơn của chính mình trùng ngày phải báo trước "đã kín": nếu không, đơn của mình ở chính chỗ này bị báo nhầm là người khác đặt
    # Một người được đặt nhiều chỗ cùng ngày; chỉ đơn của mình ở CHÍNH chỗ này mới báo USER_OVERLAP
    user_overlap = services.overlaps_own_listing(db, user.id, l.id, ci, co)
    if not user_overlap:
        if services.has_booking(db, l.id, ci, co):
            return {"listingId": l.id, "name": l.name, "available": False, "reasonCode": "BOOKING_CONFLICT"}
        if services.is_blocked(db, l.id, ci, co):
            return {"listingId": l.id, "name": l.name, "available": False, "reasonCode": "BLOCKED_BY_HOST"}
        # Người khác đang giữ chỗ lúc thanh toán: đặt thật sẽ bị 409, nên báo giá không được nói "còn trống"
        if services.held_by_other(db, user.id, l.id, ci, co):
            return {"listingId": l.id, "name": l.name, "available": False, "reasonCode": "HELD_BY_OTHER"}
    if user_overlap:
        action_cards.append(
            ActionCard(
                type=ActionCardType.OPEN_BOOKINGS,
                title=_t(locale, "Đơn đặt trùng ngày của bạn", "You already have a booking on these dates"),
                subtitle=f"{ci.isoformat()} → {co.isoformat()}",
                priceOrBadge=_t(locale, "Xem đơn", "View bookings"),
                bookingId=0,
            )
        )
        return {"listingId": l.id, "name": l.name, "available": False, "reasonCode": "USER_OVERLAP"}

    n = rules.nights(ci, co)
    total = rules.total(l.price, n)
    action_cards.append(
        ActionCard(
            type=ActionCardType.OPEN_CONFIRM,
            title=l.name,
            subtitle=f"{locality} · {ci.isoformat()} → {co.isoformat()} · {guest_count} {_t(locale, 'khách', 'guests')}",
            priceOrBadge=rules.money(total),
            image=l.image,
            listingId=l.id,
            checkInDate=ci.isoformat(),
            checkOutDate=co.isoformat(),
            guestCount=guest_count,
            childCount=child_count,
        )
    )
    return {
        "listingId": l.id,
        "name": l.name,
        "available": True,
        "reasonCode": "AVAILABLE",
        "nights": n,
        "priceBreakdown": {
            "pricePerNight": l.price,
            "nights": n,
            "serviceFee": rules.fee(l.price * n),  # phí dịch vụ theo % (V2), không còn phí phụ cố định
            "totalPrice": total,
            "currency": "USD",
        },
        "policyVersion": l.policy_version or rules.POLICY_DEFAULT,
        "policyZone": l.policy_zone,
    }


# ---------------- Tool 3: get_my_bookings ----------------
def tool_get_my_bookings(
    db: Session,
    user: m.User,
    *,
    action_cards: list[ActionCard],
    status: str = "ALL",
    limit: int = 10,
) -> dict:
    """Strictly read-only booking lookup scoped to user.id (never runs mutating complete_past)."""
    cap = max(1, min(_safe_int(limit, 10) or 10, MAX_BOOKING_RESULTS))
    wanted = (status or "ALL").strip().upper()
    today = rules.today()

    q = (
        select(m.Booking, m.Listing.name, m.Listing.image)
        .join(m.Listing, m.Listing.id == m.Booking.listing_id)
        .where(m.Booking.user_id == user.id)
        .order_by(m.Booking.check_in.desc(), m.Booking.id.desc())
    )
    rows = db.execute(q).all()
    filtered = []
    for b, lname, limage in rows:
        eff = effective_booking_status(b, today)
        if wanted != "ALL" and eff != wanted:
            continue
        filtered.append((b, lname, limage, eff))

    selected = filtered[:cap]
    dtos = [map_booking_summary(b, lname, today) for b, lname, _, _ in selected]
    for b, lname, limage, eff in selected:
        action_cards.append(
            ActionCard(
                type=ActionCardType.OPEN_BOOKINGS,
                title=lname,
                subtitle=f"{b.check_in.isoformat()} → {b.check_out.isoformat()} · {eff}",
                priceOrBadge=rules.money(float(b.total)),
                image=limage,
                listingId=b.listing_id,
                bookingId=b.id,
            )
        )
    return {"totalCount": len(filtered), "bookings": dtos}


# ---------------- Tool 4: calculate_refund_preview ----------------
def tool_calculate_refund_preview(
    db: Session,
    user: m.User,
    *,
    action_cards: list[ActionCard],
    booking_id: int,
    locale: str = "vi",
) -> dict:
    """Timezone-aware refund estimate via services.cancel_quote / rules.policy_refund (mutated=False)."""
    bid = _safe_int(booking_id, 0)
    if bid <= 0:
        return {
            "bookingId": bid,
            "eligible": False,
            "reasonCode": "NOT_FOUND_OR_UNAUTHORIZED",
            "mutated": False,
        }
    row = db.execute(
        select(m.Booking, m.Listing.name, m.Listing.image)
        .join(m.Listing, m.Listing.id == m.Booking.listing_id)
        .where(m.Booking.id == bid, m.Booking.user_id == user.id)
    ).first()
    if row is None:
        return {
            "bookingId": bid,
            "eligible": False,
            "reasonCode": "NOT_FOUND_OR_UNAUTHORIZED",
            "mutated": False,
        }
    b, lname, limage = row
    eff = effective_booking_status(b)
    total = float(b.total)
    zone = None if b.device_policy_zone else b.policy_zone
    base = {
        "bookingId": b.id,
        "listingName": lname,
        "originalTotal": total,
        "policyVersion": b.policy_version or rules.POLICY_DEFAULT,
        "policyZone": zone or rules.DEVICE_ZONE,
        "mutated": False,
    }

    if eff == "CANCELLED":
        return {**base, "eligible": False, "reasonCode": "ALREADY_CANCELLED", "refundAmount": 0.0, "refundTierPercent": 0}
    if eff == "COMPLETED":
        return {**base, "eligible": False, "reasonCode": "PAST_BOOKING", "refundAmount": 0.0, "refundTierPercent": 0}

    quote = services.cancel_quote(b)
    if quote is None:
        return {**base, "eligible": False, "reasonCode": "IN_PROGRESS", "refundAmount": 0.0, "refundTierPercent": 0}

    if total > 0 and abs(quote - total) < 0.01:
        tier = 100
    elif quote > 0:
        tier = 50
    else:
        tier = 0

    action_cards.append(
        ActionCard(
            type=ActionCardType.OPEN_BOOKINGS,
            title=lname,
            subtitle=_t(locale, f"Ước tính hoàn {tier}%", f"Estimated refund {tier}%")
            + f" ({b.check_in.isoformat()} → {b.check_out.isoformat()})",
            priceOrBadge=f"{_t(locale, 'Hoàn', 'Refund')} {rules.money(quote)}",
            image=limage,
            listingId=b.listing_id,
            bookingId=b.id,
        )
    )
    return {
        **base,
        "eligible": True,
        "reasonCode": "ELIGIBLE",
        "refundAmount": float(quote),
        "refundTierPercent": tier,
    }


# ---------------- Tool 5: search_policy_clauses (Hybrid pgvector + Keyword Fallback) ----------------
POLICY_CATEGORIES = frozenset({
    "booking",
    "payment",
    "checkin",
    "cancellation",
    "house_rules",
    "stay_and_review",
    "support_privacy",
})
POLICY_HYBRID_THRESHOLD = 0.55
POLICY_KEYWORD_THRESHOLD = 0.25
_POLICY_STOPWORDS = frozenset({
    "the", "is", "are", "was", "were", "what", "when", "where", "how", "can", "do", "does",
    "for", "and", "or", "of", "to", "in", "on", "at", "with", "my", "our", "your", "this", "that",
    "toi", "ban", "cho", "co", "khong", "duoc", "la", "va", "cua", "nhu", "the", "nao", "thi",
    "mot", "nhung", "cac", "ve", "neu", "khi", "trong", "hay", "voi", "tu", "den", "tai",
})
_POLICY_TOKEN_RE = re.compile(r"[a-z0-9:]+")


def _normalize_policy_text(text: str) -> str:
    norm = rules.strip_accents((text or "").lower())
    return " ".join(re.sub(r"[-_/]+", " ", norm).split())


def _policy_keyword_score(query_norm: str, query_tokens: set[str], clause: m.PolicyClause) -> float:
    if not query_norm:
        return 0.0
    cid_norm = _normalize_policy_text(clause.clause_id)
    if cid_norm in query_norm:
        return 1.0

    # Check exact comma-separated keyword phrases (VI/EN)
    kw_phrases = [
        _normalize_policy_text(k)
        for k in (clause.keywords or "").split(",")
        if k.strip()
    ]
    phrase_hits = 0
    for phrase in kw_phrases:
        if len(phrase) >= 2 and re.search(rf"(?<![a-z0-9]){re.escape(phrase)}(?![a-z0-9])", query_norm):
            phrase_hits += 1

    if phrase_hits >= 2:
        return 1.0
    if phrase_hits == 1:
        return 0.85

    if not query_tokens:
        return 0.0
    haystack = _normalize_policy_text(f"{clause.title} {clause.keywords} {clause.exact_text}")
    hay_tokens = set(_POLICY_TOKEN_RE.findall(haystack))
    overlap = len(query_tokens & hay_tokens)
    return min(1.0, overlap / max(1, len(query_tokens)))


def tool_search_policy_clauses(
    db: Session,
    *,
    action_cards: list[ActionCard] | None = None,
    query: str = "",
    category: str = "",
    listing_id: int = 0,
    limit: int = 3,
    embedder: Embedder | None = None,
) -> dict:
    """Hybrid pgvector + keyword search over active PolicyClause records with LISTING > GLOBAL override."""
    q_text = (query or "").strip()
    cat = (category or "").strip().lower()
    if cat not in POLICY_CATEGORIES:
        cat = ""
    lid = _safe_int(listing_id, 0)
    cap = max(1, min(_safe_int(limit, 3) or 3, 5))

    if not q_text and not cat:
        return {"searchMode": "none", "totalMatched": 0, "clauses": []}

    scope_cond = (
        or_(m.PolicyClause.scope == "GLOBAL", m.PolicyClause.listing_id == lid)
        if lid > 0
        else (m.PolicyClause.scope == "GLOBAL")
    )
    base_where = [m.PolicyClause.active.is_(True), scope_cond]
    if cat:
        base_where.append(m.PolicyClause.category == cat)

    # Pure category lookup without query text
    if not q_text:
        rows = list(db.scalars(select(m.PolicyClause).where(*base_where).order_by(m.PolicyClause.clause_id)).all())
        scored: list[tuple[m.PolicyClause, float]] = [(c, 1.0) for c in rows]
        search_mode = "category_filter"
    else:
        query_norm = _normalize_policy_text(q_text)
        query_tokens = {
            t for t in _POLICY_TOKEN_RE.findall(query_norm)
            if len(t) >= 2 and t not in _POLICY_STOPWORDS
        }
        emb = embedder or get_embedder()
        q_vec = emb.embed_query(q_text)

        scored = []
        rows_with_dist = []
        if q_vec is not None:
            dist_col = m.PolicyClause.embedding.cosine_distance(q_vec)
            rows_with_dist = db.execute(
                select(m.PolicyClause, dist_col)
                .where(*base_where, m.PolicyClause.embedding.is_not(None))
                .order_by(dist_col.asc())
            ).all()

        if rows_with_dist:
            search_mode = "hybrid_pgvector"
            for c, dist in rows_with_dist:
                sem = max(0.0, 1.0 - float(dist))
                kw = _policy_keyword_score(query_norm, query_tokens, c)
                blended = 0.7 * sem + 0.3 * kw
                final = round(max(blended, 0.85 * kw) if kw >= 0.85 else blended, 4)
                if final >= POLICY_HYBRID_THRESHOLD:
                    scored.append((c, final))
        else:
            search_mode = "keyword_fallback"
            rows = list(db.scalars(select(m.PolicyClause).where(*base_where)).all())
            for c in rows:
                kw = round(_policy_keyword_score(query_norm, query_tokens, c), 4)
                if kw >= POLICY_KEYWORD_THRESHOLD:
                    scored.append((c, kw))

    # Scope override: LISTING overrides GLOBAL within the same category when listing_id > 0
    if lid > 0 and scored:
        override_cats = {
            c.category for c, _ in scored
            if c.scope == "LISTING" and c.listing_id == lid
        }
        if override_cats:
            scored = [
                (c, sc) for c, sc in scored
                if not (c.scope == "GLOBAL" and c.category in override_cats)
            ]

    scored.sort(key=lambda pair: (pair[0].scope == "LISTING", pair[1]), reverse=True)
    selected = scored[:cap]
    if action_cards is not None:
        for c, _ in selected:
            action_cards.append(
                ActionCard(
                    type=ActionCardType.OPEN_POLICY,
                    title=c.title,
                    subtitle=c.clause_id,
                    priceOrBadge=c.scope,
                    clauseId=c.clause_id,
                    listingId=c.listing_id or 0,
                )
            )
    return {
        "searchMode": search_mode,
        "totalMatched": len(selected),
        "clauses": [map_policy_clause(c, sc) for c, sc in selected],
    }


# ---------------- Tool 6: get_weather_forecast (Open-Meteo + Redis cache) ----------------
def tool_get_weather_forecast(
    db: Session,
    *,
    location: str = "",
    listing_id: int = 0,
    start_date: str = "",
    end_date: str = "",
    locale: str = "vi",
) -> dict:
    """Dự báo thời tiết theo điểm đến Việt Nam hoặc theo toạ độ của một chỗ ở (tối đa 16 ngày tới)."""
    lid = _safe_int(listing_id, 0)
    lat: float | None = None
    lon: float | None = None
    display_loc = (location or "").strip()

    if lid > 0:
        l = db.get(m.Listing, lid)
        if l is not None and rules.is_vietnam(l.location):
            coords = weather_svc.parse_coordinates(l.coordinates)
            if coords is not None:
                lat, lon = coords
                display_loc = rules.locality_name(l.location) or l.name
            else:
                resolved = weather_svc.resolve_vietnam_coords(l.location)
                if resolved is not None:
                    lat, lon, display_loc = resolved

    if lat is None or lon is None:
        resolved = weather_svc.resolve_vietnam_coords(display_loc)
        if resolved is None:
            return {
                "available": False,
                "reasonCode": "LOCATION_NOT_FOUND",
                "maxForecastDays": weather_svc.MAX_FORECAST_DAYS_AHEAD,
            }
        lat, lon, display_loc = resolved

    today = rules.today()
    sd = _parse_iso_date(start_date) if (start_date or "").strip() else today
    if sd is None:
        return {
            "available": False,
            "reasonCode": "INVALID_DATE_RANGE",
            "maxForecastDays": weather_svc.MAX_FORECAST_DAYS_AHEAD,
        }
    ed = _parse_iso_date(end_date) if (end_date or "").strip() else (sd + timedelta(days=2))
    if ed is None:
        return {
            "available": False,
            "reasonCode": "INVALID_DATE_RANGE",
            "maxForecastDays": weather_svc.MAX_FORECAST_DAYS_AHEAD,
        }

    return weather_svc.fetch_forecast(
        lat=lat,
        lon=lon,
        display_location=display_loc,
        start=sd,
        end=ed,
        locale=locale,
    )


# ---------------- Tool 7: get_listing_details_and_reviews ----------------
def tool_get_listing_details_and_reviews(
    db: Session,
    *,
    action_cards: list[ActionCard],
    listing_id: int,
    review_limit: int = 5,
    locale: str = "vi",
) -> dict:
    """Xem thông tin chi tiết (mô tả, địa chỉ, số phòng/giường/WC, sức chứa) và đánh giá mới nhất của 1 chỗ ở."""
    lid = _safe_int(listing_id, 0)
    if lid <= 0:
        return {"listingId": lid, "found": False, "reasonCode": "NOT_FOUND"}
    l = db.get(m.Listing, lid)
    if l is None or not rules.is_vietnam(l.location):
        return {"listingId": lid, "found": False, "reasonCode": "NOT_FOUND"}

    cap = max(1, min(_safe_int(review_limit, 5) or 5, 10))
    all_reviews = db.execute(
        select(m.Review, m.User.name)
        .join(m.User, m.User.id == m.Review.user_id)
        .where(m.Review.listing_id == l.id)
        .order_by(m.Review.created_at.desc(), m.Review.id.desc())
    ).all()
    selected_reviews = all_reviews[:cap]
    locality = rules.locality_name(l.location)

    action_cards.append(
        ActionCard(
            type=ActionCardType.OPEN_DETAIL,
            title=l.name,
            subtitle=f"{locality} · {_t(locale, rules.CATEGORY_VI.get(l.category, l.category), l.category)} · ★ {float(l.rating or 0):.1f}",
            priceOrBadge=f"{rules.money(l.price)}{_t(locale, '/đêm', '/night')}",
            image=l.image,
            listingId=l.id,
        )
    )
    return {
        "found": True,
        "listingId": l.id,
        "name": l.name,
        "location": locality,
        "address": l.address or "",
        "category": l.category,
        "type": l.type,
        "price": l.price,
        "rating": float(l.rating or 0),
        "bookable": services.is_bookable(db, l),
        "bedrooms": l.bedrooms,
        "beds": l.beds,
        "baths": l.baths,
        "guestsMax": l.guests_max,
        "maxAdults": l.max_adults or l.guests_max,
        "maxChildren": l.child_limit,
        "amenities": _split_amenities(l.amenities),
        "description": (l.description or "").strip()[:600],
        "policyVersion": l.policy_version or rules.POLICY_DEFAULT,
        "totalReviews": len(all_reviews),
        "reviews": [map_review_snippet(r, uname, l.name) for r, uname in selected_reviews],
    }


# ---------------- Tool 8: get_my_favorites ----------------
def tool_get_my_favorites(
    db: Session,
    user: m.User,
    *,
    action_cards: list[ActionCard],
    limit: int = 10,
    locale: str = "vi",
) -> dict:
    """Liệt kê các chỗ ở trong mục Yêu thích của chính người dùng đang đăng nhập (mới lưu trước)."""
    cap = max(1, min(_safe_int(limit, 10) or 10, MAX_LISTING_RESULTS))
    q = (
        select(m.Listing)
        .join(m.Favorite, m.Favorite.listing_id == m.Listing.id)
        .where(
            m.Favorite.user_id == user.id,
            m.Listing.hidden.is_(False),
            services.host_active(),
            services.domestic_listing(),
        )
        .order_by(m.Favorite.created_at.desc(), m.Listing.id.desc())
    )
    rows = list(db.scalars(q).all())
    selected = rows[:cap]
    dtos = [map_listing_summary(l) for l in selected]
    for l, dto in zip(selected, dtos):
        action_cards.append(
            ActionCard(
                type=ActionCardType.OPEN_DETAIL,
                title=l.name,
                subtitle=f"{dto['location']} · {_t(locale, rules.CATEGORY_VI.get(l.category, l.category), l.category)} · ★ {dto['rating']:.1f}",
                priceOrBadge=f"{rules.money(l.price)}{_t(locale, '/đêm', '/night')}",
                image=l.image,
                listingId=l.id,
            )
        )
    return {"totalCount": len(rows), "favorites": dtos}


_MONEY_KEYS = {"price", "pricePerNight", "serviceFee", "totalPrice", "originalTotal", "refundAmount",
               "total"}


def llm_view(data, locale: str = "vi"):
    """Kết quả công cụ gửi cho LLM: tiền đổi sang VND, nhãn loại/hạng mục tiếng Việt.
    Công cụ gốc vẫn trả số theo DB (USD nội bộ) để test và so khớp hoàn tiền không đổi."""
    if isinstance(data, list):
        return [llm_view(x, locale) for x in data]
    if not isinstance(data, dict):
        return data
    out = {}
    for k, v in data.items():
        if k in _MONEY_KEYS and isinstance(v, (int, float)) and not isinstance(v, bool):
            out[k] = rules.to_vnd(v)
        elif k == "currency" and v == "USD":
            out[k] = "VND"
        elif locale != "en" and k == "category" and isinstance(v, str):
            out[k] = rules.CATEGORY_VI.get(v, v)
        elif locale != "en" and k == "amenities" and isinstance(v, list):
            out[k] = [rules.AMENITY_VI.get(a, a) if isinstance(a, str) else a for a in v]
        elif locale != "en" and k == "type" and isinstance(v, str):
            out[k] = rules.TYPE_VI.get(v, v)
        else:
            out[k] = llm_view(v, locale)
    return out


def _vnd_to_max_usd(vnd: int) -> int:
    """Đổi trần giá VND sang USD nội bộ (làm tròn xuống để không vượt ngân sách khách yêu cầu)."""
    val = _safe_int(vnd, 0)
    if val <= 0:
        return 0
    # Nếu LLM truyền nhầm số nhỏ (< 1000, có thể là USD): giữ nguyên thay vì ép về 0 (tắt bộ lọc giá)
    if val < 1000:
        return val
    return max(1, val // rules.VND_PER_USD)


def build_adk_tools(
    db: Session | None,
    user: m.User,
    action_cards: list[ActionCard],
    locale: str = "vi",
    db_factory: Callable[[], Session] | None = None,
) -> list[Callable]:
    """Build role-filtered Google ADK tool callables.

    Khi db=None (chạy thật qua /agent/chat), mỗi tool tự mở/đóng Session ngắn gọn để không giữ
    kết nối PostgreSQL trong suốt thời gian chờ Gemini. Khi db được truyền (pytest), dùng lại db đó.
    """
    factory = db_factory or SessionLocal

    @contextmanager
    def _session():
        if db is not None:
            yield db
            return
        with factory() as short_db:
            yield short_db

    def search_listings(
        location: str = "",
        query: str = "",
        category: str = "",
        listing_type: str = "",
        guests: int = 0,
        check_in: str = "",
        check_out: str = "",
        amenities: list[str] | None = None,
        max_price: int = 0,
        sort: str = "rating_desc",
        limit: int = 5,
        children: int = 0,
        exclude_ids: list[int] | None = None,
        nights: int = 0,
        max_total_budget: int = 0,
        max_price_per_person: int = 0,
        min_bedrooms: int = 0,
    ) -> dict:
        """Search active accommodations in TravelingApp by location, query, category (Beach/Mountain/Camping/City/Rural), type (Entire place/Private room/Dormitory), guests (total, adults + children), children, dates (YYYY-MM-DD), nights (when dates are not specified), amenities, max_price (VND/night), max_total_budget (VND total for entire trip including 10% service fee), max_price_per_person (VND/person/night), min_bedrooms, sort (rating_desc/price_asc/price_desc), and exclude_ids."""
        with _session() as s:
            return llm_view(tool_search_listings(
                s,
                action_cards=action_cards,
                location=location,
                query=query,
                category=category,
                type_=listing_type,
                guests=guests,
                check_in=check_in,
                check_out=check_out,
                amenities=amenities,
                max_price=_vnd_to_max_usd(max_price),
                sort=sort,
                limit=limit,
                children=children,
                locale=locale,
                exclude_ids=exclude_ids,
                nights=nights,
                max_total_budget=max_total_budget,
                max_price_per_person=max_price_per_person,
                min_bedrooms=min_bedrooms,
            ), locale)

    def check_availability_and_quote(listing_id: int, check_in: str, check_out: str, guests: int, children: int = 0) -> dict:
        """Check whether a listing is available for check_in..check_out (YYYY-MM-DD) for `guests` people in total (adults + children; at least 1 adult) of whom `children` are children, and return the exact VND total (room price for all nights + 10% service fee, see serviceFee and totalPrice)."""
        with _session() as s:
            return llm_view(tool_check_availability_and_quote(
                s,
                user,
                action_cards=action_cards,
                listing_id=listing_id,
                check_in=check_in,
                check_out=check_out,
                guests=guests,
                children=children,
                locale=locale,
            ), locale)

    def get_my_bookings(status: str = "ALL", limit: int = 10) -> dict:
        """List the signed-in user's own bookings filtered by status (ALL, PAID, COMPLETED, CANCELLED)."""
        with _session() as s:
            return llm_view(tool_get_my_bookings(s, user, action_cards=action_cards, status=status, limit=limit), locale)

    def calculate_refund_preview(booking_id: int) -> dict:
        """Estimate the cancellation refund for one of the signed-in user's active bookings using the authoritative timezone refund policy without cancelling it."""
        with _session() as s:
            return llm_view(tool_calculate_refund_preview(s, user, action_cards=action_cards, booking_id=booking_id, locale=locale), locale)

    def search_policy_clauses(
        query: str,
        category: str = "",
        listing_id: int = 0,
        limit: int = 3,
    ) -> dict:
        """Search authoritative TravelingApp hotel/platform policy clauses (check-in/out, pets, smoking, kids, ID, cancellation rules, damage, reviews, support). Pass listing_id when asking about a specific stay so listing rules override global rules."""
        with _session() as s:
            return tool_search_policy_clauses(
                s,
                action_cards=action_cards,
                query=query,
                category=category,
                listing_id=listing_id,
                limit=limit,
            )

    def get_weather_forecast(
        location: str = "",
        listing_id: int = 0,
        start_date: str = "",
        end_date: str = "",
    ) -> dict:
        """Get daily weather forecast (min/max °C, rain chance %, weather summary) for a Vietnam destination or listing up to 16 days ahead. Call only when the user asks about weather or weather-based travel advice."""
        with _session() as s:
            return tool_get_weather_forecast(
                s,
                location=location,
                listing_id=listing_id,
                start_date=start_date,
                end_date=end_date,
                locale=locale,
            )

    def get_listing_details_and_reviews(listing_id: int, review_limit: int = 5) -> dict:
        """Get full details (description, address, bedrooms/beds/baths, adult/child capacity, amenities) and recent guest reviews for a specific listing."""
        with _session() as s:
            return llm_view(tool_get_listing_details_and_reviews(
                s,
                action_cards=action_cards,
                listing_id=listing_id,
                review_limit=review_limit,
                locale=locale,
            ), locale)

    def get_my_favorites(limit: int = 10) -> dict:
        """List the signed-in user's saved/favorited stays (newest saved first). Use when the user asks about their favorites or wants to compare/check availability among saved stays."""
        with _session() as s:
            return llm_view(tool_get_my_favorites(
                s,
                user,
                action_cards=action_cards,
                limit=limit,
                locale=locale,
            ), locale)

    allowed = GuardrailGate.allowed_tools_for_role(user.role or UserRole.GUEST.value)
    all_tools = [
        search_listings,
        check_availability_and_quote,
        get_my_bookings,
        calculate_refund_preview,
        search_policy_clauses,
        get_weather_forecast,
        get_listing_details_and_reviews,
        get_my_favorites,
    ]
    return [fn for fn in all_tools if fn.__name__ in allowed]
