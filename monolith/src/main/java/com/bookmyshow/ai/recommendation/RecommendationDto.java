package com.bookmyshow.ai.recommendation;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class RecommendationDto {
    private Long movieId;
    private Long tmdbId;
    private String title;
    private String genre;
    private String posterPath;
    private double score;
    private String strategy;
    private String reason;
}
