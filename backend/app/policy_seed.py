"""16 điều khoản Policy chuẩn cho TravelingApp (Phase 2 — Atomic Chunking + pgvector)."""
from __future__ import annotations

from sqlalchemy import select
from sqlalchemy.orm import Session

from . import models as m
from .agent.embeddings import Embedder, get_embedder

# Mỗi phần tử là 1 chunk nguyên tử (self-contained) với exact_text tiếng Việt + keywords song ngữ VI/EN
POLICY_CLAUSES: list[dict] = [
    # --- Nhóm 1: Đặt phòng & Sức chứa (booking) ---
    {
        "clause_id": "POL-BOOK-01",
        "category": "booking",
        "scope": "GLOBAL",
        "listing_name": None,
        "version": "v1.0",
        "title": "Thời hạn lưu trú & Đặt trước",
        "keywords": "thoi han luu tru, dat truoc, so dem toi da, 30 dem, 365 ngay, trung lich, booking duration, max nights, advance booking, overlap",
        "exact_text": (
            "Mỗi đơn đặt phòng trên TravelingApp kéo dài tối thiểu 1 đêm và tối đa 30 đêm, "
            "ngày trả phòng nằm trong vòng 365 ngày kể từ hôm nay. Hệ thống không cho phép đặt trùng ngày "
            "với đơn đang hoạt động khác trên cùng chỗ ở. Một khách được đặt nhiều chỗ ở khác nhau trong cùng ngày."
        ),
    },
    {
        "clause_id": "POL-BOOK-02",
        "category": "booking",
        "scope": "GLOBAL",
        "listing_name": None,
        "version": "v1.0",
        "title": "Sức chứa khách & Điều kiện đặt chỗ",
        "keywords": "suc chua, so khach toi da, guests max, tu dat phong minh, cho o bi an, capacity, maximum guests, own listing, hidden listing",
        "exact_text": (
            "Số lượng khách mỗi đơn phải từ 1 đến tối đa sức chứa (guests_max) của chỗ ở đó. "
            "Chủ nhà không thể tự đặt chỗ ở thuộc sở hữu của chính mình; các chỗ ở đang bị ẩn "
            "hoặc thuộc tài khoản chủ nhà bị khóa không nhận đặt mới."
        ),
    },
    # --- Nhóm 2: Giá cả & Thanh toán (payment) ---
    {
        "clause_id": "POL-PAY-01",
        "category": "payment",
        "scope": "GLOBAL",
        "listing_name": None,
        "version": "v1.0",
        "title": "Cơ cấu giá, Phí dịch vụ & Tiền tệ",
        "keywords": "gia phong, phi dich vu, 10%, tien te, vnd, dong, tong tien, pricing, service fee, extra fee, currency, total price",
        "exact_text": (
            "Mọi giá niêm yết trên TravelingApp hiển thị bằng đồng Việt Nam (₫). Tổng tiền một đơn bằng "
            "giá mỗi đêm nhân số đêm cộng 10% phí dịch vụ. Giá mỗi đêm, phí dịch vụ "
            "và phiên bản chính sách hủy được chốt cố định tại thời điểm thanh toán."
        ),
    },
    {
        "clause_id": "POL-PAY-02",
        "category": "payment",
        "scope": "GLOBAL",
        "listing_name": None,
        "version": "v1.0",
        "title": "Thanh toán & Chống trừ tiền trùng lặp",
        "keywords": "thanh toan, chuyen khoan, ngan hang, momo, qr, bam dup, payment, bank transfer, duplicate charge, idempotent",
        "exact_text": (
            "Khi đặt chỗ, khách có thể chọn chuyển khoản ngân hàng hoặc MoMo. Xác nhận đặt chỗ không trừ tiền. "
            "Hệ thống áp dụng mã chống gửi lặp (request_key) để tránh tạo đơn hai lần nếu khách "
            "bấm xác nhận nhiều lần hoặc mất mạng tạm thời."
        ),
    },
    # --- Nhóm 3: Nhận phòng, Trả phòng & Giấy tờ (checkin) ---
    {
        "clause_id": "POL-CHK-01",
        "category": "checkin",
        "scope": "GLOBAL",
        "listing_name": None,
        "version": "v1.0",
        "title": "Giờ nhận phòng & Trả phòng tiêu chuẩn",
        "keywords": "gio nhan phong, gio tra phong, check in, check out, 14:00, 12:00, nhan som, tra muon, early check-in, late check-out",
        "exact_text": (
            "Giờ nhận phòng (Check-in) tiêu chuẩn từ 14:00 và giờ trả phòng (Check-out) muộn nhất 12:00 "
            "theo giờ địa phương của chỗ ở. Yêu cầu nhận phòng sớm hoặc trả phòng muộn cần được Chủ nhà "
            "xác nhận trước và có thể phát sinh phụ phí."
        ),
    },
    {
        "clause_id": "POL-CHK-02",
        "category": "checkin",
        "scope": "GLOBAL",
        "listing_name": None,
        "version": "v1.0",
        "title": "Giấy tờ tùy thân khi nhận phòng",
        "keywords": "giay to tuy than, cccd, cmnd, ho chieu, passport, id card, xac minh danh tinh, identification, check-in document",
        "exact_text": (
            "Khách cần xuất trình giấy tờ tùy thân hợp lệ (CCCD/CMND hoặc Hộ chiếu còn hạn) "
            "khớp với thông tin người đặt khi làm thủ tục nhận phòng."
        ),
    },
    # --- Nhóm 4: Hủy phòng & Hoàn tiền (cancellation) ---
    {
        "clause_id": "POL-CXL-01",
        "category": "cancellation",
        "scope": "GLOBAL",
        "listing_name": None,
        "version": "local-demo-v1",
        "title": "Chính sách hủy phòng & Hoàn tiền tiêu chuẩn",
        "keywords": "chinh sach huy, hoan tien, huy phong, 2 ngay, 100%, 50%, 0%, cancellation policy, refund, Asia/Ho_Chi_Minh, local-demo-v1",
        "exact_text": (
            "Chính sách hủy tiêu chuẩn theo múi giờ Asia/Ho_Chi_Minh. Khách được hoàn 100% "
            "nếu hủy trước ngày nhận phòng ít nhất 2 ngày (trước 00:00); hoàn 50% nếu hủy sau mốc đó "
            "nhưng trước 00:00 ngày nhận phòng; hoàn 0% nếu hủy đúng ngày nhận phòng. Đơn đã qua ngày nhận phòng không thể hủy."
        ),
    },
    {
        "clause_id": "POL-CXL-02",
        "category": "cancellation",
        "scope": "LISTING",
        "listing_name": "Nhà trên cây Balian",
        "version": "local-bali-demo-v2",
        "title": "Chính sách hủy riêng cho Nhà trên cây Balian",
        "keywords": "nha tren cay balian, bali, chinh sach huy bali, hoan tien bali, 7 ngay, 15:00, Asia/Makassar, local-bali-demo-v2, balian cancellation",
        "exact_text": (
            "Chính sách hủy riêng áp dụng cho Nhà trên cây Balian (múi giờ Asia/Makassar — "
            "ghi đè chính sách tiêu chuẩn): khách được hoàn 100% nếu hủy trước ngày nhận phòng ít nhất 7 ngày "
            "(trước 15:00); hoàn 50% nếu hủy sau mốc đó nhưng trước 00:00 ngày nhận phòng; hoàn 0% từ ngày nhận phòng."
        ),
    },
    {
        "clause_id": "POL-CXL-03",
        "category": "cancellation",
        "scope": "GLOBAL",
        "listing_name": None,
        "version": "v1.0",
        "title": "Hủy đơn do Chủ nhà bị khóa hoặc sự cố từ Chủ nhà",
        "keywords": "chu nha bi khoa, host bi khoa, huy do chu nha, hoan 100%, host locked, host cancellation, full refund",
        "exact_text": (
            "Nếu tài khoản Chủ nhà bị khóa, hệ thống tự động hủy các đơn PAID sắp tới "
            "(bao gồm cả đơn nhận phòng trong ngày) và hoàn 100% tổng số tiền đã thanh toán cho khách kèm thông báo."
        ),
    },
    # --- Nhóm 5: Nội quy lưu trú (house_rules) ---
    {
        "clause_id": "POL-RULE-01",
        "category": "house_rules",
        "scope": "GLOBAL",
        "listing_name": None,
        "version": "v1.0",
        "title": "Quy định về Thú cưng",
        "keywords": "thu cung, cho, meo, cun, vat nuoi, mang thu cung, pet, dog, cat, puppy, animals, pet policy",
        "exact_text": (
            "Khách chỉ được mang theo thú cưng (chó, mèo...) nếu chỗ ở cho phép hoặc có xác nhận trước "
            "của Chủ nhà. Khách chịu trách nhiệm giữ vệ sinh và bồi thường nếu thú cưng gây hư hại tài sản."
        ),
    },
    {
        "clause_id": "POL-RULE-02",
        "category": "house_rules",
        "scope": "GLOBAL",
        "listing_name": None,
        "version": "v1.0",
        "title": "Hút thuốc, Tiệc tùng & Giờ yên tĩnh",
        "keywords": "hut thuoc, thuoc la, tiec tung, on ao, gio yen tinh, 22:00, smoking, party, quiet hours, noise",
        "exact_text": (
            "Cấm hút thuốc trong phòng kín; chỉ hút thuốc tại khu vực ngoài trời nếu chỗ ở cho phép. "
            "Khách cần giữ yên tĩnh trong khung giờ 22:00 – 07:00 và không tổ chức tiệc tùng "
            "hoặc đưa thêm người vượt quá sức chứa (guests_max) đã đăng ký."
        ),
    },
    {
        "clause_id": "POL-RULE-03",
        "category": "house_rules",
        "scope": "GLOBAL",
        "listing_name": None,
        "version": "v1.0",
        "title": "Trẻ em & An toàn lưu trú",
        "keywords": "tre em, em be, con nho, an toan, ho boi, lo suoi, children, kids, baby, family, safety, pool",
        "exact_text": (
            "Trẻ em được tính vào tổng số khách tối đa (guests_max) của chỗ ở. Người lớn đi kèm "
            "chịu trách nhiệm giám sát an toàn cho trẻ tại các khu vực có hồ bơi, lò sưởi, ban công "
            "hoặc khu cắm trại ngoài trời."
        ),
    },
    # --- Nhóm 6: Tài sản & Đánh giá (stay_and_review) ---
    {
        "clause_id": "POL-DMG-01",
        "category": "stay_and_review",
        "scope": "GLOBAL",
        "listing_name": None,
        "version": "v1.0",
        "title": "Bảo quản tài sản & Bồi thường hư hại",
        "keywords": "tai san, hu hai, do vo, den bu, boi thuong, damage, broken, compensation, property care",
        "exact_text": (
            "Khách có trách nhiệm giữ gìn trang thiết bị tại chỗ ở và báo ngay cho Chủ nhà nếu phát hiện "
            "hư hỏng sẵn có khi nhận phòng. Mọi hư hại do khách gây ra trong thời gian lưu trú sẽ được "
            "bồi thường theo chi phí sửa chữa hoặc thay thế thực tế."
        ),
    },
    {
        "clause_id": "POL-REV-01",
        "category": "stay_and_review",
        "scope": "GLOBAL",
        "listing_name": None,
        "version": "v1.0",
        "title": "Quy định viết Đánh giá",
        "keywords": "danh gia, nhan xet, cham sao, 1-5 sao, review, rating, feedback, completed stay",
        "exact_text": (
            "Khách chỉ được gửi đánh giá (từ 1 đến 5 sao kèm nhận xét) sau khi chuyến đi đã hoàn thành (COMPLETED). "
            "Mỗi khách chỉ được gửi tối đa 1 đánh giá cho mỗi chỗ ở."
        ),
    },
    # --- Nhóm 7: Tài khoản, AI & Hỗ trợ (support_privacy) ---
    {
        "clause_id": "POL-ACC-01",
        "category": "support_privacy",
        "scope": "GLOBAL",
        "listing_name": None,
        "version": "v1.0",
        "title": "An toàn tài khoản & Quyền hạn Trợ lý AI",
        "keywords": "tai khoan, bao mat, mat khau, otp, tro ly ai, chi doc, account security, password, ai assistant, read-only",
        "exact_text": (
            "Người dùng tự bảo mật mật khẩu và mã OTP, không chia sẻ cho bất kỳ ai. "
            "Trợ lý AI của TravelingApp hoạt động ở chế độ Chỉ-đọc, không tự ý đặt phòng, hủy đơn "
            "hay sửa dữ liệu — mọi giao dịch phải do người dùng trực tiếp xác nhận trên ứng dụng."
        ),
    },
    {
        "clause_id": "POL-SUP-01",
        "category": "support_privacy",
        "scope": "GLOBAL",
        "listing_name": None,
        "version": "v1.0",
        "title": "Khiếu nại & Yêu cầu ngoại lệ",
        "keywords": "khieu nai, ho tro, sai mo ta, 24 gio, ngoai le, complain, support, discrepancy, exception, host approval",
        "exact_text": (
            "Nếu chỗ ở không đúng mô tả khi nhận phòng, khách cần báo qua kênh Hỗ trợ hoặc Chủ nhà "
            "trong vòng 24 giờ kể từ lúc check-in kèm bằng chứng. Mọi yêu cầu ngoại lệ ngoài điều khoản "
            "(như vượt nhẹ sức chứa hoặc mở ngày đã khóa) đều cần Chủ nhà hoặc Quản trị viên phê duyệt trực tiếp."
        ),
    },
]


