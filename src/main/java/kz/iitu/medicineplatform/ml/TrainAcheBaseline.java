package kz.iitu.medicineplatform.ml;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import kz.iitu.medicineplatform.chem.MoleculeFeaturizer;

/**
 * Trains the AChE exploratory baseline and writes the model artifact plus metrics.json.
 *
 * <pre>
 *   java -cp target/classes:&lt;deps&gt; kz.iitu.medicineplatform.ml.TrainAcheBaseline \
 *        --data data/processed --out data/processed/ache-baseline-model.json
 * </pre>
 *
 * <p>Evaluation follows spec item C3: grouped cross-validation over Bemis-Murcko
 * scaffolds, repeated with several seeds, reported against a majority-class and a
 * random-label baseline, with bootstrap intervals. Nothing here is written by hand
 * into SQL or documentation; the backend reads metrics.json.
 *
 * <p>No timestamps are written, so two runs with the same seed produce byte-identical
 * files.
 */
public final class TrainAcheBaseline {

    private static final String MODEL_NAME = "AChE ECFP4 logistic baseline";
    private static final String MODEL_VERSION = "0.2.0";
    private static final int SCHEMA_VERSION = 2;
    private static final int FOLDS = 5;
    private static final int REPEATS = 10;
    private static final int BOOTSTRAP_REPEATS = 1000;
    private static final long BASE_SEED = 20261210L;

