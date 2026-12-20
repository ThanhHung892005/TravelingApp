"""Đánh giá hư cấu để minh họa danh mục chỗ ở mẫu tại Việt Nam."""
from datetime import datetime

from sqlalchemy import select
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.orm import Session

from . import models as m
from .rules import VIETNAM_LOCATION_PATTERN
from .seed import recalc_rating

REVIEWERS = ("Minh Anh", "Quang Huy", "Thu Hà", "Bảo Ngọc")

# Mỗi bộ nội dung theo thứ tự người viết ở trên.
REVIEWS = {
    "Bungalow bên biển": (
        (5, "Ban công nhìn ra biển, buổi sáng ngồi uống cà phê nghe sóng rất dễ chịu."),
        (4, "Đi bộ ra bãi tắm nhanh. Phòng gọn, chỗ treo đồ ướt hơi ít."),
        (5, "Chủ nhà cho gửi hành lý sớm, chỉ luôn quán bún cá gần đó."),
        (4, "Giường êm, máy lạnh mát. Cuối tuần ngoài đường hơi đông xe."),
    ),
    "Homestay vùng cao": (
        (5, "Mở cửa buổi sáng thấy ruộng bậc thang phủ sương, rất đẹp."),
        (4, "Chủ nhà nhiệt tình chỉ đường đi bộ. Đoạn cuối hơi dốc khi trời mưa."),
        (4, "Chăn đủ ấm vào ban đêm, nước nóng cần chờ một lúc."),
        (5, "Sân nhìn xuống thung lũng, cả nhà ngồi ngoài đó hết buổi chiều."),
    ),
    "Nhà nghỉ đồi chè": (
        (5, "Căn nhà gỗ sạch sẽ, mở cửa ra là thấy đồi chè."),
        (4, "Bếp đủ nồi để nấu bữa tối. Nên mua đồ ăn trước khi lên đồi."),
        (5, "Sân nướng thoáng, cả nhà ăn tối ngoài trời rất vui."),
        (5, "Buổi sáng yên tĩnh, ngồi trước hiên uống trà rất thích."),
    ),
    "Lều trong rừng": (
        (4, "Lều và túi ngủ đã dựng sẵn. Ban đêm lạnh nên mang thêm áo khoác."),
        (5, "Khu bếp nướng thuận tiện, buổi tối trong rừng rất yên tĩnh."),
        (4, "Lều đủ chỗ cho nhóm bốn người. Nên mang đèn pin để đi buổi tối."),
        (4, "Dọn lều sạch, nằm nghe tiếng thông reo rất thích."),
    ),
    "Lều vòm giữa rừng thông": (
        (5, "Đêm trời quang nhìn thấy sao qua mái vòm ngay từ trên giường."),
        (5, "Lều gọn gàng, riêng tư. Buổi sáng ánh nắng xuyên qua rặng thông rất đẹp."),
        (4, "Không gian đẹp, nhiệt độ quanh lều giảm nhanh sau khi mặt trời lặn."),
        (5, "Chăn dày và giường thoải mái, hai người ở rất vừa vặn."),
    ),
    "Homestay phố cổ Hội An": (
        (5, "Buổi tối đi bộ ra khu đèn lồng, về phòng trong ngõ vẫn yên tĩnh."),
        (4, "Phòng nhỏ vừa đủ cho hai người, nên dùng vali gọn."),
        (5, "Sân có nhiều cây, chủ nhà gợi ý quán cao lầu rất ngon."),
        (5, "Nhận phòng nhanh, ga giường sạch và nước nóng ổn định."),
    ),
    "Villa nhìn vịnh Hạ Long": (
        (5, "Từ hồ bơi nhìn ra vịnh rất đẹp, nhất là lúc hoàng hôn."),
        (5, "Nhóm sáu người ở thoải mái, bếp đủ đồ để nấu một bữa hải sản."),
        (4, "Sân nướng rộng. Hôm có gió mạnh, ngồi trong nhà dễ chịu hơn."),
        (5, "Hai phòng tắm tiện cho gia đình, phòng ngủ yên tĩnh và sạch."),
    ),
    "Bungalow Phú Quốc": (
        (4, "Vườn dừa nhiều bóng mát. Đi bãi Sao bằng xe máy rất tiện."),
        (5, "Buổi sáng mở cửa nghe tiếng chim, ngồi ngoài hiên rất thư thái."),
        (4, "Phòng gỗ thoáng. Buổi tối nên mang theo bình xịt muỗi."),
        (5, "Chủ nhà hướng dẫn dùng kayak kỹ, hai đứa trẻ rất thích."),
    ),
    "Nhà sàn Hà Giang": (
        (5, "Cả nhóm ngồi bên bếp củi nghe chủ nhà kể chuyện, rất đáng nhớ."),
        (4, "Nhà sàn rộng, cầu thang gỗ hơi dốc với người lớn tuổi."),
        (5, "Chủ nhà chỉ đường lên cao nguyên đá và chỗ dừng ngắm cảnh."),
        (5, "Vườn rau xanh ngay bên nhà, buổi sáng nhìn ra núi rất đẹp."),
    ),
    "Lều đồi chè Mộc Châu": (
        (5, "Dậy sớm thấy mây trôi ngang đồi chè, rất đáng để thức dậy."),
        (4, "Lều dựng chắc, sáng sớm có sương nên giày dễ ướt."),
        (4, "Khu nướng đủ chỗ cho nhóm nhỏ. Nên đặt sẵn đồ ăn trước khi đến."),
        (5, "Lều nhìn thẳng ra đồi, tối trời quang thấy rất nhiều sao."),
    ),
    "Căn hộ Hồ Gươm": (
        (5, "Đi bộ vài phút ra hồ, sáng sớm chạy bộ rất tiện."),
        (5, "Máy giặt và bếp nhỏ rất hữu ích cho chuyến ở nhiều ngày."),
        (4, "Căn hộ sạch và sáng. Cuối tuần khu quanh hồ khá đông."),
        (5, "Hướng dẫn nhận phòng rõ ràng, quanh nhà có nhiều quán ăn."),
    ),
    "Studio Quận 1": (
        (5, "Đi bộ tới chợ Bến Thành thuận tiện, phòng nhỏ nhưng bố trí hợp lý."),
        (4, "Wifi đủ ổn để họp qua video. Buổi tối vẫn nghe tiếng xe nhẹ."),
        (5, "Bếp có đủ đồ cơ bản, giường thoải mái sau một ngày đi nhiều."),
        (4, "Tìm đường dễ, phòng tập chung hơi đông lúc tan tầm."),
    ),
    "Phòng riêng sông Hàn": (
        (5, "Đi bộ ra cầu Rồng buổi tối rất tiện, chủ nhà chỉ đường rất kỹ."),
        (4, "Phòng sạch, chỗ để hai vali lớn hơi chật."),
        (5, "Khu phố dễ tìm, sáng đi ăn mì Quảng gần nhà."),
        (4, "Máy sấy và bàn ủi đều có sẵn, rất tiện khi đi công tác."),
    ),
    "Nhà vườn Cần Thơ": (
        (5, "Xuống xuồng sớm đi chợ nổi, cả nhóm rất thích chuyến đi."),
        (4, "Nhà rộng và nhiều cây. Nên mang theo đồ chống muỗi khi ngồi bên rạch."),
        (5, "Bếp và sân nướng tiện, chiều hái trái cây ngay trong vườn."),
        (5, "Chủ nhà đón đúng giờ, buổi tối bên rạch yên bình."),
    ),
    "Homestay làng quê Ninh Bình": (
        (5, "Đạp xe giữa cánh đồng và núi đá vôi là phần thích nhất của chuyến đi."),
        (5, "Chủ nhà vui vẻ, gợi ý đường làng ít xe để đạp tới điểm tham quan."),
        (4, "Phòng sạch và thoáng. Nên mang theo đèn khi đạp xe về muộn."),
        (5, "Ngồi trong vườn nghe chim buổi sáng rất dễ chịu."),
    ),
    "Nông trại Bến Tre": (
        (5, "Trải nghiệm làm kẹo dừa vui, trẻ con được tự tay làm vài viên."),
        (4, "Nhà giữa vườn dừa mát, lối đi nhỏ nên cần hỏi trước chỗ đỗ ô tô."),
        (5, "Chủ nhà chu đáo, cho thử dừa mới hái ngay tại vườn."),
        (4, "Bếp đủ dụng cụ để nấu bữa sáng, buổi tối trong vườn khá tối."),
    ),
}


