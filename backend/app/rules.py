"""Quy tắc nghiệp vụ thuần Python (không chạm CSDL) — port từ PricingUtil, HostUtil, AuthUtil, ViText."""
import re
import unicodedata
from datetime import date, timedelta

MAX_NIGHTS = 30          # một đơn tối đa 30 đêm
MAX_DAYS_AHEAD = 365     # chỉ nhận ngày trong vòng 1 năm tới
MAX_BLOCK_DAYS = 90      # một lần chặn lịch tối đa 90 ngày
EXTRA_FEES = 10          # phí phụ cố định
GMAIL = re.compile(r"[a-z0-9._+-]{3,64}@gmail\.com")


def today() -> date:
    return date.today()


def normalize_email(email: str | None) -> str:
    return (email or "").strip().lower()


def is_valid_email(email: str | None) -> bool:
    return bool(GMAIL.fullmatch(normalize_email(email)))


def is_valid_name(name: str | None) -> bool:
    return name is not None and 2 <= len(name.strip()) <= 50


def is_valid_password(pw: str | None) -> bool:
    return pw is not None and len(pw) >= 4


def total(price_per_night: int, nights: int) -> float:
    return float(price_per_night) * nights + EXTRA_FEES


def refund(total_amount: float, days_before: int) -> float:
    """Huỷ trước >=3 ngày hoàn 100%, 1-2 ngày hoàn 50%, sát ngày không hoàn."""
    if days_before >= 3:
        return total_amount
    if days_before >= 1:
        return total_amount * 0.5
    return 0.0


def money(amount: float) -> str:
    return f"${int(amount)}" if amount == int(amount) else f"${amount:.2f}"


def nights(check_in: date, check_out: date) -> int:
    return (check_out - check_in).days


def is_valid_stay(check_in: date, check_out: date, now: date) -> bool:
    n = nights(check_in, check_out)
    return (check_in < check_out and check_in >= now and 1 <= n <= MAX_NIGHTS
            and nights(now, check_out) <= MAX_DAYS_AHEAD)


def is_valid_block(date_from: date, date_to: date, now: date) -> bool:
    return (date_from < date_to and date_from >= now
            and nights(date_from, date_to) <= MAX_BLOCK_DAYS
            and nights(now, date_to) <= MAX_DAYS_AHEAD)


def length_between(s: str | None, lo: int, hi: int) -> bool:
    return s is not None and lo <= len(s.strip()) <= hi


def is_valid_phone(p: str | None) -> bool:
    return p is not None and re.fullmatch(r"0\d{9}", p.strip()) is not None


def strip_accents(s: str) -> str:
    s = s.replace("đ", "d").replace("Đ", "D")
    return "".join(c for c in unicodedata.normalize("NFD", s) if unicodedata.category(c) != "Mn")


def add_days(n: int) -> date:
    return today() + timedelta(days=n)
