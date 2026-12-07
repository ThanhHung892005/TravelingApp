package com.example.travelingapp.net;

// Lỗi khi gọi server: status 0 = không kết nối được; 401 = hết phiên đăng nhập
public class ApiException extends RuntimeException {
    public final int status;

    public ApiException(int status, String message) {
        super(message);
        this.status = status;
    }
}
