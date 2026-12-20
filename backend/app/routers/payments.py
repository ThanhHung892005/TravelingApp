from datetime import date, timedelta
import re
from secrets import token_urlsafe
from uuid import uuid4

from fastapi import APIRouter, Depends, Request
from fastapi.responses import HTMLResponse
from pydantic import BaseModel, Field
from sqlalchemy import delete, select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from .. import models as m, rules, services, vnpay
from ..config import settings
from ..db import get_db
from ..deps import current_user, fail


router = APIRouter(prefix="/payments/vnpay", tags=["payments"])


class PaymentIn(BaseModel):
    listingId: int
    checkIn: date
    checkOut: date
    guests: int
    children: int = 0
    expectedTotal: float = Field(allow_inf_nan=False)
    policyVersion: str
    policyReviewed: bool
    requestKey: str = Field(min_length=1, max_length=60)


def response(payment: m.VnpayPayment, request: Request) -> dict:
    status = payment.status
    if status == "PENDING" and payment.expires_at <= payment.now():
        status = "EXPIRED"
    return {
        "reference": payment.reference,
        "status": status,
        "bookingId": payment.booking_id,
        "amountVnd": payment.amount_minor // 100,
        "paymentUrl": vnpay.checkout_url(payment, request.client.host if request.client else "127.0.0.1")
        if status == "PENDING" and vnpay.enabled() else None,
    }


def active_payment(db: Session, user_id: int, listing_id: int) -> m.VnpayPayment | None:
    p = m.VnpayPayment
    return db.scalar(select(p).where(p.user_id == user_id, p.listing_id == listing_id,
                                     p.status == "PENDING", p.expires_at > p.now()))


@router.get("/active")
def active(listingId: int, request: Request, user: m.User = Depends(current_user),
           db: Session = Depends(get_db)):
    payment = active_payment(db, user.id, listingId)
    return response(payment, request) if payment else None


@router.post("")
def create(body: PaymentIn, request: Request, user: m.User = Depends(current_user),
           db: Session = Depends(get_db)):
    if not vnpay.enabled():
        fail(503, "VNPAY chưa được cấu hình")
    listing = db.scalar(select(m.Listing).where(m.Listing.id == body.listingId).with_for_update())
    user = db.scalar(select(m.User).where(m.User.id == user.id).with_for_update().execution_options(populate_existing=True))
    if user.locked:
        fail(401, "Tài khoản đã bị khoá")
    p = m.VnpayPayment
    existing = db.scalar(select(p).where(p.user_id == user.id, p.request_key == body.requestKey))
    if existing:
        requested = (body.listingId, body.checkIn, body.checkOut, body.guests, body.children,
                     body.expectedTotal, body.policyVersion)
        saved = (existing.listing_id, existing.check_in, existing.check_out, existing.guests,
                 existing.children, float(existing.total_usd), existing.policy_version)
        if requested != saved:
            fail(409, "Mã thanh toán đã gắn với một lần đặt khác")
        return response(existing, request)
    if active_payment(db, user.id, body.listingId):
        fail(409, "Chỗ ở này đang có giao dịch VNPAY của bạn. Hãy mở lại giao dịch đó")
    total = services.validate_booking(db, user, listing, body.checkIn, body.checkOut, body.guests,
                                      body.children, body.expectedTotal, body.policyVersion, body.policyReviewed)
    now = p.now()
    payment = p(reference=uuid4().hex, user_id=user.id, listing_id=listing.id,
                request_key=body.requestKey, check_in=body.checkIn, check_out=body.checkOut,
                guests=body.guests, children=body.children, total_usd=total,
                amount_minor=round(total * rules.VND_PER_USD) * 100,
                nightly_rate=listing.price, policy_version=listing.policy_version,
                policy_zone=listing.policy_zone, created_at=now,
                expires_at=now + timedelta(minutes=rules.HOLD_MINUTES))
    db.add(payment)
    db.execute(delete(m.Hold).where(m.Hold.user_id == user.id, m.Hold.listing_id == listing.id,
                                    m.Hold.check_in == body.checkIn, m.Hold.check_out == body.checkOut))
    db.commit()
    return response(payment, request)


def ipn_reply(code: str, message: str) -> dict:
    return {"RspCode": code, "Message": message}


@router.get("/ipn", include_in_schema=False)
def ipn(request: Request, db: Session = Depends(get_db)):
    pairs = request.query_params.multi_items()
    params = dict(pairs)
    if not vnpay.enabled() or len(pairs) != len(params) or not vnpay.valid_signature(params):
        return ipn_reply("97", "Invalid signature")
    if params.get("vnp_TmnCode") != settings.vnpay_tmn_code:
        return ipn_reply("97", "Invalid merchant")
    return apply_result(db, params)


