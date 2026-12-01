package com.example.travelingapp.model;

public class Review {
    public int id;
    public String userName;
    public String listingName;  // dùng cho màn đánh giá của chủ nhà
    public int rating;      // 1..5
    public String content;
    public String createdAt;
}
