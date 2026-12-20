"""Dữ liệu mẫu cho danh mục chỗ ở tại Việt Nam."""
from secrets import token_urlsafe

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from . import models as m
from .rules import add_days, total
from .security import hash_password

# (tên, địa điểm, danh mục, loại, giá, phòng ngủ, giường, phòng tắm, khách tối đa, ảnh, mô tả, tiện nghi)
LISTINGS = [
    ("Bungalow bên biển", "Nha Trang, Vietnam, Asia", "Beach", "Private room", 35, 1, 1, 1, 2, "room2",
     "Bungalow nhỏ cách biển 50 mét, có ban công nhìn ra biển.", "Wifi,Outdoor space,Hair dryer"),
    ("Homestay vùng cao", "Sapa, Vietnam, Asia", "Mountain", "Private room", 18, 1, 2, 1, 3, "room5",
     "Homestay của người dân bản địa, ngắm ruộng bậc thang.", "Wifi,Garden,Outdoor space"),
    ("Nhà nghỉ đồi chè", "Da Lat, Vietnam, Asia", "Mountain", "Entire place", 45, 2, 2, 1, 4, "room2",
     "Nhà gỗ giữa đồi chè, không khí mát mẻ quanh năm.", "Wifi,Kitchen,Garden,BBQ"),
    ("Lều trong rừng", "Da Lat, Vietnam, Asia", "Camping", "Dormitory", 12, 1, 4, 1, 4, "room5",
     "Khu cắm trại trong rừng thông, có sẵn lều và túi ngủ.", "Outdoor space,BBQ"),
    ("Lều vòm giữa rừng thông", "Da Lat, Vietnam, Asia", "Camping", "Entire place", 60, 1, 1, 1, 2, "room3",
     "Lều vòm trong suốt giữa rừng thông, ngắm sao ban đêm.", "Wifi,Hair dryer,Outdoor space"),
    ("Homestay phố cổ Hội An", "Hoi An, Vietnam, Asia", "Beach", "Private room", 28, 1, 1, 1, 2, "room2",
     "Phòng nhỏ trong ngôi nhà cổ, đi bộ 10 phút ra phố đèn lồng và bãi biển An Bàng.", "Wifi,Garden,Hair dryer"),
    ("Villa nhìn vịnh Hạ Long", "Ha Long, Vietnam, Asia", "Beach", "Entire place", 85, 3, 4, 2, 6, "room4",
     "Villa có hồ bơi nhìn thẳng ra vịnh, thích hợp cho gia đình hoặc nhóm bạn.", "Wifi,Kitchen,Pool,BBQ"),
    ("Bungalow Phú Quốc", "Phu Quoc, Vietnam, Asia", "Beach", "Private room", 50, 1, 1, 1, 3, "room1",
     "Bungalow gỗ giữa vườn dừa, cách bãi Sao 5 phút đi xe.", "Wifi,Outdoor space,Kayak"),
    ("Nhà sàn Hà Giang", "Ha Giang, Vietnam, Asia", "Mountain", "Entire place", 22, 2, 3, 1, 6, "room5",
     "Nhà sàn của người Tày bên đường lên cao nguyên đá, có bếp củi và vườn rau.", "Wifi,Kitchen,Fireplace,Garden"),
    ("Lều đồi chè Mộc Châu", "Moc Chau, Vietnam, Asia", "Camping", "Entire place", 14, 1, 2, 1, 4, "room3",
     "Lều dựng sẵn giữa đồi chè, buổi sáng có sương và mây dưới chân.", "Outdoor space,BBQ"),
]

EXTRA_LISTINGS = [
    ("Căn hộ Hồ Gươm", "Ha Noi, Vietnam, Asia", "City", "Entire place", 38, 1, 1, 1, 2, "room2",
     "Căn hộ nhỏ gần Hồ Gươm, đi bộ ra phố cổ và quán cà phê.", "Wifi,Kitchen,Washer"),
    ("Studio Quận 1", "Ho Chi Minh City, Vietnam, Asia", "City", "Entire place", 42, 1, 1, 1, 2, "room3",
     "Studio trung tâm Sài Gòn, gần chợ Bến Thành, có phòng tập chung.", "Wifi,Kitchen,Gym"),
    ("Phòng riêng sông Hàn", "Da Nang, Vietnam, Asia", "City", "Private room", 24, 1, 1, 1, 2, "room1",
     "Phòng riêng trong nhà phố, vài phút ra cầu Rồng.", "Wifi,Hair dryer,Iron"),
    ("Nhà vườn Cần Thơ", "Can Tho, Vietnam, Asia", "Rural", "Entire place", 30, 2, 3, 1, 5, "room4",
     "Nhà vườn bên rạch, có xuồng đi chợ nổi và vườn trái cây.", "Wifi,Kitchen,Garden,BBQ"),
    ("Homestay làng quê Ninh Bình", "Ninh Binh, Vietnam, Asia", "Rural", "Private room", 20, 1, 2, 1, 3, "room5",
     "Phòng trong nhà dân giữa đồng lúa và núi đá vôi, có xe đạp.", "Wifi,Garden,Outdoor space"),
    ("Nông trại Bến Tre", "Ben Tre, Vietnam, Asia", "Rural", "Entire place", 26, 2, 2, 1, 4, "room1",
     "Nhà trong vườn dừa, thử làm kẹo dừa cùng chủ nhà.", "Wifi,Kitchen,Garden"),
]