def seed_reviews(db: Session, host_id: int):
    listings = db.scalars(select(m.Listing).where(
        m.Listing.host_id == host_id, m.Listing.name.in_(REVIEWS),
        m.Listing.location.regexp_match(VIETNAM_LOCATION_PATTERN, flags="i"),
    ).order_by(m.Listing.id).with_for_update()).all()
    if not listings:
        return

    reviewer_ids = []
    for i, name in enumerate(REVIEWERS, start=1):
        email = f"review-demo-{i}@traveling.invalid"
        db.execute(insert(m.User).values(email=email, name=name, password_hash="", locked=True)
                   .on_conflict_do_update(index_elements=[m.User.email], set_={"name": name},
                                          where=m.User.name == f"{name} (khách mẫu)"))
        reviewer_ids.append(db.scalar(select(m.User.id).where(m.User.email == email)))

    for listing in listings:
        rows = [
            dict(user_id=user_id, listing_id=listing.id, rating=stars, content=content,
                 created_at=datetime(2025, 4, 2 + i * 5, 10))
            for i, (user_id, (stars, content)) in enumerate(zip(reviewer_ids, REVIEWS[listing.name]))
        ]
        db.execute(insert(m.Review).values(rows).on_conflict_do_nothing(
            index_elements=[m.Review.user_id, m.Review.listing_id]
        ))
        recalc_rating(db, listing.id)
