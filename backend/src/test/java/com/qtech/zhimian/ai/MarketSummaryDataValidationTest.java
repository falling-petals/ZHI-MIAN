package com.qtech.zhimian.ai;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MarketSummaryDataValidationTest {
    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void rejectsMissingEmptyAndBlankMarketSummaryFields() {
        List<MarketSummaryData> invalidSummaries = List.of(
                new MarketSummaryData(null, List.of("Docker"), List.of("Java"), "Summary"),
                new MarketSummaryData(List.of(), List.of("Docker"), List.of("Java"), "Summary"),
                new MarketSummaryData(List.of("Java"), List.of(), List.of("Java"), "Summary"),
                new MarketSummaryData(List.of("Java"), List.of("Docker"), List.of(), "Summary"),
                new MarketSummaryData(Arrays.asList((String) null), List.of("Docker"), List.of("Java"), "Summary"),
                new MarketSummaryData(List.of(" "), List.of("Docker"), List.of("Java"), "Summary"),
                new MarketSummaryData(List.of("Java"), List.of("Docker"), List.of("Java"), null),
                new MarketSummaryData(List.of("Java"), List.of("Docker"), List.of("Java"), " "));

        assertThat(invalidSummaries).allSatisfy(summary ->
                assertThat(validator.validate(summary)).isNotEmpty());
    }
}
