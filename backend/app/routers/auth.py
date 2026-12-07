"""Đăng ký / đăng nhập Gmail + OTP, quên mật khẩu, Google, hồ sơ."""
import json
import re
import random
import urllib.parse
import urllib.request
from datetime import timedelta

from fastapi import APIRouter, Depends
from pydantic import BaseModel
from sqlalchemy import select
from sqlalchemy.orm import Session

from .. import models as m
from .. import rules
from ..config import settings
from ..db import get_db
from ..deps import current_user, fail, user_json
from ..security import hash_otp, hash_password, make_token, verify_password

router = APIRouter(prefix="/auth", tags=["auth"])
DEMO_MOBILE = "+12025550101"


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
    email: str = ""         # chỉ dùng khi dev (không đặt GOOGLE_CLIENT_ID)
    name: str = ""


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
    code = str(random.SystemRandom().randint(1000, 9999))
    db.add(m.OtpCode(email=email, purpose=body.purpose, code_hash=hash_otp(email, code),
                     expires_at=m.now() + timedelta(minutes=settings.otp_minutes)))
    db.commit()
    print(f"[OTP] {email} {body.purpose}: {code}")       # chưa có SMTP: in ra log server
    return {"sent": True, **({"devOtp": code} if settings.otp_dev_echo else {})}


@router.post("/register")
def register(body: RegisterIn, db: Session = Depends(get_db)):
    email = rules.normalize_email(body.email)
    if not (rules.is_valid_email(email) and rules.is_valid_name(body.name) and rules.is_valid_password(body.password)):
        fail(400, "Thông tin đăng ký không hợp lệ")
    if _find(db, email):
        fail(409, "Email này đã có tài khoản")
    _check_otp(db, email, "REGISTER", body.otp)
    u = m.User(email=email, name=body.name.strip(), password_hash=hash_password(body.password))
    db.add(u)
    db.commit()
    return _auth_response(u)


@router.post("/login")
def login(body: LoginIn, db: Session = Depends(get_db)):
    u = _find(db, body.email)
    if u is None or not verify_password(body.password, u.password_hash):
        fail(401, "Sai email hoặc mật khẩu")
    if u.locked:
        fail(403, "Tài khoản đã bị khoá")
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
    return {"ok": True}


def _verify_google(id_token: str) -> tuple[str, str]:
    url = "https://oauth2.googleapis.com/tokeninfo?id_token=" + urllib.parse.quote(id_token)
    try:
        with urllib.request.urlopen(url, timeout=8) as r:
            info = json.load(r)
    except Exception:
        fail(401, "Không xác minh được tài khoản Google")
    if info.get("aud") != settings.google_client_id or info.get("email_verified") not in ("true", True):
        fail(401, "Token Google không hợp lệ")
    return info["email"], info.get("name", "")


@router.post("/google")
def google(body: GoogleIn, db: Session = Depends(get_db)):
    if settings.google_client_id:
        email, name = _verify_google(body.idToken)
    else:
        email, name = body.email, body.name          # chế độ dev
    email = rules.normalize_email(email)
    if not rules.is_valid_email(email):
        fail(400, "Chỉ nhận địa chỉ @gmail.com")
    u = _find(db, email)
    if u is None:
        u = m.User(email=email, name=(name or email.split("@")[0])[:50], password_hash=hash_password(
            "".join(random.choices("abcdef0123456789", k=16))))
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


class PhoneIn(BaseModel):
    number: str                          # E.164, chỉ nhận số mẫu của bản demo


@router.get("/me")
def me(u: m.User = Depends(current_user)):
    return user_json(u)


@router.get("/me/avatar")
def my_avatar(u: m.User = Depends(current_user)):
    return {"avatar": u.avatar or ""}


@router.put("/me/profile")
def edit_profile(body: ProfileEditIn, u: m.User = Depends(current_user), db: Session = Depends(get_db)):
    """Sửa tên, email liên hệ, ảnh đại diện. Trường nào None thì giữ nguyên."""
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
    if body.avatar is not None:
        if len(body.avatar) > 2_800_000:            # ~2 MB ảnh sau khi mã hoá base64
            fail(413, "Ảnh quá lớn")
        u.avatar = body.avatar
    db.commit()
    return user_json(u)


@router.post("/phone")
def phone_login(body: PhoneIn, db: Session = Depends(get_db)):
    """Đăng nhập bằng số điện thoại (demo): chỉ số mẫu +12025550101, mã xác thực mô phỏng ở app."""
    if body.number != DEMO_MOBILE:
        fail(400, "Bản demo chỉ nhận số mẫu +12025550101")
    u = db.scalar(select(m.User).where(m.User.demo_mobile == body.number))
    if u is None:
        u = m.User(email=f"phone{body.number[1:]}@demo.local", name="", demo_mobile=body.number,
                   password_hash=hash_password("".join(random.choices("abcdef0123456789", k=16))))
        db.add(u)
        db.commit()
    if u.locked:
        fail(403, "Tài khoản đã bị khoá")
    return _auth_response(u)


@router.put("/me")
def update_me(body: ProfileIn, u: m.User = Depends(current_user), db: Session = Depends(get_db)):
    if not rules.is_valid_name(body.name):
        fail(400, "Tên 2-50 ký tự")
    u.name = body.name.strip()
    db.commit()
    return user_json(u)
