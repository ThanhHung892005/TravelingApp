import hashlib
import hmac
from datetime import timedelta
from urllib.parse import parse_qsl, urlencode, urlsplit

import pytest
from app import models as m, vnpay
from app.config import settings
from app.db import SessionLocal
from app.rules import add_days
from tests.conftest import paid


BASE = "/api/v1/payments/vnpay"
SECRET = "fixture-vnpay-signing-secret"


@pytest.fixture
def sandbox(monkeypatch):
    monkeypatch.setattr(settings, "vnpay_tmn_code", "TEST1234")
    monkeypatch.setattr(settings, "vnpay_hash_secret", SECRET)
    monkeypatch.setattr(settings, "vnpay_public_base_url", "https://payments.example.com")


def checkout():
    return paid({"listingId": 2, "checkIn": add_days(20).isoformat(),
                 "checkOut": add_days(22).isoformat(), "guests": 1, "requestKey": "checkout-one"})


def start(client, headers, body):
    result = client.post(BASE, headers=headers, json=body)
    assert result.status_code == 200, result.text
    return result.json()


def signed_result(payment, code="00", **updates):
    params = {"vnp_TmnCode": "TEST1234", "vnp_TxnRef": payment["reference"],
              "vnp_Amount": str(payment["amountVnd"] * 100), "vnp_ResponseCode": code,
              "vnp_TransactionStatus": code, "vnp_TransactionNo": "12345000", **updates}
    encoded = urlencode(sorted(params.items()))
    params["vnp_SecureHash"] = hmac.new(SECRET.encode(), encoded.encode(), hashlib.sha512).hexdigest()
    return params


def test_vnpay_rejects_checkout_without_sandbox_config(client, eli, sandbox, monkeypatch):
    monkeypatch.setattr(settings, "vnpay_hash_secret", "")
    assert client.post(BASE, headers=eli, json=checkout()).status_code == 503


def test_vnpay_creates_booking_only_after_verified_ipn(client, eli, demo, sandbox):
    body = checkout()
    payment = start(client, eli, body)
    path = f"{BASE}/{payment['reference']}"
    assert payment["status"] == "PENDING" and payment["bookingId"] is None
    url = urlsplit(payment["paymentUrl"])
    query = dict(parse_qsl(url.query))
    signature = query.pop("vnp_SecureHash")
    expected = hmac.new(SECRET.encode(), urlencode(sorted(query.items())).encode(), hashlib.sha512).hexdigest()
    assert url.hostname == "sandbox.vnpayment.vn" and signature == expected
    assert query["vnp_ReturnUrl"] == "https://payments.example.com/api/v1/payments/vnpay/return"
    assert payment["amountVnd"] == 990000 and query["vnp_Amount"] == "99000000"
    assert client.get(path, headers=demo).status_code == 404
    assert start(client, eli, body)["reference"] == payment["reference"]
    assert client.delete("/api/v1/holds", headers=eli).status_code == 200
    assert client.post("/api/v1/bookings", headers=demo, json=body).status_code == 409
    assert client.post("/api/v1/bookings", headers=eli, json=body).status_code == 409
    assert client.get("/api/v1/bookings/me", headers=eli).json() == []
    assert client.get(BASE + "/return").status_code == 200
    assert client.get(path, headers=eli).json()["status"] == "PENDING"
    invalid = {**signed_result(payment), "vnp_SecureHash": "0" * 128}
    assert client.get(BASE + "/ipn", params=invalid).json()["RspCode"] == "97"
    wrong_amount = signed_result(payment, vnp_Amount="100")
    assert client.get(BASE + "/ipn", params=wrong_amount).json()["RspCode"] == "04"
    verified = signed_result(payment)
    assert client.get(BASE + "/ipn", params=verified).json()["RspCode"] == "00"
    assert client.get(BASE + "/ipn", params=verified).json()["RspCode"] == "02"
    status = client.get(path, headers=eli).json()
    assert status["status"] == "PAID"
    bookings = client.get("/api/v1/bookings/me", headers=eli).json()
    assert [(b["id"], b["paymentMethod"]) for b in bookings] == [(status["bookingId"], "VNPAY")]
    assert bookings[0]["total"] == body["expectedTotal"]


