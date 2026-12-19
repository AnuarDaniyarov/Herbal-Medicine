package kz.iitu.medicineplatform.ml;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/**
 * Threshold-free and threshold-based scores for a binary classifier, with
 * bootstrap confidence intervals (spec item C3).
 *
 * <p>A point estimate from 74 compounds says very little on its own; the interval is
 * what shows whether the model is distinguishable from chance at all.
 */
public final class BinaryMetrics {

    public record Scored(int label, double probability) {}

    public record Interval(double value, double low, double high) {}

    public record Summary(double rocAuc, double prAuc, double balancedAccuracy, double brier, int positives,
                          int negatives) {}

    private BinaryMetrics() {}

    /** Mann-Whitney form of ROC-AUC, with ties counted as half a win. */
    public static double rocAuc(List<Scored> scored) {
        List<Scored> positives = scored.stream().filter(s -> s.label() == 1).toList();
        List<Scored> negatives = scored.stream().filter(s -> s.label() == 0).toList();
        if (positives.isEmpty() || negatives.isEmpty()) {
            return Double.NaN;
        }
        double wins = 0.0;
        for (Scored positive : positives) {
            for (Scored negative : negatives) {
                if (positive.probability() > negative.probability()) wins += 1.0;
                else if (positive.probability() == negative.probability()) wins += 0.5;
            }
        }
        return wins / ((double) positives.size() * negatives.size());
    }

    /** Average precision: the area under the precision-recall curve. */
    public static double prAuc(List<Scored> scored) {
        List<Scored> ordered = new ArrayList<>(scored);
        ordered.sort(Comparator.comparingDouble(Scored::probability).reversed());
        long totalPositives = ordered.stream().filter(s -> s.label() == 1).count();
        if (totalPositives == 0) {
            return Double.NaN;
        }
        double sum = 0.0;
        int seenPositives = 0;
        for (int i = 0; i < ordered.size(); i++) {
            if (ordered.get(i).label() == 1) {
                seenPositives++;
                sum += (double) seenPositives / (i + 1);
            }
        }
        return sum / totalPositives;
    }

    /** Mean of sensitivity and specificity, which a majority guess cannot inflate. */
    public static double balancedAccuracy(List<Scored> scored, double threshold) {
        int truePositive = 0, falseNegative = 0, trueNegative = 0, falsePositive = 0;
        for (Scored item : scored) {
            boolean predicted = item.probability() >= threshold;
            if (item.label() == 1) {
                if (predicted) truePositive++; else falseNegative++;
            } else {
                if (predicted) falsePositive++; else trueNegative++;
            }
        }
        double sensitivity = truePositive + falseNegative == 0
                ? Double.NaN : (double) truePositive / (truePositive + falseNegative);
        double specificity = trueNegative + falsePositive == 0
                ? Double.NaN : (double) trueNegative / (trueNegative + falsePositive);
        return (sensitivity + specificity) / 2.0;
    }

    /** Mean squared error of the probabilities: rewards calibration, not just ranking. */
    public static double brier(List<Scored> scored) {
        if (scored.isEmpty()) return Double.NaN;
        double sum = 0.0;
        for (Scored item : scored) {
            double error = item.probability() - item.label();
            sum += error * error;
        }
        return sum / scored.size();
    }

    public static Summary summarize(List<Scored> scored) {
        return new Summary(
                rocAuc(scored),
                prAuc(scored),
                balancedAccuracy(scored, 0.5),
                brier(scored),
                (int) scored.stream().filter(s -> s.label() == 1).count(),
                (int) scored.stream().filter(s -> s.label() == 0).count());
    }

    /**
     * Percentile bootstrap interval for any of the scores above, resampling whole
     * compounds with replacement.
     */
    public static Interval bootstrap(List<Scored> scored, java.util.function.ToDoubleFunction<List<Scored>> metric,
                                     int repeats, long seed) {
        double point = metric.applyAsDouble(scored);
        if (scored.isEmpty()) {
            return new Interval(point, Double.NaN, Double.NaN);
        }
        Random random = new Random(seed);
        List<Double> samples = new ArrayList<>(repeats);
        for (int repeat = 0; repeat < repeats; repeat++) {
            List<Scored> resampled = new ArrayList<>(scored.size());
            for (int i = 0; i < scored.size(); i++) {
                resampled.add(scored.get(random.nextInt(scored.size())));
            }
            double value = metric.applyAsDouble(resampled);
            if (!Double.isNaN(value)) {
                samples.add(value);
            }
        }
        if (samples.isEmpty()) {
            return new Interval(point, Double.NaN, Double.NaN);
        }
        samples.sort(Comparator.naturalOrder());
        return new Interval(point, percentile(samples, 2.5), percentile(samples, 97.5));
    }

    private static double percentile(List<Double> sorted, double percentile) {
        if (sorted.isEmpty()) return Double.NaN;
        double rank = percentile / 100.0 * (sorted.size() - 1);
        int low = (int) Math.floor(rank);
        int high = (int) Math.ceil(rank);
        if (low == high) return sorted.get(low);
        return sorted.get(low) + (rank - low) * (sorted.get(high) - sorted.get(low));
    }
}
