package com.brianlukonsolo.trade;

/// Result of a trade for one [Side].
public enum Outcome {
    /// The price moved in the trade's favour.
    WIN,
    /// The price moved against the trade.
    LOSS,
    /// The closing price did not change. Counted separately, never as a win or a loss.
    FLAT
}
