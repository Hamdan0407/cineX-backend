package com.bookmyshow.ai.prediction;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class DemandPredictionDto {
    private Long showId;
    private int totalSeats;
    private int currentBookings;
    private int predictedTicketsSold;
    private int predictedOccupancy;
    private String demandLevel;
    private String modelVersion;
}