    public static void main(String[] args) throws Exception {
        Path dataDirectory = Path.of(argument(args, "--data", "data/processed"));
        Path output = Path.of(argument(args, "--out", "data/processed/ache-baseline-model.json"));

        AcheDataset.LoadReport report = AcheDataset.load(dataDirectory);
        List<AcheDataset.Compound> compounds = report.compounds();
        System.out.printf("Measurement rows for the activity: %d (used: %d exact, %d censored)%n",
                report.measurementRows(), report.usedEqual(), report.usedCensored());
        System.out.printf("Compounds: %d | distinct scaffolds: %d | dropped: %d conflicting, %d unparsable, %d duplicate structures%n",
                compounds.size(), report.distinctScaffolds(), report.conflictingLabels(),
                report.unparsableStructures(), report.duplicateStructures());

        long positives = compounds.stream().filter(c -> c.label() == 1).count();
        long negatives = compounds.size() - positives;
        System.out.printf("Labels: %d active, %d inactive%n", positives, negatives);
        if (compounds.size() < 30 || positives < 10 || negatives < 10) {
            throw new IllegalStateException("Not enough labelled compounds to train: " + compounds.size());
        }

        // Out-of-fold probabilities per repeat, keyed by structure so they can be averaged
        // per compound. Bootstrapping the pooled rows instead would treat the same
        // compound's ten correlated predictions as ten independent observations and
        // report an interval far tighter than the data supports.
        Map<String, double[]> probabilityByStructure = new LinkedHashMap<>();
        for (AcheDataset.Compound compound : compounds) {
            probabilityByStructure.put(compound.canonicalSmiles(), new double[REPEATS]);
        }
        List<Double> rocAucPerRepeat = new ArrayList<>();
        for (int repeat = 0; repeat < REPEATS; repeat++) {
            Map<String, Double> fold = crossValidate(compounds, BASE_SEED + repeat);
            List<BinaryMetrics.Scored> repeatScored = new ArrayList<>();
            for (AcheDataset.Compound compound : compounds) {
                Double probability = fold.get(compound.canonicalSmiles());
                if (probability == null) continue;
                probabilityByStructure.get(compound.canonicalSmiles())[repeat] = probability;
                repeatScored.add(new BinaryMetrics.Scored(compound.label(), probability));
            }
            double repeatRoc = BinaryMetrics.rocAuc(repeatScored);
            if (!Double.isNaN(repeatRoc)) {
                rocAucPerRepeat.add(repeatRoc);
            }
        }

        // One row per compound: its mean out-of-fold probability across the repeats.
        List<BinaryMetrics.Scored> pooled = compounds.stream()
                .map(compound -> {
                    double[] values = probabilityByStructure.get(compound.canonicalSmiles());
                    double mean = java.util.Arrays.stream(values).average().orElse(Double.NaN);
                    return new BinaryMetrics.Scored(compound.label(), mean);
                })
                .toList();

        BinaryMetrics.Interval rocAuc = BinaryMetrics.bootstrap(pooled, BinaryMetrics::rocAuc, BOOTSTRAP_REPEATS, BASE_SEED);
        BinaryMetrics.Interval prAuc = BinaryMetrics.bootstrap(pooled, BinaryMetrics::prAuc, BOOTSTRAP_REPEATS, BASE_SEED + 1);
        BinaryMetrics.Interval balanced = BinaryMetrics.bootstrap(pooled,
                scored -> BinaryMetrics.balancedAccuracy(scored, 0.5), BOOTSTRAP_REPEATS, BASE_SEED + 2);
        BinaryMetrics.Interval brier = BinaryMetrics.bootstrap(pooled, BinaryMetrics::brier, BOOTSTRAP_REPEATS, BASE_SEED + 3);

        // Baselines on the same labels: a constant prediction and a random one.
        double prevalence = (double) positives / compounds.size();
        List<BinaryMetrics.Scored> majority = compounds.stream()
                .map(c -> new BinaryMetrics.Scored(c.label(), prevalence)).toList();
        Random randomBaselineSource = new Random(BASE_SEED + 99);
        List<BinaryMetrics.Scored> randomBaseline = compounds.stream()
                .map(c -> new BinaryMetrics.Scored(c.label(), randomBaselineSource.nextDouble())).toList();

        System.out.println();
        System.out.printf("ROC-AUC per repeat: min %.3f, max %.3f (how much the split itself moves the score)%n",
                rocAucPerRepeat.stream().mapToDouble(Double::doubleValue).min().orElse(Double.NaN),
                rocAucPerRepeat.stream().mapToDouble(Double::doubleValue).max().orElse(Double.NaN));
        System.out.println("Scaffold-grouped " + FOLDS + "-fold CV, " + REPEATS
                + " repeats, averaged per compound (95% bootstrap interval over compounds):");
        printMetric("ROC-AUC", rocAuc);
        printMetric("PR-AUC", prAuc);
        printMetric("Balanced accuracy", balanced);
        printMetric("Brier", brier);
        System.out.printf("Baseline majority-class : ROC-AUC %.3f  PR-AUC %.3f  Brier %.3f%n",
                BinaryMetrics.rocAuc(majority), BinaryMetrics.prAuc(majority), BinaryMetrics.brier(majority));
        System.out.printf("Baseline random labels  : ROC-AUC %.3f  PR-AUC %.3f%n",
                BinaryMetrics.rocAuc(randomBaseline), BinaryMetrics.prAuc(randomBaseline));

        boolean distinguishable = !Double.isNaN(rocAuc.low()) && rocAuc.low() > 0.5;
        System.out.println();
        System.out.println(distinguishable
                ? "The lower bound of ROC-AUC is above 0.5: the model is distinguishable from chance on this split."
                : "The lower bound of ROC-AUC is NOT above 0.5: on a scaffold split this model is "
                  + "not distinguishable from random. This is a result, not a bug.");

        // Final model on every compound, which is what inference will load.
        LogisticRegression learner = new LogisticRegression(600, 0.5, 1e-4);
        LogisticRegression.Model model = learner.fit(
                compounds.stream().map(AcheDataset.Compound::features).toList(),
                compounds.stream().map(AcheDataset.Compound::label).toList());

        ObjectMapper mapper = new ObjectMapper();
        writeArtifact(mapper, output, model, compounds, report, distinguishable);
        Path metricsPath = output.resolveSibling("metrics.json");
        writeMetrics(mapper, metricsPath, compounds, report, rocAuc, prAuc, balanced, brier,
                majority, randomBaseline, distinguishable);
        Path markdownPath = Path.of("docs", "ml-baseline-metrics.md");
        writeMetricsMarkdown(markdownPath, compounds, report, rocAuc, prAuc, balanced, brier,
                majority, randomBaseline, distinguishable);

        System.out.println();
        System.out.println("Artifact: " + output.toAbsolutePath());
        System.out.println("Metrics : " + metricsPath.toAbsolutePath());
        System.out.println("Doc tbl : " + markdownPath.toAbsolutePath());
    }