def add_listing(db: Session, host_id: int, row) -> m.Listing:
    name, location, category, type_, price, bedrooms, beds, baths, guests, image, description, amenities = row
    listing = m.Listing(host_id=host_id, name=name, location=location, category=category, type=type_,
                        price=price, bedrooms=bedrooms, beds=beds, baths=baths, guests_max=guests,
                        image=image, description=description, amenities=amenities)
    db.add(listing)
    return listing


def add_extra_listings(db: Session, host_id: int):
    """Bổ sung sáu chỗ ở thành phố/nông thôn cho CSDL mẫu cũ."""
    for row in EXTRA_LISTINGS:
        if db.scalar(select(m.Listing.id).where(m.Listing.name == row[0]).limit(1)) is None:
            add_listing(db, host_id, row)


def recalc_rating(db: Session, listing_id: int):
    """Điểm hiển thị là trung bình các đánh giá, làm tròn đến một chữ số."""
    avg = db.scalar(select(func.avg(m.Review.rating)).where(m.Review.listing_id == listing_id))
    db.get(m.Listing, listing_id).rating = round(avg, 1) if avg is not None else 0


def seed(db: Session, demo_password: str | None = None):
    def user(email, name, pw, role="GUEST", phone=""):
        if demo_password is not None:
            pw = demo_password if email == "demo@gmail.com" else token_urlsafe(32)
        u = m.User(email=email, name=name, password_hash=hash_password(pw), role=role, phone=phone)
        db.add(u)
        db.flush()
        return u

    demo = user("demo@gmail.com", "Khách Traveling", "1234")
    john = user("john@gmail.com", "John King", "1234", "HOST", "0901234567")
    jen = user("jennifer@gmail.com", "Jennifer Harris", "1234", phone="0912345678")
    user("elizabeth@gmail.com", "Elizabeth Lopez", "1234")
    user("admin@gmail.com", "Quản trị viên", "admin123", "ADMIN")
    listings = {row[0]: add_listing(db, john.id, row) for row in LISTINGS + EXTRA_LISTINGS}
    db.flush()

    db.add(m.Notification(user_id=demo.id, title="Chào mừng đến với Traveling",
                          content="Tài khoản của bạn đã sẵn sàng. Hãy khám phá các chỗ ở!"))
    for name, start, end, guests, status, ref in (
        ("Nhà nghỉ đồi chè", -20, -17, 2, "COMPLETED", "00000072697001"),
        ("Bungalow bên biển", 10, 13, 2, "PAID", "00000072697002"),
        ("Villa nhìn vịnh Hạ Long", 30, 32, 4, "CANCELLED", "00000072697003"),
    ):
        listing = listings[name]
        amount = total(listing.price, end - start)
        db.add(m.Booking(user_id=demo.id, listing_id=listing.id, check_in=add_days(start), check_out=add_days(end),
                         guests=guests, total=amount, status=status, ref_code=ref,
                         refund=amount if status == "CANCELLED" else 0))
        if status != "CANCELLED":
            db.add(m.Notification(user_id=demo.id, title="Đặt phòng thành công", content=f"{name}, mã {ref}"))

    db.add(m.HostRequest(user_id=john.id, full_name="John King", phone="0901234567", address="Đà Lạt, Việt Nam",
                         description="Cho thuê các chỗ ở ven biển và vùng núi.", status="APPROVED"))
    db.add(m.HostRequest(user_id=jen.id, full_name="Jennifer Harris", phone="0912345678", address="Đà Lạt, Việt Nam",
                         description="Có 2 căn nhà gỗ muốn cho khách thuê dài ngày.", status="PENDING"))
    db.commit()
