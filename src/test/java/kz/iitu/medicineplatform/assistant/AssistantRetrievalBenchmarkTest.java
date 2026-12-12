package kz.iitu.medicineplatform.assistant;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import kz.iitu.medicineplatform.knowledge.KnowledgeClaimResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Acceptance benchmark for the assistant's evidence retrieval (spec item B2).
 *
 * <p>Runs against the real seeded knowledge base: the claims live in PostgreSQL-only
 * migrations, so H2 has nothing to retrieve from. The question set is in
 * {@code assistant-retrieval-benchmark.tsv}. The thresholds are the spec's:
 * Recall@5 at least 0.8 and MRR at least 0.7 on answerable questions, and
 * NO_EVIDENCE for at least 90 % of the questions the knowledge base cannot answer.
 *
 * <p>By default the test profile keeps vector search off, so this measures the keyword
 * path that CI can run. To measure the hybrid path and tune the vector cut-off, start
 * the embedding service ({@code docker compose --profile semantic-search up -d
 * embeddings}) and run:
 * <pre>
 * ./mvnw test -Dtest=AssistantRetrievalBenchmarkTest -Dsearch.vector.enabled=true \
 *     -Dsearch.embedding.url=http://127.0.0.1:8082 -Dbenchmark.sweep=0.10,0.12,0.14
 * </pre>
 * The sweep prints the metrics for each cut-off; the assertions use the configured one.
 */
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
class AssistantRetrievalBenchmarkTest {

    private static final int K = 5;

    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer("pgvector/pgvector:pg17")
                    .withDatabaseName("medicine_platform")
                    .withUsername("postgres")
                    .withPassword("test-password")
                    .withInitScript("init-pgvector.sql");

