"""Dữ liệu mẫu: 6 tài khoản, 25 chỗ ở, 8 đánh giá, 3 đơn demo (giống bản SQLite 9)."""
from datetime import datetime

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from . import models as m
from .rules import add_days
from .security import hash_password

# (tên, địa điểm, danh mục, loại, giá, phòng ngủ, giường, phòng tắm, khách tối đa, ảnh, mô tả, tiện nghi, điểm)
LISTINGS = [
    ("Nhà trên cây Balian", "Bali, Indonesia, Asia", "Beach", "Entire place", 20, 1, 1, 1, 2, "room1",
     "Biệt thự Bali yên tĩnh, cách biển vài phút đi bộ, có hồ bơi và vườn nhiệt đới.", "Wifi,Kitchen,Pool,Garden", 4.5),
    ("Căn hộ ở Omaha", "Omaha, USA", "Beach", "Entire place", 20, 1, 1, 1, 2, "room2",
     "Căn hộ sáng sủa, đầy đủ tiện nghi, gần bờ hồ.", "Wifi,Kitchen,Washer", 5.0),
    ("Căn hộ ở San Jose", "San Jose, USA", "Beach", "Private room", 28, 1, 1, 1, 2, "room3",
     "Phòng riêng gần trung tâm, có phòng tắm riêng.", "Wifi,Iron,Hair dryer", 5.0),
    ("Biệt thự ven biển", "Phuket, Thailand, Asia", "Beach", "Entire place", 120, 3, 4, 2, 6, "room1",
     "Villa sát biển với hồ bơi riêng, phù hợp gia đình đông người.", "Wifi,Kitchen,Pool,Gym,Garden", 4.7),
    ("Bungalow bên biển", "Nha Trang, Vietnam, Asia", "Beach", "Private room", 35, 1, 1, 1, 2, "room2",
     "Bungalow nhỏ cách biển 50 mét, có ban công nhìn ra biển.", "Wifi,Outdoor space,Hair dryer", 4.4),
    ("Studio Riviera", "Nice, France, Europe", "Beach", "Entire place", 95, 1, 1, 1, 2, "room3",
     "Studio hiện đại gần bãi biển và khu phố cổ.", "Wifi,Kitchen,Washer,Iron", 4.6),
    ("Nhà gỗ trên núi", "Alps, Switzerland, Europe", "Mountain", "Entire place", 55, 2, 3, 1, 4, "room4",
     "Nhà gỗ trên núi, có lò sưởi và view dãy Alps.", "Wifi,Kitchen,Fireplace", 4.8),
    ("Chalet có lò sưởi", "Chamonix, France, Europe", "Mountain", "Entire place", 140, 3, 5, 2, 8, "room4",
     "Chalet rộng rãi gần khu trượt tuyết, có phòng xông hơi.", "Wifi,Kitchen,Fireplace,Washer,Gym", 4.9),
    ("Homestay vùng cao", "Sapa, Vietnam, Asia", "Mountain", "Private room", 18, 1, 2, 1, 3, "room5",
     "Homestay của người dân bản địa, ngắm ruộng bậc thang.", "Wifi,Garden,Outdoor space", 4.3),
    ("Nhà nghỉ đồi chè", "Da Lat, Vietnam, Asia", "Mountain", "Entire place", 45, 2, 2, 1, 4, "room2",
     "Nhà gỗ giữa đồi chè, không khí mát mẻ quanh năm.", "Wifi,Kitchen,Garden,BBQ", 4.6),
    ("Phòng tập thể ở Innsbruck", "Innsbruck, Austria, Europe", "Mountain", "Dormitory", 15, 1, 6, 2, 6, "room5",
     "Phòng tập thể sạch sẽ cho người đi bộ đường dài.", "Wifi,Kitchen,Washer", 4.0),
    ("Lều trong rừng", "Da Lat, Vietnam, Asia", "Camping", "Dormitory", 12, 1, 4, 1, 4, "room5",
     "Khu cắm trại trong rừng thông, có sẵn lều và túi ngủ.", "Outdoor space,BBQ", 4.2),
    ("Trại bên hồ", "Lake Bled, Slovenia, Europe", "Camping", "Private room", 30, 1, 2, 1, 2, "room4",
     "Lều cao cấp bên hồ, có thuyền kayak miễn phí.", "Outdoor space,BBQ,Kayak", 4.5),
    ("Lều vòm giữa rừng thông", "Da Lat, Vietnam, Asia", "Camping", "Entire place", 60, 1, 1, 1, 2, "room3",
     "Lều vòm trong suốt giữa rừng thông, ngắm sao ban đêm.", "Wifi,Hair dryer,Outdoor space", 4.8),
    ("Trại sa mạc", "Wadi Rum, Jordan, Asia", "Camping", "Dormitory", 25, 1, 4, 1, 6, "room1",
     "Trại sa mạc kiểu Bedouin, có bữa tối quanh lửa trại.", "Outdoor space,BBQ", 4.1),
    ("Homestay phố cổ Hội An", "Hoi An, Vietnam, Asia", "Beach", "Private room", 28, 1, 1, 1, 2, "room2",
     "Phòng nhỏ trong ngôi nhà cổ, đi bộ 10 phút ra phố đèn lồng và bãi biển An Bàng.", "Wifi,Garden,Hair dryer", 4.7),
    ("Villa nhìn vịnh Hạ Long", "Ha Long, Vietnam, Asia", "Beach", "Entire place", 85, 3, 4, 2, 6, "room4",
     "Villa có hồ bơi nhìn thẳng ra vịnh, thích hợp cho gia đình hoặc nhóm bạn.", "Wifi,Kitchen,Pool,BBQ", 4.8),
    ("Bungalow Phú Quốc", "Phu Quoc, Vietnam, Asia", "Beach", "Private room", 50, 1, 1, 1, 3, "room1",
     "Bungalow gỗ giữa vườn dừa, cách bãi Sao 5 phút đi xe.", "Wifi,Outdoor space,Kayak", 4.5),
    ("Nhà sàn Hà Giang", "Ha Giang, Vietnam, Asia", "Mountain", "Entire place", 22, 2, 3, 1, 6, "room5",
     "Nhà sàn của người Tày bên đường lên cao nguyên đá, có bếp củi và vườn rau.", "Wifi,Kitchen,Fireplace,Garden", 4.6),
    ("Lều đồi chè Mộc Châu", "Moc Chau, Vietnam, Asia", "Camping", "Entire place", 14, 1, 2, 1, 4, "room3",
     "Lều dựng sẵn giữa đồi chè, buổi sáng có sương và mây dưới chân.", "Outdoor space,BBQ", 4.4),
    ("Lều Sahara Merzouga", "Merzouga, Morocco, Africa", "Camping", "Entire place", 40, 1, 2, 1, 4, "room3",
     "Cưỡi lạc đà vào đêm, ngủ lều giữa đồi cát và ngắm sao sa mạc.", "Outdoor space,BBQ", 4.8),
    ("Lều safari Maasai Mara", "Maasai Mara, Kenya, Africa", "Camping", "Entire place", 95, 1, 2, 1, 4, "room3",
     "Lều sang trọng bên thảo nguyên, buổi sáng có đoàn linh dương đi ngang.", "Wifi,Outdoor space,BBQ", 4.9),
    ("Biệt thự Cape Town", "Cape Town, South Africa, Africa", "Beach", "Entire place", 110, 3, 4, 3, 6, "room4",
     "Biệt thự nhìn ra Đại Tây Dương, có hồ bơi và sân thượng ngắm hoàng hôn.", "Wifi,Kitchen,Pool,Washer", 4.7),
    ("Nhà gỗ Drakensberg", "Drakensberg, South Africa, Africa", "Mountain", "Entire place", 45, 2, 3, 1, 5, "room5",
     "Nhà gỗ dưới chân dãy Drakensberg, có lò sưởi và đường mòn đi bộ ngay cửa.", "Wifi,Kitchen,Fireplace", 4.5),
    ("Bungalow Zanzibar", "Zanzibar, Tanzania, Africa", "Beach", "Private room", 60, 1, 1, 1, 2, "room2",
     "Bungalow trên bãi cát trắng, nước biển xanh ngọc và hải sản nướng mỗi tối.", "Wifi,Outdoor space,Kayak", 4.6),
]