def _embed_text_for(item: dict) -> str:
    return f"[{item['clause_id']}] {item['title']}\n{item['exact_text']}\nTừ khóa: {item['keywords']}"


def seed_policies(db: Session, embedder: Embedder | None = None) -> int:
    """Seed applicable policy clauses and backfill missing embeddings in one batch."""
    emb = embedder or get_embedder()
    existing = {c.clause_id: c for c in db.scalars(select(m.PolicyClause)).all()}
    listing_ids = dict(db.execute(select(m.Listing.name, m.Listing.id).where(
        m.Listing.name.in_({item["listing_name"] for item in POLICY_CLAUSES if item["listing_name"]})
    )).all())
    applicable = [item for item in POLICY_CLAUSES
                  if not item["listing_name"] or item["listing_name"] in listing_ids]

    # Điều khoản đã đổi nội dung trong code thì cập nhật vào DB cũ và nhúng lại vector
    for item in applicable:
        row = existing.get(item["clause_id"])
        if row is not None and (row.exact_text != item["exact_text"] or row.title != item["title"]):
            row.exact_text, row.title, row.keywords = item["exact_text"], item["title"], item["keywords"]
            row.embedding = None

    to_embed_items: list[dict] = []
    for item in applicable:
        row = existing.get(item["clause_id"])
        if row is None or row.embedding is None:
            to_embed_items.append(item)

    vecs_by_id: dict[str, list[float] | None] = {}
    if to_embed_items:
        texts = [_embed_text_for(i) for i in to_embed_items]
        vecs = emb.embed_documents(texts)
        for item, vec in zip(to_embed_items, vecs):
            vecs_by_id[item["clause_id"]] = vec

    inserted = 0
    for item in applicable:
        cid = item["clause_id"]
        lid = listing_ids.get(item["listing_name"])

        row = existing.get(cid)
        if row is None:
            db.add(
                m.PolicyClause(
                    clause_id=cid,
                    category=item["category"],
                    scope=item["scope"],
                    listing_id=lid,
                    version=item["version"],
                    title=item["title"],
                    keywords=item["keywords"],
                    exact_text=item["exact_text"],
                    embedding=vecs_by_id.get(cid),
                    active=True,
                )
            )
            inserted += 1
        elif row.embedding is None and vecs_by_id.get(cid) is not None:
            row.embedding = vecs_by_id[cid]

    db.commit()
    return inserted