    @DynamicPropertySource
    static void postgresProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
    }

    @Autowired private AssistantService assistant;
    @Autowired private JdbcTemplate jdbc;

    @Value("${search.vector.enabled:false}") private boolean vectorEnabled;
    @Value("${search.vector.max-distance:0.12}") private double maxDistance;

    private record Case(String language, String question, List<String> expectedTitles) {
        boolean answerable() {
            return !expectedTitles.isEmpty();
        }
    }

    private record Result(double recallAtK, double mrr, double noEvidenceRate,
                          Map<String, double[]> perLanguage, List<String> misses, List<String> falseAnswers) { }

    @Test
    void retrievalMeetsTheSpecThresholds() throws IOException {
        List<Case> cases = loadCases();
        Map<String, Long> idByTitle = new HashMap<>();
        jdbc.query("SELECT id, title FROM knowledge_claims",
                row -> { idByTitle.put(row.getString("title"), row.getLong("id")); });

        List<Case> answerable = cases.stream().filter(Case::answerable).toList();
        List<Case> unanswerable = cases.stream().filter(c -> !c.answerable()).toList();
        assertTrue(answerable.size() >= 50, "the spec asks for at least 50 answerable questions");
        assertTrue(unanswerable.size() >= 20, "too few questions without an answer to measure NO_EVIDENCE");
        assertTrue(answerable.stream().map(Case::language).collect(Collectors.toSet())
                .containsAll(Set.of("ru", "kk", "en")), "the set must cover ru, kk and en");
        for (Case c : cases) {
            // ask() answers these with SAFETY_REDIRECT and never retrieves.
            assertFalse(SafetyPolicy.requiresSafetyRedirect(c.question()), "safety-redirected: " + c.question());
            c.expectedTitles().forEach(title ->
                    assertTrue(idByTitle.containsKey(title), "no claim titled \"" + title + "\""));
        }

        String sweep = System.getProperty("benchmark.sweep");
        if (vectorEnabled && sweep != null) {
            Object target = AopTestUtils.getUltimateTargetObject(assistant);
            for (String value : sweep.split(",")) {
                double cutOff = Double.parseDouble(value.trim());
                ReflectionTestUtils.setField(target, "vectorMaxDistance", cutOff);
                Result r = evaluate(answerable, unanswerable, idByTitle);
                System.out.printf("SWEEP max-distance %.3f: Recall@%d %.3f, MRR %.3f, NO_EVIDENCE %.3f%n",
                        cutOff, K, r.recallAtK(), r.mrr(), r.noEvidenceRate());
            }
            ReflectionTestUtils.setField(target, "vectorMaxDistance", maxDistance);
        }

        Result r = evaluate(answerable, unanswerable, idByTitle);
        System.out.printf("%nAssistant retrieval benchmark (%s): %d answerable, %d without an answer%n",
                vectorEnabled ? "hybrid, max-distance " + maxDistance : "keyword only",
                answerable.size(), unanswerable.size());
        System.out.printf("  Recall@%d     %.3f   (spec >= 0.80)%n", K, r.recallAtK());
        System.out.printf("  MRR          %.3f   (spec >= 0.70)%n", r.mrr());
        System.out.printf("  NO_EVIDENCE  %.3f   (spec >= 0.90)%n", r.noEvidenceRate());
        new TreeMap<>(r.perLanguage()).forEach((lang, v) -> System.out.printf(
                "  %s: Recall@%d %.3f, MRR %.3f over %d%n", lang, K, v[0] / v[2], v[1] / v[2], (int) v[2]));
        if (!r.misses().isEmpty()) System.out.println("Misses:\n" + String.join("\n", r.misses()));
        if (!r.falseAnswers().isEmpty()) {
            System.out.println("Answered without evidence:\n" + String.join("\n", r.falseAnswers()));
        }

        assertTrue(r.recallAtK() >= 0.80, "Recall@5 " + r.recallAtK());
        assertTrue(r.mrr() >= 0.70, "MRR " + r.mrr());
        assertTrue(r.noEvidenceRate() >= 0.90, "NO_EVIDENCE rate " + r.noEvidenceRate());
    }

    private Result evaluate(List<Case> answerable, List<Case> unanswerable, Map<String, Long> idByTitle) {
        double recallSum = 0;
        double reciprocalRankSum = 0;
        List<String> misses = new ArrayList<>();
        Map<String, double[]> perLanguage = new HashMap<>();

        for (Case c : answerable) {
            Set<Long> expected = c.expectedTitles().stream().map(idByTitle::get).collect(Collectors.toSet());
            List<Long> ranked = assistant.retrieveEvidence(c.question()).stream()
                    .map(KnowledgeClaimResponse::id).limit(K).toList();

            long found = ranked.stream().filter(expected::contains).count();
            double recall = (double) found / expected.size();
            int firstHit = -1;
            for (int i = 0; i < ranked.size(); i++) {
                if (expected.contains(ranked.get(i))) { firstHit = i + 1; break; }
            }
            double reciprocalRank = firstHit > 0 ? 1.0 / firstHit : 0.0;

            recallSum += recall;
            reciprocalRankSum += reciprocalRank;
            double[] lang = perLanguage.computeIfAbsent(c.language(), key -> new double[3]);
            lang[0] += recall;
            lang[1] += reciprocalRank;
            lang[2] += 1;
            if (recall < 1.0) {
                misses.add(String.format("  [%s] %s -> rank %s, got %s, expected %s",
                        c.language(), c.question(), firstHit > 0 ? firstHit : "-", ranked, expected));
            }
        }

        int noEvidence = 0;
        List<String> falseAnswers = new ArrayList<>();
        for (Case c : unanswerable) {
            List<Long> ranked = assistant.retrieveEvidence(c.question()).stream()
                    .map(KnowledgeClaimResponse::id).toList();
            if (ranked.isEmpty()) {
                noEvidence++;
            } else {
                falseAnswers.add(String.format("  [%s] %s -> %s", c.language(), c.question(), ranked));
            }
        }

        return new Result(recallSum / answerable.size(), reciprocalRankSum / answerable.size(),
                (double) noEvidence / unanswerable.size(), perLanguage, misses, falseAnswers);
    }

    private static List<Case> loadCases() throws IOException {
        try (InputStream in = AssistantRetrievalBenchmarkTest.class
                .getResourceAsStream("/assistant-retrieval-benchmark.tsv")) {
            assertTrue(in != null, "benchmark file is missing");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines()
                    .filter(line -> !line.isBlank() && !line.startsWith("#"))
                    .map(line -> {
                        String[] cols = line.split("\t");
                        assertTrue(cols.length == 3, "expected 3 tab-separated columns: " + line);
                        List<String> titles = "-".equals(cols[2].trim()) ? List.of()
                                : Arrays.stream(cols[2].split("\\|")).map(String::trim).toList();
                        return new Case(cols[0].trim(), cols[1].trim(), titles);
                    })
                    .toList();
        }
    }
}