# Chỗ ở thêm cho loại Thành phố / Nông thôn (cùng thứ tự cột với LISTINGS)
EXTRA_LISTINGS = [
    ("Căn hộ Hồ Gươm", "Ha Noi, Vietnam, Asia", "City", "Entire place", 38, 1, 1, 1, 2, "room2",
     "Căn hộ nhỏ gần Hồ Gươm, đi bộ ra phố cổ và quán cà phê.", "Wifi,Kitchen,Washer", 4.7),
    ("Studio Quận 1", "Ho Chi Minh City, Vietnam, Asia", "City", "Entire place", 42, 1, 1, 1, 2, "room3",
     "Studio trung tâm Sài Gòn, gần chợ Bến Thành, có phòng tập chung.", "Wifi,Kitchen,Gym", 4.6),
    ("Phòng riêng sông Hàn", "Da Nang, Vietnam, Asia", "City", "Private room", 24, 1, 1, 1, 2, "room1",
     "Phòng riêng trong nhà phố, vài phút ra cầu Rồng.", "Wifi,Hair dryer,Iron", 4.5),
    ("Nhà vườn Cần Thơ", "Can Tho, Vietnam, Asia", "Rural", "Entire place", 30, 2, 3, 1, 5, "room4",
     "Nhà vườn bên rạch, có xuồng đi chợ nổi và vườn trái cây.", "Wifi,Kitchen,Garden,BBQ", 4.6),
    ("Homestay làng quê Ninh Bình", "Ninh Binh, Vietnam, Asia", "Rural", "Private room", 20, 1, 2, 1, 3, "room5",
     "Phòng trong nhà dân giữa đồng lúa và núi đá vôi, có xe đạp.", "Wifi,Garden,Outdoor space", 4.8),
    ("Nông trại Bến Tre", "Ben Tre, Vietnam, Asia", "Rural", "Entire place", 26, 2, 2, 1, 4, "room1",
     "Nhà trong vườn dừa, thử làm kẹo dừa cùng chủ nhà.", "Wifi,Kitchen,Garden", 4.5),
]

