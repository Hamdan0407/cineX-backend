package com.bookmyshow.ai.prediction;

import com.bookmyshow.entity.Screen;
import com.bookmyshow.entity.Show;
import com.bookmyshow.repository.BookingSeatRepository;
import com.bookmyshow.repository.ShowRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DemandPredictionServiceTest {

    @Mock
    private ShowRepository showRepository;

    @Mock
    private BookingSeatRepository bookingSeatRepository;

    @Test
    void predictShowDemandReturnsValidForecast() {
        Screen screen = new Screen();
        screen.setTotalSeats(200);

        Show show = new Show();
        show.setId(1042L);
        show.setScreen(screen);
        show.setShowDate(LocalDate.now());

        when(showRepository.findById(1042L)).thenReturn(Optional.of(show));
        when(bookingSeatRepository.findByBookingShowId(1042L)).thenReturn(List.of());

        DemandPredictionService service = new DemandPredictionService(showRepository, bookingSeatRepository);
        DemandPredictionDto dto = service.predictShowDemand(1042L);

        assertEquals(1042L, dto.getShowId());
        assertEquals(200, dto.getTotalSeats());
        assertTrue(dto.getPredictedOccupancy() >= 25);
        assertEquals("1.0.0", dto.getModelVersion());
    }

    @Test
    void getModelMetricsReturnsEvaluationScores() {
        DemandPredictionService service = new DemandPredictionService(showRepository, bookingSeatRepository);
        Map<String, Object> metrics = service.getModelMetrics();
        assertEquals("1.0.0", metrics.get("modelVersion"));
        assertTrue((Double) metrics.get("mae") > 0);
    }
}
