package kz.iitu.medicineplatform.ml;

import java.util.List;

/**
 * L2-regularised logistic regression trained by full-batch gradient descent.
 *
 * <p>Deliberately plain: the point of the rework is honest features and an honest
 * split, not a stronger learner. Class weights balance the two labels so the model
 * cannot win by always predicting the majority.
 */
public final class LogisticRegression {

    public record Model(double[] weights, double bias) {
        public double probability(double[] features) {
            double score = bias;
            for (int i = 0; i < weights.length; i++) {
                score += weights[i] * features[i];
            }
            score = Math.max(-30.0, Math.min(30.0, score));
            return 1.0 / (1.0 + Math.exp(-score));
        }
    }

    private final int iterations;
    private final double learningRate;
    private final double l2;

    public LogisticRegression(int iterations, double learningRate, double l2) {
        this.iterations = iterations;
        this.learningRate = learningRate;
        this.l2 = l2;
    }

    public Model fit(List<double[]> features, List<Integer> labels) {
        if (features.isEmpty()) {
            throw new IllegalArgumentException("Cannot train on an empty set");
        }
        int dimensions = features.get(0).length;
        double[] weights = new double[dimensions];
        double bias = 0.0;

        long positives = labels.stream().filter(label -> label == 1).count();
        long negatives = labels.size() - positives;
        // Weight each class by the inverse of its frequency.
        double positiveWeight = positives == 0 ? 0.0 : (double) labels.size() / (2.0 * positives);
        double negativeWeight = negatives == 0 ? 0.0 : (double) labels.size() / (2.0 * negatives);

        for (int iteration = 0; iteration < iterations; iteration++) {
            double[] gradient = new double[dimensions];
            double biasGradient = 0.0;
            double weightSum = 0.0;

            for (int row = 0; row < features.size(); row++) {
                double[] x = features.get(row);
                int label = labels.get(row);
                double weight = label == 1 ? positiveWeight : negativeWeight;
                double score = bias;
                for (int i = 0; i < dimensions; i++) {
                    score += weights[i] * x[i];
                }
                score = Math.max(-30.0, Math.min(30.0, score));
                double probability = 1.0 / (1.0 + Math.exp(-score));
                double error = (probability - label) * weight;
                for (int i = 0; i < dimensions; i++) {
                    if (x[i] != 0.0) {
                        gradient[i] += error * x[i];
                    }
                }
                biasGradient += error;
                weightSum += weight;
            }

            double scale = weightSum == 0.0 ? 1.0 : weightSum;
            for (int i = 0; i < dimensions; i++) {
                weights[i] -= learningRate * (gradient[i] / scale + l2 * weights[i]);
            }
            bias -= learningRate * (biasGradient / scale);
        }
        return new Model(weights, bias);
    }
}
