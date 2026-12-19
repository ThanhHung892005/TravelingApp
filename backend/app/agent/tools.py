"""5 Read-Only Travel Agent Tools delegating strictly to backend/app/services.py and rules.py."""
from datetime import date
import re
from typing import Callable

from sqlalchemy import or_, select
from sqlalchemy.orm import Session

from .. import models as m
from .. import rules, services
from .embeddings import Embedder, get_embedder
from .guardrails import GuardrailGate
from .mapper import (
    MAX_BOOKING_RESULTS,
    MAX_LISTING_RESULTS,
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
) -> dict:
    ci = _parse_iso_date(check_in) if check_in else None
    co = _parse_iso_date(check_out) if check_out else None
    date_requested = bool((check_in or "").strip() or (check_out or "").strip())
    valid_dates = bool(ci and co and ci < co)
    norm_amenities = normalize_amenities(amenities)
    cat_key = " ".join(rules.strip_accents((category or "").strip()).lower().split())
    cat = _CATEGORY_MAP.get(cat_key, "")
    type_key = " ".join((type_ or "").strip().lower().split())
    t = _TYPE_MAP.get(type_key, "")
    s = sort if sort in services.SORTS else "rating_desc"
    cap = max(1, min(_safe_int(limit, 5) or 5, MAX_LISTING_RESULTS))

    rows = services.search_listings(
        db,
        category=cat,
        location=(location or "").strip(),
        max_price=max(0, _safe_int(max_price, 0)),
        type_=t,
        amenities=",".join(norm_amenities),
        guests=max(0, _safe_int(guests, 0)),
        children=max(0, _safe_int(children, 0)),
        check_in=ci if valid_dates else None,
        check_out=co if valid_dates else None,
        sort=s,
        query=(query or "").strip(),
    )
    total_matched = len(rows)
    selected = rows[:cap]
    dtos = [map_listing_summary(l) for l in selected]
    for l in selected:
        action_cards.append(
            ActionCard(
                type=ActionCardType.OPEN_DETAIL,
                title=l.name,
                subtitle=f"{l.location} · {l.category} · ★ {float(l.rating or 0):.1f}",
                priceOrBadge=f"{rules.money(l.price)}{_t(locale, '/đêm', '/night')}",
                image=l.image,
                listingId=l.id,
            )
        )
    out: dict = {"totalMatched": total_matched, "listings": dtos}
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
    if l is None:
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
    # Giống services.create_booking: tối thiểu 1 người lớn, trẻ em dùng suất người lớn còn trống
    max_adults = l.max_adults or l.guests_max
    if (guest_count < 1 or guest_count > l.guests_max or not 0 <= child_count < guest_count
            or guest_count - child_count > max_adults):
        action_cards.append(
            ActionCard(
                type=ActionCardType.OPEN_DETAIL,
                title=l.name,
                subtitle=_t(locale, f"{l.location} · Tối đa {l.guests_max} khách ({max_adults} người lớn)",
                            f"{l.location} · Max {l.guests_max} guests ({max_adults} adults)"),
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
            subtitle=f"{l.location} · {ci.isoformat()} → {co.isoformat()} · {guest_count} {_t(locale, 'khách', 'guests')}",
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


# ---------------- Tool 5: get_host_summary (HOST only) ----------------
def tool_get_host_summary(
    db: Session,
    user: m.User,
    *,
    action_cards: list[ActionCard] | None = None,
    listing_id: int | None = None,
    locale: str = "vi",
) -> dict:
    if user.role != UserRole.HOST.value:
        return {
            "authorized": False,
            "propertyCount": 0,
            "totalBookings": 0,
            "totalRevenue": 0.0,
            "reviewCount": 0,
            "error": "HOST_ROLE_REQUIRED",
        }

    listings_q = select(m.Listing).where(m.Listing.host_id == user.id).order_by(m.Listing.id)
    owned = list(db.scalars(listings_q).all())
    lid = _safe_int(listing_id, 0) if listing_id is not None else 0
    if lid > 0:
        owned = [l for l in owned if l.id == lid]
        if not owned:
            return {
                "authorized": False,
                "propertyCount": 0,
                "totalBookings": 0,
                "totalRevenue": 0.0,
                "reviewCount": 0,
                "error": "LISTING_NOT_OWNED",
            }

    if not owned:
        return {
            "authorized": True,
            "propertyCount": 0,
            "totalBookings": 0,
            "upcomingBookings": 0,
            "cancelledBookings": 0,
            "totalRevenue": 0.0,
            "averageRating": 0.0,
            "reviewCount": 0,
            "revenueByMonth": [],
            "perListing": [],
        }

    owned_ids = [l.id for l in owned]
    today = rules.today()

    b_rows = list(db.scalars(select(m.Booking).where(m.Booking.listing_id.in_(owned_ids))).all())
    upcoming = 0
    cancelled = 0
    per_listing_stats: dict[int, dict] = {
        l.id: {"listingId": l.id, "name": l.name, "bookings": 0, "revenue": 0.0, "rating": float(l.rating or 0)}
        for l in owned
    }
    total_revenue = 0.0
    for b in b_rows:
        eff = effective_booking_status(b, today)
        per_listing_stats[b.listing_id]["bookings"] += 1
        if eff == "PAID":
            upcoming += 1
            amt = float(b.total)
        elif eff == "COMPLETED":
            amt = float(b.total)
        else:
            cancelled += 1
            amt = max(0.0, float(b.total) - float(b.refund or 0))
        per_listing_stats[b.listing_id]["revenue"] += amt
        total_revenue += amt

    rev_by_month = services.revenue_by_month(db, user.id) if lid == 0 else []

    r_rows = db.execute(
        select(m.Review, m.User.name, m.Listing.name)
        .join(m.User, m.User.id == m.Review.user_id)
        .join(m.Listing, m.Listing.id == m.Review.listing_id)
        .where(m.Review.listing_id.in_(owned_ids))
        .order_by(m.Review.id.desc())
    ).all()
    avg_rating = round(sum(r.rating for r, _, _ in r_rows) / len(r_rows), 1) if r_rows else 0.0

    if action_cards is not None:
        action_cards.append(
            ActionCard(
                type=ActionCardType.OPEN_HOST_REPORT,
                title=owned[0].name if lid > 0 else _t(locale, "Báo cáo Chủ nhà", "Host report"),
                subtitle=_t(locale, f"{len(owned)} chỗ ở · {len(b_rows)} đơn", f"{len(owned)} stays · {len(b_rows)} bookings")
                + f" · ★ {avg_rating:.1f}",
                priceOrBadge=rules.money(round(total_revenue, 2)),
                image=owned[0].image if lid > 0 else None,
                listingId=lid,
            )
        )

    return {
        "authorized": True,
        "propertyCount": len(owned),
        "totalBookings": len(b_rows),
        "upcomingBookings": upcoming,
        "cancelledBookings": cancelled,
        "totalRevenue": round(total_revenue, 2),
        "averageRating": avg_rating,
        "reviewCount": len(r_rows),
        "revenueByMonth": rev_by_month[:12],
        "recentReviews": [map_review_snippet(r, uname, lname) for r, uname, lname in r_rows[:5]],
        "perListing": list(per_listing_stats.values())[:MAX_LISTING_RESULTS],
    }


# ---------------- Tool 6: search_policy_clauses (Hybrid pgvector + Keyword Fallback) ----------------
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
        if q_vec is not None:
            search_mode = "hybrid_pgvector"
            dist_col = m.PolicyClause.embedding.cosine_distance(q_vec)
            rows_with_dist = db.execute(
                select(m.PolicyClause, dist_col)
                .where(*base_where, m.PolicyClause.embedding.is_not(None))
                .order_by(dist_col.asc())
            ).all()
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
                    subtitle=f"{c.clause_id} · {c.version}",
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


def build_adk_tools(db: Session, user: m.User, action_cards: list[ActionCard], locale: str = "vi") -> list[Callable]:
    """Build role-filtered Google ADK tool callables bound to the authenticated DB session & user."""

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
    ) -> dict:
        """Search active accommodations in TravelingApp by location, query, category (Beach/Mountain/Camping/City/Rural), type (Entire place/Private room/Dormitory), guests (total, adults + children), children (how many of the guests are children), dates (YYYY-MM-DD), amenities, max USD price, and sort (rating_desc/price_asc/price_desc)."""
        return tool_search_listings(
            db,
            action_cards=action_cards,
            location=location,
            query=query,
            category=category,
            type_=listing_type,
            guests=guests,
            check_in=check_in,
            check_out=check_out,
            amenities=amenities,
            max_price=max_price,
            sort=sort,
            limit=limit,
            children=children,
            locale=locale,
        )

    def check_availability_and_quote(listing_id: int, check_in: str, check_out: str, guests: int, children: int = 0) -> dict:
        """Check whether a listing is available for check_in..check_out (YYYY-MM-DD) for `guests` people in total (adults + children; at least 1 adult) of whom `children` are children, and return the exact USD total (room price for all nights + 10% service fee, see serviceFee and totalPrice)."""
        return tool_check_availability_and_quote(
            db,
            user,
            action_cards=action_cards,
            listing_id=listing_id,
            check_in=check_in,
            check_out=check_out,
            guests=guests,
            children=children,
            locale=locale,
        )

    def get_my_bookings(status: str = "ALL", limit: int = 10) -> dict:
        """List the signed-in user's own bookings filtered by status (ALL, PAID, COMPLETED, CANCELLED)."""
        return tool_get_my_bookings(db, user, action_cards=action_cards, status=status, limit=limit)

    def calculate_refund_preview(booking_id: int) -> dict:
        """Estimate the cancellation refund for one of the signed-in user's active bookings using the authoritative timezone refund policy without cancelling it."""
        return tool_calculate_refund_preview(db, user, action_cards=action_cards, booking_id=booking_id, locale=locale)

    def get_host_summary(listing_id: int | None = None) -> dict:
        """Summarize properties, bookings, monthly USD revenue, and guest reviews owned by the signed-in HOST."""
        return tool_get_host_summary(db, user, action_cards=action_cards, listing_id=listing_id, locale=locale)

    def search_policy_clauses(
        query: str,
        category: str = "",
        listing_id: int = 0,
        limit: int = 3,
    ) -> dict:
        """Search authoritative TravelingApp hotel/platform policy clauses (check-in/out, pets, smoking, kids, ID, cancellation rules, damage, reviews, support). Pass listing_id when asking about a specific stay so listing rules override global rules."""
        return tool_search_policy_clauses(
            db,
            action_cards=action_cards,
            query=query,
            category=category,
            listing_id=listing_id,
            limit=limit,
        )

    allowed = GuardrailGate.allowed_tools_for_role(user.role or UserRole.GUEST.value)
    all_tools = [
        search_listings,
        check_availability_and_quote,
        get_my_bookings,
        calculate_refund_preview,
        get_host_summary,
        search_policy_clauses,
    ]
    return [fn for fn in all_tools if fn.__name__ in allowed]
