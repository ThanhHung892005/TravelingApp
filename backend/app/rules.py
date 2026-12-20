"""Quy tắc nghiệp vụ thuần Python (không chạm CSDL) — port từ PricingUtil, HostUtil, AuthUtil, ViText."""
import math
import re
import unicodedata
from datetime import date, timedelta

MAX_NIGHTS = 30          # một đơn tối đa 30 đêm
MAX_DAYS_AHEAD = 365     # chỉ nhận ngày trong vòng 1 năm tới
MAX_BLOCK_DAYS = 90      # một lần chặn lịch tối đa 90 ngày
FEE_PERCENT = 10         # phí dịch vụ: % tiền phòng
VND_PER_USD = 25000       # cùng tỷ giá cố định với PricingUtil của Android
HOLD_MINUTES = 10        # giữ chỗ lúc đang thanh toán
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
    room = price_per_night * nights
    return room + fee(room)


def fee(room: float) -> float:
    return round(room * FEE_PERCENT) / 100


def refund(total_amount: float, days_before: int) -> float:
    """Huỷ trước >=3 ngày hoàn 100%, 1-2 ngày hoàn 50%, sát ngày không hoàn."""
    if days_before >= 3:
        return total_amount
    if days_before >= 1:
        return total_amount * 0.5
    return 0.0


# Giá trong DB tính theo "USD" nhưng app hiển thị VND theo tỷ giá demo cố định (khớp PricingUtil.VND_PER_USD của app)
VND_PER_USD = 25000

CATEGORY_VI = {"Beach": "Biển", "Mountain": "Núi", "Camping": "Cắm trại", "City": "Thành phố", "Rural": "Nông thôn"}
AMENITY_VI = {"Wifi": "Wifi", "Kitchen": "Bếp", "Pool": "Hồ bơi", "Gym": "Phòng gym", "Outdoor space": "Không gian ngoài trời",
              "Garden": "Vườn", "Washer": "Máy giặt", "Iron": "Bàn ủi", "Hair dryer": "Máy sấy tóc", "Fireplace": "Lò sưởi",
              "BBQ": "Nướng BBQ", "Kayak": "Thuyền kayak", "Dryer": "Máy sấy quần áo", "Bathtub": "Bồn tắm"}
TYPE_VI = {"Entire place": "Nguyên căn", "Private room": "Phòng riêng", "Dormitory": "Phòng tập thể"}


def to_vnd(amount: float) -> int:
    return int(round(float(amount) * VND_PER_USD))


def money(amount: float) -> str:
    """Tiền hiển thị cho người dùng: 1.125.000 ₫"""
    return f"{to_vnd(amount):,}".replace(",", ".") + " ₫"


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


# Tên tiếng Việt của vùng/nước trong cột location, để gõ "Việt Nam", "Mỹ"... vẫn tìm ra
PLACE_VI = [("South Africa", "Nam Phi"), ("Vietnam", "Việt Nam"), ("Thailand", "Thái Lan"), ("France", "Pháp"),
            ("Switzerland", "Thụy Sĩ"), ("Austria", "Áo"), ("Morocco", "Ma-rốc"), ("Asia", "Châu Á"),
            ("Europe", "Châu Âu"), ("Africa", "Châu Phi"), ("USA", "Mỹ")]


def _words(s: str) -> list[str]:
    return re.findall(r"[a-z0-9]+", strip_accents(s).lower())


def text_matches(query: str, name: str, location: str) -> bool:
    """So không dấu, không phân biệt hoa thường/khoảng trắng, khớp từ đầu một từ."""
    needle = "".join(_words(query))
    translated = location
    for en, vi in PLACE_VI:
        translated = translated.replace(en, vi)
    for text in (name, location, translated):
        words = _words(text)
        if needle and any("".join(words[i:]).startswith(needle) for i in range(len(words))):
            return True
    return False


def add_days(n: int) -> date:
    return today() + timedelta(days=n)


# ---------------- Chính sách huỷ theo múi giờ (port từ CancellationPolicy.java) ----------------
# ---------------- Khu vực Việt Nam (app chỉ hiện chỗ ở trong nước) ----------------
# Miền theo tên thành phố trong cột location ("Ha Noi, Vietnam, Asia"); thành phố lạ chỉ hiện ở "Toàn quốc"
VN_REGIONS = {
    "North": ["Ha Noi", "Sapa", "Ha Long", "Ha Giang", "Moc Chau", "Ninh Binh", "Hai Phong", "Cao Bang", "Mai Chau", "Tam Dao"],
    "Central": ["Hoi An", "Da Nang", "Da Lat", "Nha Trang", "Hue", "Quy Nhon", "Phong Nha", "Phan Thiet", "Mui Ne"],
    "South": ["Ho Chi Minh City", "Phu Quoc", "Can Tho", "Ben Tre", "Vung Tau", "Con Dao", "Ca Mau", "Dong Thap"],
}


VIETNAM_LOCATION_PATTERN = r"^[^,]+,\s*(vietnam|việt nam)\s*(,\s*asia\s*)?$"

LOCALITY_NAMES = {
    "ben tre": "Bến Tre",
    "can tho": "Cần Thơ",
    "da lat": "Đà Lạt",
    "da nang": "Đà Nẵng",
    "ha giang": "Hà Giang",
    "ha long": "Hạ Long",
    "ha noi": "Hà Nội",
    "ho chi minh city": "Thành phố Hồ Chí Minh",
    "hoi an": "Hội An",
    "moc chau": "Mộc Châu",
    "ninh binh": "Ninh Bình",
    "phu quoc": "Phú Quốc",
    "sapa": "Sa Pa",
}


