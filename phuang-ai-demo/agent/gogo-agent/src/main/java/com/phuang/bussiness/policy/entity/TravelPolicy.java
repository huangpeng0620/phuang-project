package com.phuang.bussiness.policy.entity;

import lombok.Data;

@Data
public class TravelPolicy {

    private String userLevel;
    private String destinationCity;
    private String cityTier;

    private String flightClass;
    private double hotelLimit;
    private int hotelStarLimit;
    private double dailyMealLimit;
    private double dailyTransportLimit;
    private String trainSeatClass;
    private double approvalThreshold;
    private int advanceBookingDays;

}