# (email của người viết, số thứ tự chỗ ở 1..25, sao, nội dung, thời điểm)
REVIEWS = [
    ("john@gmail.com", 1, 4, "Chúng tôi rất thích ngôi nhà xinh xắn này! Có đầy đủ mọi tiện nghi cần thiết.", "2025-01-10 09:00"),
    ("jennifer@gmail.com", 1, 3, "Vị trí thuận tiện nhưng chúng tôi hơi thất vọng về độ sạch sẽ.", "2025-01-12 15:30"),
    ("elizabeth@gmail.com", 1, 5, "Ảnh chụp không thể hiện hết vẻ đẹp của căn nhà, ngoài đời đẹp tuyệt vời.", "2025-01-20 11:20"),
    ("john@gmail.com", 2, 5, "Căn hộ sạch sẽ, chủ nhà thân thiện.", "2025-02-02 08:10"),
    ("elizabeth@gmail.com", 4, 5, "Căn nhà hoàn hảo cho kỳ nghỉ gia đình! Bọn trẻ rất thích hồ bơi.", "2025-02-15 18:45"),
    ("jennifer@gmail.com", 7, 5, "Nhà gỗ ấm cúng, lò sưởi thật tuyệt vào những đêm lạnh.", "2025-03-01 20:00"),
    ("john@gmail.com", 8, 5, "Chalet tuyệt vời, rất gần cáp treo trượt tuyết.", "2025-03-05 10:00"),
    ("elizabeth@gmail.com", 14, 4, "Ngắm sao rất đẹp, hơi lạnh về đêm.", "2025-03-10 07:30"),
]


def recalc_rating(db: Session, listing_id: int):
    """Điểm = trung bình các review thật (1 chữ số); chưa có review thì giữ điểm mẫu."""
    avg, cnt = db.execute(select(func.avg(m.Review.rating), func.count(m.Review.id))
                          .where(m.Review.listing_id == listing_id)).one()
    if cnt:
        db.get(m.Listing, listing_id).rating = round(float(avg), 1)


