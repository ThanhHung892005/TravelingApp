"""Trợ lý AI của app (bản tạm).

CHỖ ĐỂ PHÁT TRIỂN SAU: thay thân hàm reply() bằng lời gọi mô hình AI.
App và router chat không cần đổi, chỉ cần reply() vẫn nhận câu hỏi và trả về chuỗi.
"""
import unicodedata

# Trả lời theo từ khoá (đã bỏ dấu) trong khi chưa có AI thật
AUTO_REPLIES = [
    (("huy", "hoan tien"), "Bạn mở tab Đặt chỗ, chọn đơn rồi bấm Huỷ đặt chỗ. "
                           "Số tiền được hoàn hiện ra trước khi bạn xác nhận."),
    (("thanh toan", "the ", "tra tien"), "Bản demo chỉ dùng thẻ mẫu và không trừ tiền thật. "
                                         "Biên lai nằm trong chi tiết đơn đặt chỗ."),
    (("nhan phong", "tra phong", "dia chi", "ban do"), "Địa chỉ, nội quy và giờ nhận, trả phòng "
                                                       "nằm ở trang chi tiết chỗ ở."),
]
DEFAULT_REPLY = ("Mình chưa trả lời được câu này. Trợ lý AI đang được phát triển; "
                 "bạn có thể hỏi chủ nhà ở ô Chủ nhà.")


def reply(text: str) -> str:
    plain = unicodedata.normalize("NFD", text.lower().replace("đ", "d"))
    plain = " " + "".join(c for c in plain if unicodedata.category(c) != "Mn") + " "
    for keys, answer in AUTO_REPLIES:
        if any(" " + k in plain for k in keys):
            return answer
    return DEFAULT_REPLY
