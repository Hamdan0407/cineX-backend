package com.bookmyshow.ai.prediction;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin/ai")
@RequiredArgsConstructor
public class DemandPredictionController {

    private final DemandPredictionService demandPredictionService;

    @GetMapping("/demand/shows/{showId}")
    public ResponseEntity<DemandPredictionDto> getShowDemand(@PathVariable Long showId) {
        return ResponseEntity.ok(demandPredictionService.predictShowDemand(showId));
    }

    @GetMapping("/demand/movies/{movieId}")
    public ResponseEntity<List<DemandPredictionDto>> getMovieDemand(@PathVariable Long movieId) {
        return ResponseEntity.ok(demandPredictionService.getMovieDemand(movieId));
    }

    @GetMapping("/demand/overview")
    public ResponseEntity<Map<String, Object>> getOverview() {
        return ResponseEntity.ok(demandPredictionService.getDemandOverview());
    }

    @GetMapping("/models/metrics")
    public ResponseEntity<Map<String, Object>> getMetrics() {
        return ResponseEntity.ok(demandPredictionService.getModelMetrics());
    }

    @PostMapping("/models/retrain")
    public ResponseEntity<Map<String, Object>> retrain() {
        return ResponseEntity.ok(demandPredictionService.retrainModels());
    }
}
