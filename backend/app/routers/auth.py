"""Đăng ký / đăng nhập Gmail + OTP, quên mật khẩu, Google, hồ sơ."""
import re
import secrets
import time
from datetime import timedelta

import httpx
from fastapi import APIRouter, Depends, Request
from pydantic import BaseModel
from sqlalchemy import func, select
from sqlalchemy.orm import Session

from .. import cache, mailer, netutil
from .. import models as m
from .. import rules
from ..config import settings
from ..db import get_db
from ..deps import current_user, fail, user_json
from ..security import hash_otp, hash_password, make_token, verify_password

router = APIRouter(prefix="/auth", tags=["auth"])


class OtpIn(BaseModel):
    email: str
    purpose: str            # REGISTER | RESET


class RegisterIn(BaseModel):
    email: str
    name: str
    password: str
    otp: str


class LoginIn(BaseModel):
    email: str
    password: str


class ResetIn(BaseModel):
    email: str
    otp: str
    newPassword: str


class GoogleIn(BaseModel):
    idToken: str = ""


def _find(db: Session, email: str) -> m.User | None:
    return db.scalar(select(m.User).where(m.User.email == rules.normalize_email(email)))


def _check_otp(db: Session, email: str, purpose: str, code: str):
    o = db.scalar(select(m.OtpCode).where(m.OtpCode.email == email, m.OtpCode.purpose == purpose,
                                          m.OtpCode.used.is_(False)).order_by(m.OtpCode.id.desc()).limit(1))
    if o is None or o.expires_at < m.now():
        fail(400, "Mã OTP đã hết hạn, hãy gửi lại")
    if o.tries >= settings.otp_max_tries:
        fail(429, "Nhập sai quá nhiều lần, hãy gửi lại mã")
    if hash_otp(email, code) != o.code_hash:
        o.tries += 1
        db.commit()
        fail(400, "Mã OTP không đúng")
    o.used = True
    db.commit()


def _auth_response(u: m.User) -> dict:
    return {"token": make_token(u.id), "user": user_json(u)}


@router.post("/otp/send")
def send_otp(body: OtpIn, db: Session = Depends(get_db)):
    email = rules.normalize_email(body.email)
    if not rules.is_valid_email(email):
        fail(400, "Chỉ nhận địa chỉ @gmail.com")
    exists = _find(db, email) is not None
    if body.purpose == "REGISTER" and exists:
        fail(409, "Email này đã có tài khoản")
    if body.purpose == "RESET" and not exists:
        fail(404, "Email này chưa đăng ký")
    if body.purpose not in ("REGISTER", "RESET"):
        fail(400, "purpose không hợp lệ")
    # chặn xin mã liên tục để dò OTP
    recent = (m.OtpCode.email == email, m.OtpCode.purpose == body.purpose)
    ttl = timedelta(minutes=settings.otp_minutes)
    last = db.scalar(select(func.max(m.OtpCode.expires_at)).where(*recent))
    if last and m.now() < last - ttl + timedelta(seconds=settings.otp_resend_seconds):
        fail(429, "Vui lòng chờ một phút rồi xin mã mới")
    hour_count = db.scalar(select(func.count()).select_from(m.OtpCode).where(
        *recent, m.OtpCode.expires_at > m.now() - timedelta(hours=1) + ttl))
    if hour_count >= settings.otp_max_per_hour:
        fail(429, "Bạn đã xin mã quá nhiều lần, hãy thử lại sau")
    code = f"{secrets.randbelow(1_000_000):06d}"
    db.add(m.OtpCode(email=email, purpose=body.purpose, code_hash=hash_otp(email, code),
                     expires_at=m.now() + timedelta(minutes=settings.otp_minutes)))
    if mailer.is_configured():
        try:
            mailer.send_otp_email(email, code, body.purpose)
        except mailer.MailError as e:
            db.rollback()                                 # không lưu mã nếu mail không đi, khỏi tốn lượt xin
            print(f"[OTP] gửi mail thất bại ({e})")
            fail(502, "Không gửi được email, hãy thử lại sau")
        db.commit()
    else:
        db.commit()
        print(f"[OTP] {email} {body.purpose}: {code}")   # chưa cấu hình SMTP: in ra log server
    return {"sent": True, **({"devOtp": code} if settings.otp_dev_echo else {})}


@router.post("/register")
def register(body: RegisterIn, db: Session = Depends(get_db)):
    email = rules.normalize_email(body.email)
    if not (rules.is_valid_email(email) and rules.is_valid_name(body.name) and rules.is_valid_password(body.password)):
        fail(400, "Thông tin đăng ký không hợp lệ")
    if _find(db, email):
        fail(409, "Email này đã có tài khoản")
    _check_otp(db, email, "REGISTER", body.otp)
    u = m.User(email=email, name=body.name.strip(), password_hash=hash_password(body.password))   # đăng ký xong vào thẳng trang chủ
    db.add(u)
    db.commit()
    return _auth_response(u)


