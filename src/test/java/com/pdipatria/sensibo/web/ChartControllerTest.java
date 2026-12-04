package com.pdipatria.sensibo.web;

import com.pdipatria.sensibo.service.SvgChartService;
import com.pdipatria.sensibo.model.ChartDataPoint;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ChartControllerTest {
    private final SvgChartService charts = mock(SvgChartService.class);
    private final ChartController controller = new ChartController(charts);

    @Test
    void missingToUsesNowAndMissingFromUsesSevenDaysEarlier() {
        Instant before = Instant.now();
        when(charts.generateSvgChart(any(), any(), any(), anyList(), anyInt())).thenReturn("<svg/>");

        var response = controller.chart(null, null, null, null, null);

        Instant after = Instant.now();
        var invocation = mockingDetails(charts).getInvocations().iterator().next();
        Instant from = (Instant) invocation.getArguments()[1];
        Instant to = (Instant) invocation.getArguments()[2];
        assertFalse(to.isBefore(before) || to.isAfter(after));
        assertEquals(Duration.ofDays(7), Duration.between(from, to));
        assertEquals(List.of("TEMPERATURE", "HUMIDITY"), invocation.getArguments()[3]);
        assertEquals(3, invocation.getArguments()[4]);
        assertEquals(MediaType.parseMediaType("image/svg+xml"), response.getHeaders().getContentType());
        assertEquals("<svg/>", response.getBody());
    }

    @Test
    void missingFromUsesRequestedToMinusSevenDaysAndDateInputIsAccepted() {
        when(charts.generateSvgChart(any(), any(), any(), anyList(), anyInt())).thenReturn("<svg/>");

        controller.chart("ignored", null, "2026-11-28", "TEMPERATURE", 2);

        verify(charts).generateSvgChart(eq("ignored"), eq(Instant.parse("2026-11-21T23:59:59.999999999Z")),
                eq(Instant.parse("2026-11-28T23:59:59.999999999Z")), eq(List.of("TEMPERATURE")), eq(2));
    }

    @Test
    void emptyTypesDefaultsToBothAndExplicitTimestampBoundsAreAccepted() {
        when(charts.generateSvgChart(any(), any(), any(), anyList(), anyInt())).thenReturn("<svg/>");
        Instant from = Instant.parse("2026-11-20T00:00:00Z");
        Instant to = Instant.parse("2026-11-28T10:00:00Z");

        controller.chart(null, from.toString(), to.toString(), " ", 0);

        verify(charts).generateSvgChart(null, from, to, List.of("TEMPERATURE", "HUMIDITY"), 0);
    }

    @Test
    void chartDataEndpointPassesFiltersAndDefaultSmoothFactorToService() {
        Instant from = Instant.parse("2026-11-20T00:00:00Z");
        Instant to = Instant.parse("2026-11-28T10:00:00Z");
        var expected = List.of(new ChartDataPoint("TEMPERATURE", from, 16.0, 16.1));
        when(charts.fetchChartData("device-one", from, to, List.of("TEMPERATURE", "HUMIDITY"), 3))
                .thenReturn(expected);

        var response = controller.chartData("device-one", from.toString(), to.toString(), " ", null);

        assertEquals(expected, response);
        verify(charts).fetchChartData("device-one", from, to, List.of("TEMPERATURE", "HUMIDITY"), 3);
    }
}