def apply_result(db: Session, params: dict[str, str]) -> dict:
    p = m.VnpayPayment
    ref = params.get("vnp_TxnRef")
    listing_id = db.scalar(select(p.listing_id).where(p.reference == ref))
    if listing_id is None:
        return ipn_reply("01", "Order not found")
    # Same lock order as checkout and host date blocking.
    listing = db.scalar(select(m.Listing).where(m.Listing.id == listing_id).with_for_update())
    payment = db.scalar(select(p).where(p.reference == ref).with_for_update())
    if params.get("vnp_Amount") != str(payment.amount_minor):
        return ipn_reply("04", "Invalid amount")
    if payment.status in {"PAID", "REVIEW"}:
        return ipn_reply("02", "Order already confirmed")
    code = params.get("vnp_ResponseCode", "")
    provider_status = params.get("vnp_TransactionStatus", "")
    if len(code) != 2 or len(provider_status) != 2:
        return ipn_reply("99", "Missing result")
    if code != "00" or provider_status != "00":
        if payment.status == "FAILED":
            return ipn_reply("02", "Order already confirmed")
        payment.status = "FAILED"
        payment.response_code = code
        db.commit()
        return ipn_reply("00", "Confirmed")

    transaction = params.get("vnp_TransactionNo", "")
    if not transaction.isascii() or not transaction.isdecimal() or len(transaction) > 32:
        return ipn_reply("99", "Missing transaction number")
    if db.scalar(select(p.reference).where(p.provider_transaction == transaction, p.reference != ref)):
        return ipn_reply("99", "Transaction already associated")

    user = db.get(m.User, payment.user_id)
    ci, co = payment.check_in, payment.check_out
    booking_id = None
    if (payment.status == "PENDING" and payment.expires_at > p.now()
            and user and not user.locked and services.is_bookable(db, listing)
            and not services.has_booking(db, listing_id, ci, co)
            and not services.is_blocked(db, listing_id, ci, co)):
        try:
            booking = services.record_paid_booking(
                db, payment.user_id, listing, ci, co, payment.guests, payment.total_usd,
                payment.nightly_rate, payment.policy_version, payment.policy_zone, "VNPAY")
            booking_id = booking.id
        except IntegrityError:
            pass
    payment.booking_id = booking_id
    payment.status = "PAID" if booking_id else "REVIEW"
    payment.provider_transaction = transaction
    payment.response_code = code
    try:
        db.commit()
    except IntegrityError:
        return ipn_reply("99", "Could not confirm transaction")
    return ipn_reply("00", "Confirmed")


@router.get("/return", response_class=HTMLResponse, include_in_schema=False)
def return_to_app(request: Request):
    # The return page only hands off an identifier. IPN and QueryDr reconcile payment.
    references = request.query_params.getlist("vnp_TxnRef")
    reference = references[0] if len(references) == 1 else ""
    nonce = token_urlsafe(18)
    action = "<p>Mở TravelingApp để kiểm tra giao dịch của bạn.</p>"
    script = ""
    if re.fullmatch(r"[0-9a-f]{32}", reference):
        action = (f'<p><a id="open-app" href="travelingapp://payment/vnpay/{reference}">'
                  'Quay lại TravelingApp</a></p>')
        script = f"""<script nonce="{nonce}">
        if (/Android/i.test(navigator.userAgent)) {{
            window.location.href = document.getElementById("open-app").href;
        }}
        </script>"""
    return HTMLResponse(f"""<!doctype html><html lang="vi"><head><meta charset="utf-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>TravelingApp</title>
    <style nonce="{nonce}">
    body {{ margin: 0; background: #f4f8f9; color: #20252b; font: 16px system-ui, sans-serif; }}
    main {{ max-width: 28rem; margin: 12vh auto; padding: 24px; }}
    a {{ display: inline-block; border-radius: 12px; background: #007580; color: white;
         padding: 14px 20px; font-weight: 600; text-decoration: none; }}
    </style></head><body><main>
    <h1>Kiểm tra giao dịch</h1>
    <p>TravelingApp sẽ cập nhật kết quả sau khi kiểm tra với máy chủ.</p>
    {action}
    </main>{script}</body></html>""", headers={
        "Cache-Control": "no-store",
        "Referrer-Policy": "no-referrer",
        "Content-Security-Policy": f"default-src 'none'; script-src 'nonce-{nonce}'; "
                                   f"style-src 'nonce-{nonce}'; base-uri 'none'; frame-ancestors 'none'",
    })


@router.get("/{reference}")
def status(reference: str, request: Request, user: m.User = Depends(current_user),
           db: Session = Depends(get_db)):
    payment = db.get(m.VnpayPayment, reference)
    if payment is None or payment.user_id != user.id:
        fail(404, "Không tìm thấy giao dịch")
    return response(payment, request)


@router.post("/{reference}/check")
def check(reference: str, request: Request, user: m.User = Depends(current_user),
          db: Session = Depends(get_db)):
    payment = db.get(m.VnpayPayment, reference, with_for_update=True)
    if payment is None or payment.user_id != user.id:
        fail(404, "Không tìm thấy giao dịch")
    now = payment.now()
    if (vnpay.enabled() and payment.status in {"PENDING", "FAILED"}
            and (payment.last_queried_at is None or payment.last_queried_at <= now - timedelta(seconds=15))):
        payment.last_queried_at = now
        db.commit()  # Release the lock before calling VNPAY.
        result = vnpay.query_payment(payment)
        db.expire_all()
        if result:
            reply = apply_result(db, result)
            if reply["RspCode"] not in {"00", "02"}:
                db.rollback()
        db.refresh(payment)
    return response(payment, request)