def seed(db: Session):
    def user(email, name, pw, role="GUEST", phone=""):
        u = m.User(email=email, name=name, password_hash=hash_password(pw), role=role, phone=phone)
        db.add(u)
        db.flush()
        return u

    demo = user("demo@gmail.com", "Demo User", "1234")
    john = user("john@gmail.com", "John King", "1234", "HOST", "0901234567")
    jen = user("jennifer@gmail.com", "Jennifer Harris", "1234", phone="0912345678")
    eli = user("elizabeth@gmail.com", "Elizabeth Lopez", "1234")
    user("admin@gmail.com", "Quản trị viên", "admin123", "ADMIN")
    by_email = {u.email: u for u in (demo, john, jen, eli)}

    ids = []
    for r in LISTINGS:
        l = m.Listing(host_id=john.id, name=r[0], location=r[1], category=r[2], type=r[3], price=r[4],
                      bedrooms=r[5], beds=r[6], baths=r[7], guests_max=r[8], image=r[9],
                      description=r[10], amenities=r[11], rating=r[12])
        if r[0] == "Nhà trên cây Balian":      # chính sách huỷ riêng, tính theo múi giờ Bali
            l.policy_version, l.policy_zone = "local-bali-demo-v2", "Asia/Makassar"
        db.add(l)
        db.flush()
        ids.append(l.id)

    for email, n, stars, text, at in REVIEWS:
        db.add(m.Review(user_id=by_email[email].id, listing_id=ids[n - 1], rating=stars, content=text,
                        created_at=datetime.strptime(at, "%Y-%m-%d %H:%M")))
    db.flush()
    for i in ids:
        recalc_rating(db, i)

    # 3 đơn mẫu của tài khoản demo (ngày tính theo hôm nay)
    db.add(m.Booking(user_id=demo.id, listing_id=ids[6], check_in=add_days(-20), check_out=add_days(-17),
                     guests=2, total=175, status="COMPLETED", ref_code="00000072697001"))
    db.add(m.Booking(user_id=demo.id, listing_id=ids[0], check_in=add_days(10), check_out=add_days(13),
                     guests=2, total=70, status="PAID", ref_code="00000072697002"))
    db.add(m.Booking(user_id=demo.id, listing_id=ids[3], check_in=add_days(30), check_out=add_days(32),
                     guests=4, total=250, status="CANCELLED", ref_code="00000072697003", refund=250))
    for title, content in (("Chào mừng đến với Traveling", "Tài khoản demo đã sẵn sàng. Hãy thử đặt phòng!"),
                           ("Đặt phòng thành công", "Nhà gỗ trên núi, mã 00000072697001"),
                           ("Đặt phòng thành công", "Nhà trên cây Balian, mã 00000072697002")):
        db.add(m.Notification(user_id=demo.id, title=title, content=content))

    db.add(m.HostRequest(user_id=john.id, full_name="John King", phone="0901234567", address="Bali, Indonesia",
                         description="Cho thuê các chỗ ở ven biển và vùng núi.", status="APPROVED"))
    db.add(m.HostRequest(user_id=jen.id, full_name="Jennifer Harris", phone="0912345678", address="Đà Lạt, Việt Nam",
                         description="Có 2 căn nhà gỗ muốn cho khách thuê dài ngày.", status="PENDING"))
    db.commit()


def add_extra_listings(db: Session):
    """CSDL đã có dữ liệu vẫn nhận thêm chỗ ở mới; trùng tên thì bỏ qua."""
    host = db.scalar(select(m.User).where(m.User.email == "john@gmail.com"))
    if host is None:
        return
    for r in EXTRA_LISTINGS:
        if db.scalar(select(m.Listing.id).where(m.Listing.name == r[0])) is None:
            db.add(m.Listing(host_id=host.id, name=r[0], location=r[1], category=r[2], type=r[3], price=r[4],
                             bedrooms=r[5], beds=r[6], baths=r[7], guests_max=r[8], image=r[9],
                             description=r[10], amenities=r[11], rating=r[12]))
    db.commit()
