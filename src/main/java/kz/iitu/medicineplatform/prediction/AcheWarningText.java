package kz.iitu.medicineplatform.prediction;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Locale;

/**
 * Builds the user-facing caveat from metrics.json instead of a constant in the code.
 *
 * <p>Spec item C4: the numbers must live in one place. They used to be duplicated in
 * two migrations, in the documentation and in a hardcoded string, which drift apart
 * the moment the model is retrained.
 */
final class AcheWarningText {

    private static final String NO_METRICS =
            "Exploratory baseline. No metrics file accompanies the loaded artifact, so no performance "
            + "figure can be quoted. Not evidence of efficacy or safety and not medical advice.";

    private AcheWarningText() {}

    static String from(JsonNode metrics) {
        if (metrics == null || metrics.isMissingNode()) {
            return NO_METRICS;
        }
        JsonNode data = metrics.path("data");
        JsonNode roc = metrics.path("metrics").path("rocAuc");
        boolean distinguishable = metrics.path("distinguishableFromChance").asBoolean(false);

        StringBuilder text = new StringBuilder("Exploratory baseline for a single target. ");
        if (data.has("compounds")) {
            text.append(String.format(Locale.ROOT, "Trained on %d compounds (%d active, %d inactive) "
                            + "spanning %d distinct scaffolds. ",
                    data.path("compounds").asInt(), data.path("positives").asInt(),
                    data.path("negatives").asInt(), data.path("distinctScaffolds").asInt()));
        }
        if (metrics.hasNonNull("evaluation")) {
            text.append("Evaluation: ").append(metrics.path("evaluation").asText()).append(". ");
        }
        if (roc.has("value")) {
            text.append(String.format(Locale.ROOT, "ROC-AUC %.3f (95%% CI %.3f to %.3f). ",
                    roc.path("value").asDouble(), roc.path("ci95Low").asDouble(), roc.path("ci95High").asDouble()));
        }
        text.append(distinguishable
                ? "The interval stays above 0.5, so the model is distinguishable from chance on this split. "
                : "The interval includes 0.5, so on a scaffold split THIS MODEL IS NOT DISTINGUISHABLE FROM RANDOM. ");
        text.append("Not evidence of efficacy or safety and not medical advice.");
        return text.toString();
    }

    /** Appended when the query is unlike anything in the training set. */
    static String outOfDomainNote(double maxSimilarity, double threshold) {
        return String.format(Locale.ROOT,
                " OUT_OF_DOMAIN: the closest training compound has Tanimoto similarity %.2f, below the %.2f "
                + "threshold, so this structure lies outside the set the model was fitted on and the "
                + "probability should not be read as an estimate for it.",
                maxSimilarity, threshold);
    }
}
