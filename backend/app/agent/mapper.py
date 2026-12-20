"""Allowlist-only Data Mapper: converts SQLAlchemy rows to compact JSON DTOs for LLM.

NEVER exposes User.password_hash, User.avatar, User.demo_mobile, otp_codes, or cross-account PII.
"""
from datetime import date

from .. import models as m
from .. import rules

MAX_LISTING_RESULTS = 10
MAX_BOOKING_RESULTS = 20
MAX_REVIEW_SNIPPET = 180


def _split_amenities(raw: str | None) -> list[str]:
    if not raw:
        return []
    return [a.strip() for a in raw.split(",") if a.strip()]


def effective_booking_status(b: m.Booking, today: date | None = None) -> str:
    """Read-only projection of Booking.status without mutating PostgreSQL (DR-06)."""
    today = today or rules.today()
    if b.status == "PAID" and b.check_out < today:
        return "COMPLETED"
    return b.status


def map_listing_summary(l: m.Listing) -> dict:
    """Compact allowlisted Listing DTO (per contracts/tools-schema.json)."""
    return {
        "listingId": l.id,
        "name": l.name,
        "location": rules.locality_name(l.location),
        "category": l.category,
        "type": l.type,
        "bedrooms": l.bedrooms,
        "beds": l.beds,
        "guestsMax": l.guests_max,
        "price": l.price,
        "rating": float(l.rating or 0),
        "amenities": _split_amenities(l.amenities),
        "policyVersion": l.policy_version or rules.POLICY_DEFAULT,
        "policyZone": l.policy_zone,
    }


def map_booking_summary(b: m.Booking, listing_name: str, today: date | None = None) -> dict:
    """Compact allowlisted Booking DTO with read-only effective status."""
    return {
        "bookingId": b.id,
        "listingId": b.listing_id,
        "listingName": listing_name,
        "checkIn": b.check_in.isoformat(),
        "checkOut": b.check_out.isoformat(),
        "guests": b.guests,
        "total": float(b.total),
        "status": effective_booking_status(b, today),
        "refCode": b.ref_code or "",
        "refund": float(b.refund or 0),
        "policyVersion": b.policy_version or rules.POLICY_DEFAULT,
        "policyZone": b.policy_zone,
    }


def map_review_snippet(r: m.Review, reviewer_name: str, listing_name: str) -> dict:
    """Compact allowlisted Review DTO (strips all user credentials/PII)."""
    content = (r.content or "").strip()
    if len(content) > MAX_REVIEW_SNIPPET:
        content = content[: MAX_REVIEW_SNIPPET - 1].rstrip() + "…"
    return {
        "listingName": listing_name,
        "reviewerName": reviewer_name,
        "rating": r.rating,
        "content": content,
    }


def map_policy_clause(c: m.PolicyClause, score: float) -> dict:
    """Compact allowlisted PolicyClause DTO (never exposes raw embedding vector)."""
    return {
        "clauseId": c.clause_id,
        "title": c.title,
        "category": c.category,
        "scope": c.scope,
        "listingId": c.listing_id,
        "version": c.version,
        "exactText": c.exact_text,
        "score": round(float(score), 4),
    }