def is_vietnam(location: str) -> bool:
    return bool(re.fullmatch(VIETNAM_LOCATION_PATTERN, location or "", re.IGNORECASE))


def locality_name(location: str) -> str:
    if not is_vietnam(location):
        return location
    locality = location.split(",", 1)[0].strip()
    return LOCALITY_NAMES.get(locality.casefold(), locality)


from datetime import datetime, time, timezone  # noqa: E402
from zoneinfo import ZoneInfo  # noqa: E402

POLICY_DEFAULT = "local-demo-v1"
POLICY_BALI = "local-bali-demo-v2"
DEVICE_ZONE = "Asia/Ho_Chi_Minh"     # chỗ ở không có múi giờ riêng: tính theo múi giờ của người dùng (VN)


def policy_zone(zone: str | None) -> ZoneInfo:
    return ZoneInfo(zone or DEVICE_ZONE)


def local_today(zone: str | None, now: datetime | None = None) -> date:
    now = now or datetime.now(timezone.utc)
    return now.astimezone(policy_zone(zone)).date()


def policy_refund(total_amount: float, check_in: date, version: str, zone: str | None,
                  now: datetime | None = None) -> float:
    """Mặc định: hoàn 100% đến hết ngày trước nhận phòng 2 ngày, 50% trước ngày nhận phòng, sau đó 0.
    Bản Bali: hoàn 100% đến 7 ngày trước nhận phòng lúc 15:00, sau đó 50% trước ngày nhận phòng."""
    z = policy_zone(zone)
    now = now or datetime.now(timezone.utc)
    if version == POLICY_BALI:
        full = datetime.combine(check_in - timedelta(days=7), time(15, 0), tzinfo=z)
    else:
        full = datetime.combine(check_in - timedelta(days=2), time(0, 0), tzinfo=z)
    start = datetime.combine(check_in, time(0, 0), tzinfo=z)
    if now < full:
        return total_amount
    return total_amount * 0.5 if now < start else 0.0


def can_cancel(status: str, check_in: date, zone: str | None) -> bool:
    return status == "PAID" and check_in >= local_today(zone)


DEMO_PAYMENT_METHODS = {
    "qr-demo": "Chuyển khoản ngân hàng",
    "momo-demo": "MoMo",
}


# ---------------- Quy tắc tối ưu ngân sách & chia phòng (deterministic cho AI Agent) ----------------
def max_nightly_usd_for_total_budget(total_budget_vnd: int, nights_count: int) -> int:
    """Giá/đêm USD lớn nhất sao cho to_vnd(total(price, nights_count)) <= total_budget_vnd."""
    if total_budget_vnd <= 0 or nights_count <= 0:
        return 0
    approx_usd = int(total_budget_vnd / (VND_PER_USD * nights_count * (1 + FEE_PERCENT / 100))) + 1
    while approx_usd > 0 and to_vnd(total(approx_usd, nights_count)) > total_budget_vnd:
        approx_usd -= 1
    return approx_usd


def max_nightly_usd_for_per_person(budget_per_person_vnd: int, guests: int) -> int:
    """Đổi ngân sách VND/người/đêm sang trần giá/đêm USD nội bộ (làm tròn xuống)."""
    if budget_per_person_vnd <= 0 or guests <= 0:
        return 0
    return (budget_per_person_vnd * guests) // VND_PER_USD


def trip_cost_breakdown_vnd(price_per_night_usd: int, nights_count: int, guests: int = 0) -> dict:
    """Tính sẵn tiền phòng, phí dịch vụ 10%, tổng chuyến đi và chi phí chia đầu người (VND)."""
    n = max(1, nights_count)
    room_usd = price_per_night_usd * n
    fee_usd = fee(room_usd)
    total_usd = room_usd + fee_usd
    total_vnd = to_vnd(total_usd)
    out = {
        "nights": n,
        "nightlyVnd": to_vnd(price_per_night_usd),
        "roomVnd": to_vnd(room_usd),
        "serviceFeeVnd": to_vnd(fee_usd),
        "totalVnd": total_vnd,
    }
    if guests > 0:
        out["perGuestPerNightVnd"] = round(total_vnd / (n * guests))
        out["perGuestTotalVnd"] = round(total_vnd / guests)
    return out


def recommend_room_layout(guests: int, children: int = 0, max_single_unit_capacity: int = 6) -> dict:
    """Tính số phòng ngủ, số giường, số phòng riêng và gợi ý tách căn cho nhóm khách."""
    g = max(1, guests)
    c = max(0, min(children, g - 1))
    adults = g - c
    comfortable_bedrooms = max(1, math.ceil(adults / 2))
    min_bedrooms = max(1, math.ceil(adults / 3))
    min_beds = max(1, math.ceil(adults / 2) + math.ceil(c / 2))
    needs_multiple = g > max_single_unit_capacity
    min_units = math.ceil(g / max_single_unit_capacity) if needs_multiple else 1
    return {
        "guests": g,
        "adults": adults,
        "children": c,
        "minBedrooms": min_bedrooms,
        "comfortableBedrooms": comfortable_bedrooms,
        "minBeds": min_beds,
        "privateRoomsIf2PerRoom": comfortable_bedrooms,
        "needsMultipleUnits": needs_multiple,
        "minUnitsSuggested": min_units,
    }