@router.post("/login")
def login(body: LoginIn, request: Request, db: Session = Depends(get_db)):
    email = rules.normalize_email(body.email)
    client_ip = netutil.client_ip(request)
    rl_key = f"rl:login:{email}:{client_ip}"
    if not cache.fixed_window_allow(rl_key, settings.login_max_attempts, settings.login_window_seconds):
        fail(429, "Bạn đã thử đăng nhập quá nhiều lần, vui lòng thử lại sau ít phút")
    u = _find(db, email)
    if u is None or not verify_password(body.password, u.password_hash):
        fail(401, "Sai email hoặc mật khẩu")
    if u.locked:
        fail(403, "Tài khoản đã bị khoá")
    cache.fixed_window_reset(rl_key)
    return _auth_response(u)


@router.post("/reset")
def reset(body: ResetIn, db: Session = Depends(get_db)):
    email = rules.normalize_email(body.email)
    u = _find(db, email)
    if u is None:
        fail(404, "Email này chưa đăng ký")
    if not rules.is_valid_password(body.newPassword):
        fail(400, "Mật khẩu tối thiểu 4 ký tự")
    _check_otp(db, email, "RESET", body.otp)
    u.password_hash = hash_password(body.newPassword)
    db.commit()
    cache.set_revoked_before(u.id, int(time.time() * 1000), settings.jwt_days * 86400)
    return {"ok": True}


def _verify_google(id_token: str) -> tuple[str, str]:
    try:        # httpx dùng bộ chứng chỉ certifi; urllib trên Python của macOS hay lỗi CERTIFICATE_VERIFY_FAILED
        r = httpx.get("https://oauth2.googleapis.com/tokeninfo", params={"id_token": id_token}, timeout=8)
        r.raise_for_status()
        info = r.json()
    except Exception as e:
        print(f"[GOOGLE] không xác minh được token: {type(e).__name__}")   # không in token
        fail(401, "Không xác minh được tài khoản Google")
    if info.get("aud") != settings.google_client_id or info.get("email_verified") not in ("true", True):
        fail(401, "Token Google không hợp lệ")
    return info["email"], info.get("name", "")


@router.post("/google")
def google(body: GoogleIn, db: Session = Depends(get_db)):
    email, name = _verify_google(body.idToken)       # chỉ tin email do Google xác nhận
    email = rules.normalize_email(email)
    if not rules.is_valid_email(email):
        fail(400, "Chỉ nhận địa chỉ @gmail.com")
    u = _find(db, email)
    if u is None:
        u = m.User(email=email, name=(name or email.split("@")[0])[:50], password_hash=hash_password(
            secrets.token_hex(16)))
        db.add(u)
        db.commit()
    if u.locked:
        fail(403, "Tài khoản đã bị khoá")
    return _auth_response(u)


class ProfileIn(BaseModel):
    name: str


class ProfileEditIn(BaseModel):
    name: str | None = None
    contactEmail: str | None = None
    avatar: str | None = None          # base64; "" = xoá ảnh; None = giữ nguyên
    previousAvatarHash: str | None = None
    phone: str | None = None           # "" = xoá; chỉ là thông tin liên hệ, không dùng để đăng nhập


@router.get("/me")
def me(u: m.User = Depends(current_user)):
    return user_json(u)


@router.get("/me/avatar")
def my_avatar(u: m.User = Depends(current_user)):
    cache_key = f"cache:avatar:{u.id}"
    cached = cache.cache_get_json(cache_key)
    if cached is not None:
        return cached
    res = {"avatar": u.avatar or ""}
    cache.cache_set_json(cache_key, res, 3600)
    return res


@router.put("/me/profile")
def edit_profile(body: ProfileEditIn, u: m.User = Depends(current_user), db: Session = Depends(get_db)):
    """Sửa tên, email liên hệ, số điện thoại, ảnh đại diện. Trường nào None thì giữ nguyên."""
    if body.name is not None:
        name = " ".join(body.name.split())
        if not 2 <= len(name) <= 80:
            fail(400, "Tên từ 2 đến 80 ký tự")
        u.name = name
    if body.contactEmail is not None:
        e = body.contactEmail.strip()
        if e and not re.fullmatch(r"[^@\s]+@[^@\s]+\.[^@\s]+", e):
            fail(400, "Email không hợp lệ")
        u.contact_email = e
    if body.phone is not None:
        phone = body.phone.strip()
        if phone and not rules.is_valid_phone(phone):
            fail(400, "Số điện thoại gồm 10 chữ số, bắt đầu bằng 0")
        u.phone = phone
    if body.avatar is not None:
        if len(body.avatar) > 2_800_000:            # ~2 MB ảnh sau khi mã hoá base64
            fail(413, "Ảnh quá lớn")
        u.avatar = body.avatar
        cache.cache_delete(f"cache:avatar:{u.id}")
    if u.name and u.contact_email and u.phone:     # đủ họ tên, Gmail, SĐT thì được dùng app
        u.needs_profile = False
    db.commit()
    return user_json(u)


@router.put("/me")
def update_me(body: ProfileIn, u: m.User = Depends(current_user), db: Session = Depends(get_db)):
    if not rules.is_valid_name(body.name):
        fail(400, "Tên 2-50 ký tự")
    u.name = body.name.strip()
    db.commit()
    return user_json(u)