    /** One repeat: scaffold groups are shuffled into folds, so a scaffold is never split. */
    private static Map<String, Double> crossValidate(List<AcheDataset.Compound> compounds, long seed) {
        Map<String, List<AcheDataset.Compound>> byScaffold = new LinkedHashMap<>();
        for (AcheDataset.Compound compound : compounds) {
            byScaffold.computeIfAbsent(compound.scaffold(), key -> new ArrayList<>()).add(compound);
        }
        List<String> scaffolds = new ArrayList<>(byScaffold.keySet());
        scaffolds.sort(Comparator.naturalOrder());
        java.util.Collections.shuffle(scaffolds, new Random(seed));

        Map<String, Double> outOfFold = new LinkedHashMap<>();
        for (int fold = 0; fold < FOLDS; fold++) {
            List<double[]> trainFeatures = new ArrayList<>();
            List<Integer> trainLabels = new ArrayList<>();
            List<AcheDataset.Compound> testCompounds = new ArrayList<>();
            for (int i = 0; i < scaffolds.size(); i++) {
                List<AcheDataset.Compound> group = byScaffold.get(scaffolds.get(i));
                if (i % FOLDS == fold) {
                    testCompounds.addAll(group);
                } else {
                    for (AcheDataset.Compound compound : group) {
                        trainFeatures.add(compound.features());
                        trainLabels.add(compound.label());
                    }
                }
            }
            if (testCompounds.isEmpty() || trainLabels.stream().distinct().count() < 2) {
                continue;
            }
            LogisticRegression.Model model = new LogisticRegression(600, 0.5, 1e-4).fit(trainFeatures, trainLabels);
            for (AcheDataset.Compound compound : testCompounds) {
                outOfFold.put(compound.canonicalSmiles(), model.probability(compound.features()));
            }
        }
        return outOfFold;
    }

    private static void writeArtifact(ObjectMapper mapper, Path output, LogisticRegression.Model model,
                                      List<AcheDataset.Compound> compounds, AcheDataset.LoadReport report,
                                      boolean distinguishable) throws Exception {
        ObjectNode root = mapper.createObjectNode();
        root.put("schemaVersion", SCHEMA_VERSION);
        root.put("modelName", MODEL_NAME);
        root.put("modelVersion", MODEL_VERSION);
        root.put("activityCode", AcheDataset.ACTIVITY_CODE);
        root.put("featureKind", "ECFP4");
        root.put("featureCount", MoleculeFeaturizer.FINGERPRINT_BITS);

        ObjectNode threshold = root.putObject("threshold");
        threshold.put("standardType", "IC50");
        threshold.put("unit", "nM");
        threshold.put("activeAtOrBelow", AcheDataset.THRESHOLD_NM);

        ArrayNode weights = root.putArray("weights");
        for (double weight : model.weights()) {
            weights.add(weight);
        }
        root.put("bias", model.bias());

        ObjectNode training = root.putObject("training");
        training.put("source", "IMPPAT 3.0 local import");
        training.put("compounds", compounds.size());
        training.put("distinctScaffolds", report.distinctScaffolds());
        training.put("positives", (int) compounds.stream().filter(c -> c.label() == 1).count());
        training.put("negatives", (int) compounds.stream().filter(c -> c.label() == 0).count());
        training.put("split", "scaffold-grouped " + FOLDS + "-fold CV, " + REPEATS + " repeats");
        training.put("distinguishableFromChance", distinguishable);

        // Training fingerprints let inference measure how far a query is from what the
        // model has seen, which is what the OUT_OF_DOMAIN flag reports.
        ArrayNode domain = root.putArray("trainingFingerprints");
        for (AcheDataset.Compound compound : compounds) {
            ArrayNode bits = domain.addArray();
            BitSet fingerprint = compound.fingerprint();
            for (int bit = fingerprint.nextSetBit(0); bit >= 0; bit = fingerprint.nextSetBit(bit + 1)) {
                bits.add(bit);
            }
        }

        Files.createDirectories(output.toAbsolutePath().getParent());
        mapper.writerWithDefaultPrettyPrinter().writeValue(output.toFile(), root);
    }