def test_vnpay_failure_releases_room(client, eli, demo, sandbox):
    body = checkout()
    payment = start(client, eli, body)
    assert client.get(BASE + "/ipn", params=signed_result(payment, "24")).json()["RspCode"] == "00"
    assert client.get(f"{BASE}/{payment['reference']}", headers=eli).json()["status"] == "FAILED"
    assert client.get("/api/v1/bookings/me", headers=eli).json() == []
    assert client.post("/api/v1/bookings", headers=demo, json=body).status_code == 200


def test_vnpay_return_links_only_the_reference_without_confirming_payment(client, eli, sandbox):
    payment = start(client, eli, checkout())
    reference = payment["reference"]
    response = client.get(BASE + "/return", params={
        "vnp_TxnRef": reference, "status": "PAID", "bookingId": "123",
        "vnp_ResponseCode": "00", "vnp_TransactionStatus": "00",
    })
    assert response.status_code == 200
    assert response.headers["Cache-Control"] == "no-store"
    assert f'href="travelingapp://payment/vnpay/{reference}"' in response.text
    assert "Quay lại TravelingApp</a>" in response.text
    assert 'window.location.href = document.getElementById("open-app").href' in response.text
    assert "status=PAID" not in response.text and "bookingId" not in response.text
    assert client.get(f"{BASE}/{reference}", headers=eli).json()["status"] == "PENDING"
    assert client.get("/api/v1/bookings/me", headers=eli).json() == []


@pytest.mark.parametrize("params", [
    {},
    {"vnp_TxnRef": "invalid-reference"},
    [("vnp_TxnRef", "a" * 32), ("vnp_TxnRef", "b" * 32)],
])
def test_vnpay_return_without_a_valid_reference_shows_only_instructions(client, params):
    response = client.get(BASE + "/return", params=params)
    assert response.status_code == 200
    assert "Mở TravelingApp để kiểm tra giao dịch của bạn" in response.text
    assert "travelingapp://" not in response.text


def test_vnpay_late_success_requires_review(client, eli, sandbox):
    payment = start(client, eli, checkout())
    path = f"{BASE}/{payment['reference']}"
    with SessionLocal() as db:
        row = db.get(m.VnpayPayment, payment["reference"])
        row.expires_at = row.now() - timedelta(seconds=1)
        db.commit()
    assert client.get(path, headers=eli).json()["status"] == "EXPIRED"
    assert client.get(BASE + "/ipn", params=signed_result(payment)).json()["RspCode"] == "00"
    assert client.get(path, headers=eli).json()["status"] == "REVIEW"
    assert client.get("/api/v1/bookings/me", headers=eli).json() == []


def test_vnpay_rechecks_gateway_when_ipn_is_delayed(client, eli, sandbox, monkeypatch):
    payment = start(client, eli, checkout())
    path = f"{BASE}/{payment['reference']}"
    requests = []

    def query(url, json, timeout):
        import httpx

        requests.append(json["vnp_TxnRef"])
        result = signed_result(payment, vnp_Command="querydr", vnp_ResponseId="test-result",
                               vnp_TransactionType="01")
        raw = "|".join(result.get(f"vnp_{field}", "") for field in vnpay.QUERY_RESPONSE_FIELDS)
        result["vnp_SecureHash"] = hmac.new(SECRET.encode(), raw.encode(), hashlib.sha512).hexdigest()
        return httpx.Response(200, json=result, request=httpx.Request("POST", url))

    monkeypatch.setattr(vnpay.httpx, "post", query)
    assert client.post(path + "/check", headers=eli).json()["status"] == "PAID"
    assert client.post(path + "/check", headers=eli).json()["status"] == "PAID"
    assert requests == [payment["reference"]]
