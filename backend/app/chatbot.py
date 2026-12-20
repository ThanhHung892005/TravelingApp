"""Trợ lý AI của app (bản tạm).

CHỖ ĐỂ PHÁT TRIỂN SAU: thay thân hàm reply() bằng lời gọi mô hình AI.
App và router chat không cần đổi, chỉ cần reply() vẫn nhận câu hỏi và trả về chuỗi.
"""
import unicodedata

# Trả lời theo từ khoá (đã bỏ dấu) trong khi chưa có AI thật
AUTO_REPLIES = [
    (("huy", "hoan tien"), "Bạn mở tab Đặt chỗ, chọn đơn rồi bấm Huỷ đặt chỗ. "
                           "Số tiền được hoàn hiện ra trước khi bạn xác nhận."),
    (("thanh toan", "the ", "tra tien"), "Bạn có thể chọn chuyển khoản ngân hàng hoặc MoMo khi đặt chỗ. "
                                         "Xác nhận đặt chỗ không trừ tiền. Phiếu đặt chỗ nằm trong chi tiết đơn."),
    (("nhan phong", "tra phong", "dia chi", "ban do"), "Địa chỉ, nội quy và giờ nhận, trả phòng "
                                                       "nằm ở trang chi tiết chỗ ở."),
]
DEFAULT_REPLY = "Mình chưa trả lời được câu này. Bạn có thể nhắn cho chủ nhà để được hỗ trợ."


def reply(text: str) -> str:
    plain = unicodedata.normalize("NFD", text.lower().replace("đ", "d"))
    plain = " " + "".join(c for c in plain if unicodedata.category(c) != "Mn") + " "
    for keys, answer in AUTO_REPLIES:
        if any(" " + k in plain for k in keys):
            return answer
    return DEFAULT_REPLY