    private static void writeMetrics(ObjectMapper mapper, Path path, List<AcheDataset.Compound> compounds,
                                     AcheDataset.LoadReport report, BinaryMetrics.Interval rocAuc,
                                     BinaryMetrics.Interval prAuc, BinaryMetrics.Interval balanced,
                                     BinaryMetrics.Interval brier, List<BinaryMetrics.Scored> majority,
                                     List<BinaryMetrics.Scored> randomBaseline, boolean distinguishable)
            throws Exception {
        ObjectNode root = mapper.createObjectNode();
        root.put("modelName", MODEL_NAME);
        root.put("modelVersion", MODEL_VERSION);
        root.put("activityCode", AcheDataset.ACTIVITY_CODE);
        root.put("evaluation", "scaffold-grouped " + FOLDS + "-fold cross-validation, " + REPEATS + " repeats");
        root.put("intervalMethod", "percentile bootstrap over compounds, " + BOOTSTRAP_REPEATS + " resamples");
        root.put("distinguishableFromChance", distinguishable);

        ObjectNode data = root.putObject("data");
        data.put("compounds", compounds.size());
        data.put("positives", (int) compounds.stream().filter(c -> c.label() == 1).count());
        data.put("negatives", (int) compounds.stream().filter(c -> c.label() == 0).count());
        data.put("distinctScaffolds", report.distinctScaffolds());
        data.put("measurementRows", report.measurementRows());
        data.put("exactMeasurementsUsed", report.usedEqual());
        data.put("censoredMeasurementsUsed", report.usedCensored());
        data.put("chemblRows", report.chemblRows());
        data.put("chemblMatchedCompounds", report.chemblMatchedCompounds());
        data.put("droppedConflicting", report.conflictingLabels());
        data.put("droppedUnparsable", report.unparsableStructures());
        data.put("droppedDuplicateStructures", report.duplicateStructures());

        ObjectNode metrics = root.putObject("metrics");
        putInterval(metrics, "rocAuc", rocAuc);
        putInterval(metrics, "prAuc", prAuc);
        putInterval(metrics, "balancedAccuracy", balanced);
        putInterval(metrics, "brier", brier);

        ObjectNode baselines = root.putObject("baselines");
        ObjectNode majorityNode = baselines.putObject("majorityClass");
        majorityNode.put("rocAuc", BinaryMetrics.rocAuc(majority));
        majorityNode.put("prAuc", BinaryMetrics.prAuc(majority));
        majorityNode.put("brier", BinaryMetrics.brier(majority));
        ObjectNode randomNode = baselines.putObject("randomLabels");
        randomNode.put("rocAuc", BinaryMetrics.rocAuc(randomBaseline));
        randomNode.put("prAuc", BinaryMetrics.prAuc(randomBaseline));

        ArrayNode caveats = root.putArray("caveats");
        caveats.add("Exploratory baseline only; the source labels carry UNVERIFIED provenance.");
        caveats.add("Scaffold-grouped evaluation; a random split would overstate generalization.");
        caveats.add("The source pools several original publications; cross-assay comparability is not established.");
        caveats.add("Charges are not neutralized and hypervalent atoms are not rejected during standardization.");
        caveats.add("Not a medical recommendation and not evidence of efficacy or safety.");

        mapper.writerWithDefaultPrettyPrinter().writeValue(path.toFile(), root);
    }

