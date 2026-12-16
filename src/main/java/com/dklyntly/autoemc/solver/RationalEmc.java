package com.dklyntly.autoemc.solver;
import java.math.BigInteger;
import java.util.Map;

/** Exact intermediate costs: a 1 EMC input producing 1,000 mB must retain 1/1,000 EMC per mB. */
public record RationalEmc(BigInteger numerator, BigInteger denominator) implements Comparable<RationalEmc> {
    public RationalEmc {
        if (denominator.signum() <= 0) throw new IllegalArgumentException("Nonpositive denominator");
        BigInteger gcd = numerator.gcd(denominator); numerator = numerator.divide(gcd); denominator = denominator.divide(gcd);
    }
    public static RationalEmc of(long value) { return new RationalEmc(BigInteger.valueOf(value), BigInteger.ONE); }
    public RationalEmc add(RationalEmc other) { return new RationalEmc(numerator.multiply(other.denominator).add(other.numerator.multiply(denominator)), denominator.multiply(other.denominator)); }
    public RationalEmc multiply(int count) { return new RationalEmc(numerator.multiply(BigInteger.valueOf(count)), denominator); }
    public RationalEmc divide(int count) { return new RationalEmc(numerator, denominator.multiply(BigInteger.valueOf(count))); }
    public Long whole() {
        BigInteger result = numerator.divide(denominator);
        if (result.signum() <= 0 || result.compareTo(BigInteger.valueOf(Long.MAX_VALUE)) >= 0) return null;
        return result.longValueExact();
    }
    @Override public int compareTo(RationalEmc other) { return numerator.multiply(other.denominator).compareTo(other.numerator.multiply(denominator)); }
    public static RationalEmc cost(Map<String, Integer> inputs, Map<String, RationalEmc> precise, Map<String, Long> known, int count) {
        if (inputs.isEmpty() || count <= 0) return null;
        RationalEmc result = of(0);
        for (var input : inputs.entrySet()) {
            RationalEmc value = precise.get(input.getKey());
            if (value == null && known.containsKey(input.getKey())) value = of(known.get(input.getKey()));
            if (value == null || value.numerator.signum() < 0) return null;
            result = result.add(value.multiply(input.getValue()));
        }
        if (result.numerator.signum() <= 0) return null;
        // Bound pathological fractions as well as final values; report rather than spend unbounded time on a loop.
        if (result.numerator.bitLength() > 4096 || result.denominator.bitLength() > 4096) return null;
        return result.divide(count);
    }
}
