"""VNPAY PAY 2.1.0 in the Sandbox environment."""
from datetime import timezone
import hashlib
import hmac
from urllib.parse import urlencode, urlsplit
from uuid import uuid4
from zoneinfo import ZoneInfo

import httpx

from .config import settings
from .models import VnpayPayment


CHECKOUT_URL = "https://sandbox.vnpayment.vn/paymentv2/vpcpay.html"
QUERY_URL = "https://sandbox.vnpayment.vn/merchant_webapi/api/transaction"
CALLBACK_PATH = "/api/v1/payments/vnpay"
VIETNAM = ZoneInfo("Asia/Ho_Chi_Minh")
QUERY_RESPONSE_FIELDS = (
    "ResponseId", "Command", "ResponseCode", "Message", "TmnCode", "TxnRef", "Amount",
    "BankCode", "PayDate", "TransactionNo", "TransactionType", "TransactionStatus",
    "OrderInfo", "PromotionCode", "PromotionAmount",
)


def enabled() -> bool:
    url = urlsplit(settings.vnpay_public_base_url)
    return bool(settings.vnpay_tmn_code and settings.vnpay_hash_secret and url.scheme == "https"
                and url.hostname and not url.username and not url.password and not url.query and not url.fragment)


def encoded(params: dict[str, str]) -> str:
    return urlencode(sorted(params.items()))


def signature(params: dict[str, str]) -> str:
    return digest(encoded(params))


def digest(data: str) -> str:
    return hmac.new(settings.vnpay_hash_secret.encode(), data.encode(), hashlib.sha512).hexdigest()


def matches_digest(given: str, expected: str) -> bool:
    return len(given) == 128 and given.isascii() and hmac.compare_digest(expected, given.lower())


def valid_signature(params: dict[str, str]) -> bool:
    given = params.get("vnp_SecureHash", "")
    signed = {key: value for key, value in params.items()
              if key.startswith("vnp_") and key not in {"vnp_SecureHash", "vnp_SecureHashType"}}
    return matches_digest(given, signature(signed))


def gateway_time(value) -> str:
    return value.replace(tzinfo=timezone.utc).astimezone(VIETNAM).strftime("%Y%m%d%H%M%S")


def checkout_url(payment: VnpayPayment, ip: str) -> str:
    params = {
        "vnp_Version": "2.1.0",
        "vnp_Command": "pay",
        "vnp_TmnCode": settings.vnpay_tmn_code,
        "vnp_Amount": str(payment.amount_minor),
        "vnp_CreateDate": gateway_time(payment.created_at),
        "vnp_ExpireDate": gateway_time(payment.expires_at),
        "vnp_CurrCode": "VND",
        "vnp_IpAddr": ip,
        "vnp_Locale": "vn",
        "vnp_OrderInfo": f"Thanh toan dat cho {payment.reference}",
        "vnp_OrderType": "other",
        "vnp_ReturnUrl": settings.vnpay_public_base_url.rstrip("/") + CALLBACK_PATH + "/return",
        "vnp_TxnRef": payment.reference,
    }
    return f"{CHECKOUT_URL}?{encoded(params)}&vnp_SecureHash={signature(params)}"


def query_payment(payment: VnpayPayment) -> dict[str, str] | None:
    params = {
        "vnp_RequestId": uuid4().hex,
        "vnp_Version": "2.1.0",
        "vnp_Command": "querydr",
        "vnp_TmnCode": settings.vnpay_tmn_code,
        "vnp_TxnRef": payment.reference,
        "vnp_TransactionDate": gateway_time(payment.created_at),
        "vnp_CreateDate": gateway_time(payment.now()),
        "vnp_IpAddr": settings.vnpay_server_ip,
        "vnp_OrderInfo": f"Kiem tra giao dich {payment.reference}",
    }
    checksum = digest("|".join(params.values()))
    try:
        reply = httpx.post(QUERY_URL, json={**params, "vnp_SecureHash": checksum}, timeout=5.0)
        reply.raise_for_status()
        body = reply.json()
    except (httpx.HTTPError, ValueError):
        return None
    if not isinstance(body, dict):
        return None
    fields = {key: str(value) if value is not None else "" for key, value in body.items()}
    signed_data = "|".join(fields.get(f"vnp_{field}", "") for field in QUERY_RESPONSE_FIELDS)
    if (not matches_digest(fields.get("vnp_SecureHash", ""), digest(signed_data))
            or fields.get("vnp_Command") != "querydr" or fields.get("vnp_TxnRef") != payment.reference
            or fields.get("vnp_TmnCode") != settings.vnpay_tmn_code
            or fields.get("vnp_TransactionType") != "01" or fields.get("vnp_ResponseCode") != "00"
            or fields.get("vnp_TransactionStatus") != "00"):
        return None
    return fields