    /**
     * Writes the metrics table that docs/ml-baseline.md includes by reference.
     * The numbers in the documentation are generated here, never typed by hand
     * (C3/C4): a stale table in Markdown is how V5 and V6 drifted apart.
     */
    private static void writeMetricsMarkdown(Path path, List<AcheDataset.Compound> compounds,
                                             AcheDataset.LoadReport report, BinaryMetrics.Interval rocAuc,
                                             BinaryMetrics.Interval prAuc, BinaryMetrics.Interval balanced,
                                             BinaryMetrics.Interval brier, List<BinaryMetrics.Scored> majority,
                                             List<BinaryMetrics.Scored> randomBaseline, boolean distinguishable)
            throws Exception {
        StringBuilder out = new StringBuilder();
        out.append("<!-- Generated by kz.iitu.medicineplatform.ml.TrainAcheBaseline. Do not edit by hand. -->\n\n");
        out.append("Модель: **").append(MODEL_NAME).append("**, версия `").append(MODEL_VERSION).append("`.\n\n");
        out.append(String.format(Locale.ROOT,
                "Данные: %d соединений (%d активных, %d неактивных), %d различных каркасов Bemis–Murcko. "
                + "Из %d строк измерений использовано %d точных и %d цензурированных; отброшено %d с "
                + "конфликтующими метками, %d с неразбираемой структурой, %d дубликатов структуры.%n%n",
                compounds.size(), compounds.stream().filter(c -> c.label() == 1).count(),
                compounds.stream().filter(c -> c.label() == 0).count(), report.distinctScaffolds(),
                report.measurementRows(), report.usedEqual(), report.usedCensored(),
                report.conflictingLabels(), report.unparsableStructures(), report.duplicateStructures()));
        out.append(report.chemblRows() == 0
                ? "Источник: только локальный импорт IMPPAT 3.0; CSV ChEMBL отсутствует.\n\n"
                : String.format(Locale.ROOT,
                        "Источники: локальный импорт IMPPAT 3.0 и %d измерений ChEMBL (цель CHEMBL220, "
                        + "IC50, nM, Homo sapiens), сопоставленных по полному InChIKey; совпало %d "
                        + "соединений. Данные ChEMBL под лицензией CC BY-SA 3.0.%n%n",
                        report.chemblRows(), report.chemblMatchedCompounds()));
        out.append("Оценка: scaffold-grouped ").append(FOLDS).append("-fold кросс-валидация, ")
                .append(REPEATS).append(" повторов; 95% доверительный интервал — percentile bootstrap по ")
                .append("соединениям, ").append(BOOTSTRAP_REPEATS).append(" ресэмплов.\n\n");
        out.append("| Метрика | Значение | 95% ДИ | majority-class | случайные метки |\n");
        out.append("| --- | ---: | :---: | ---: | ---: |\n");
        appendMetricRow(out, "ROC-AUC", rocAuc, BinaryMetrics.rocAuc(majority), BinaryMetrics.rocAuc(randomBaseline));
        appendMetricRow(out, "PR-AUC", prAuc, BinaryMetrics.prAuc(majority), BinaryMetrics.prAuc(randomBaseline));
        appendMetricRow(out, "Balanced accuracy", balanced, Double.NaN, Double.NaN);
        appendMetricRow(out, "Brier", brier, BinaryMetrics.brier(majority), Double.NaN);
        out.append('\n');
        out.append(distinguishable
                ? "Нижняя граница ROC-AUC выше 0,5: на этом разбиении модель отличима от случайной.\n"
                : "**Нижняя граница ROC-AUC не выше 0,5: на разбиении по каркасам модель не отличима "
                  + "от случайной.** Это результат, а не дефект: такие предсказания нельзя использовать "
                  + "как основание для вывода об активности.\n");
        Files.createDirectories(path.getParent());
        Files.writeString(path, out.toString());
    }

    private static void appendMetricRow(StringBuilder out, String name, BinaryMetrics.Interval interval,
                                        double majority, double random) {
        out.append(String.format(Locale.ROOT, "| %s | %.3f | [%.3f, %.3f] | %s | %s |%n",
                name, interval.value(), interval.low(), interval.high(),
                Double.isNaN(majority) ? "—" : String.format(Locale.ROOT, "%.3f", majority),
                Double.isNaN(random) ? "—" : String.format(Locale.ROOT, "%.3f", random)));
    }

    private static void putInterval(ObjectNode parent, String name, BinaryMetrics.Interval interval) {
        ObjectNode node = parent.putObject(name);
        node.put("value", interval.value());
        node.put("ci95Low", interval.low());
        node.put("ci95High", interval.high());
    }

    private static void printMetric(String name, BinaryMetrics.Interval interval) {
        System.out.printf("  %-18s %.3f  [%.3f, %.3f]%n", name, interval.value(), interval.low(), interval.high());
    }

    private static String argument(String[] args, String name, String fallback) {
        for (int i = 0; i < args.length - 1; i++) {
            if (name.equals(args[i])) {
                return args[i + 1];
            }
        }
        return fallback;
    }
}
