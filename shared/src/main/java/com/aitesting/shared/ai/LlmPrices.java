package com.aitesting.shared.ai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.function.Function;

/**
 * Token prices in USD per million tokens, read from the environment.
 *
 * No price is hard-coded: prices change and depend on the model, and a wrong
 * number is worse than a visible gap. When either variable is unset (or not a
 * non-negative number) {@link #fromEnv} returns null and cost is reported as null.
 *
 * @param inputPerMtok  USD per 1,000,000 input tokens ({@value #INPUT_ENV})
 * @param outputPerMtok USD per 1,000,000 output tokens ({@value #OUTPUT_ENV})
 */
public record LlmPrices(BigDecimal inputPerMtok, BigDecimal outputPerMtok) {

    private static final Logger log = LoggerFactory.getLogger(LlmPrices.class);

    public static final String INPUT_ENV = "LLM_INPUT_PRICE_PER_MTOK";
    public static final String OUTPUT_ENV = "LLM_OUTPUT_PRICE_PER_MTOK";

    public LlmPrices {
        Objects.requireNonNull(inputPerMtok, "inputPerMtok");
        Objects.requireNonNull(outputPerMtok, "outputPerMtok");
    }

    /**
     * Reads both prices.
     *
     * @param env variable lookup, e.g. {@code System::getenv}
     * @return the prices, or null when either is unset or invalid
     */
    public static LlmPrices fromEnv(Function<String, String> env) {
        BigDecimal in = parse(INPUT_ENV, env.apply(INPUT_ENV));
        BigDecimal out = parse(OUTPUT_ENV, env.apply(OUTPUT_ENV));
        return in == null || out == null ? null : new LlmPrices(in, out);
    }

    private static BigDecimal parse(String name, String value) {
        if (value == null || value.isBlank()) return null;
        try {
            BigDecimal price = new BigDecimal(value.strip());
            if (price.signum() < 0) {
                log.warn("{}={} is negative; ignoring it", name, value);
                return null;
            }
            return price;
        } catch (NumberFormatException e) {
            log.warn("{}={} is not a number; ignoring it", name, value);
            return null;
        }
    }

    /** Exact cost in USD of one call or a total. */
    public BigDecimal cost(long inputTokens, long outputTokens) {
        return BigDecimal.valueOf(inputTokens).multiply(inputPerMtok)
                .add(BigDecimal.valueOf(outputTokens).multiply(outputPerMtok))
                .movePointLeft(6);
    }

    /** Plain decimal string with no trailing zeros, e.g. "0.0045"; "0" for zero. */
    static String format(BigDecimal amount) {
        return amount.signum() == 0 ? "0" : amount.stripTrailingZeros().toPlainString();
    }
}
