package com.brianlukonsolo;

import com.brianlukonsolo.config.BacktestConfig;
import com.brianlukonsolo.data.CsvPriceReader;
import com.brianlukonsolo.data.PriceBar;
import com.brianlukonsolo.data.PriceDataException;
import com.brianlukonsolo.filter.BarFilters;
import com.brianlukonsolo.report.BacktestResult;
import com.brianlukonsolo.trade.TradePlan;
import com.brianlukonsolo.trade.TradePlanner;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/// Runs the whole pipeline for one price file: read, filter, place trades.
public final class Backtester {

    private final BacktestConfig config;
    private final CsvPriceReader reader = new CsvPriceReader();

    public Backtester(BacktestConfig config) {
        this.config = Objects.requireNonNull(config, "config");
    }

    /// Backtests one CSV file.
    ///
    /// @throws PriceDataException if the file cannot be read or contains an invalid line
    public BacktestResult run(Path csvFile) {
        List<PriceBar> bars = reader.read(csvFile);
        return run(csvFile.getFileName().toString(), bars);
    }

    /// Backtests bars that were already loaded. `name` labels the result.
    public BacktestResult run(String name, List<PriceBar> bars) {
        List<PriceBar> kept = bars.stream().filter(BarFilters.from(config)).toList();
        TradePlan plan = TradePlanner.plan(kept, config.schedule().windows());
        return new BacktestResult(name, bars.size(), kept.size(), plan);
    }
}
