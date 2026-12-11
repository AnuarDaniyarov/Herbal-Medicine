package kz.iitu.medicineplatform.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * B2: the assistant and the unified search must analyse query text identically.
 * These cases are the ones that failed against the live database: an inflected
 * plant name returned NO_EVIDENCE although a matching claim existed.
 */
class SearchTermAnalyzerTest {

    private final SearchTermAnalyzer analyzer = new SearchTermAnalyzer();

    @ParameterizedTest
    @DisplayName("Inflected Russian forms stem to a common stem")
    @CsvSource({
            "валерианы,валериан",
            "валериане,валериан",
            "валерианой,валериан",
            "ромашки,ромашк",
            "ромашке,ромашк",
            "зверобоя,зверобо",
            // The stemmer strips one trailing vowel, so "-ия" leaves "-и": that is the
            // behaviour the unified search already shipped and its benchmark depends on.
            "показания,показани",
            "противопоказания,противопоказани",
            "взаимодействия,взаимодействи"
    })
    void inflectedFormsShareAStem(String inflected, String expectedStem) {
        assertEquals(expectedStem, analyzer.stem(inflected));
    }

    @Test
    @DisplayName("The query form and the stored name reduce to the same stem")
    void queryAndDocumentAgreeOnStem() {
        // This is the exact failure: "валерианы" in the question vs "Валериана" in the row.
        List<String> queryTerms = analyzer.queryTerms("Какие показания к применению валерианы лекарственной?");
        Set<String> documentTokens = analyzer.documentTokens("Valeriana officinalis Валериана лекарственная");

        assertTrue(queryTerms.stream().anyMatch(documentTokens::contains),
                "a question about валерианы must share a stem with the Валериана row; terms=" + queryTerms);
    }

    @Test
    @DisplayName("Chamomile question matches the Matricaria row")
    void chamomileQuestionMatchesItsRow() {
        List<String> queryTerms = analyzer.queryTerms("Какие показания к применению ромашки аптечной?");
        Set<String> documentTokens = analyzer.documentTokens("Matricaria chamomilla Ромашка аптечная");

        assertTrue(queryTerms.stream().anyMatch(documentTokens::contains),
                "terms=" + queryTerms);
    }

    @Test
    @DisplayName("Indeclinable names still match, as they did before stemming was shared")
    void indeclinableNamesStillMatch() {
        List<String> queryTerms = analyzer.queryTerms("Какие показания у гинкго билоба?");
        Set<String> documentTokens = analyzer.documentTokens("Ginkgo biloba Гинкго двулопастный");

        assertTrue(queryTerms.stream().anyMatch(documentTokens::contains), "terms=" + queryTerms);
    }

    @Test
    @DisplayName("Stop words and single characters are dropped")
    void stopWordsAreDropped() {
        List<String> terms = analyzer.queryTerms("Какие есть противопоказания у зверобоя?");

        assertFalse(terms.contains("какие"), terms.toString());
        assertFalse(terms.contains("есть"), terms.toString());
        assertFalse(terms.contains("у"), terms.toString());
        assertTrue(terms.contains("зверобо"), terms.toString());
    }

    @Test
    @DisplayName("Kazakh aliases expand to Russian stems present in the knowledge base")
    void kazakhAliasesExpand() {
        List<String> terms = analyzer.queryTerms("жөтел");

        assertTrue(terms.stream().anyMatch(t -> t.startsWith("кашел") || t.startsWith("кашл")),
                "cough alias expected; terms=" + terms);
        assertTrue(terms.stream().anyMatch(t -> t.startsWith("солодк")), "licorice alias expected; terms=" + terms);
    }

    @Test
    @DisplayName("Term count stays capped so per-term repository calls stay bounded")
    void termCountIsCapped() {
        List<String> terms = analyzer.queryTerms(
                "показания противопоказания взаимодействия валерианы ромашки зверобоя мяты имбиря календулы эхинацеи");

        assertTrue(terms.size() <= 8, "expected at most 8 terms, got " + terms);
    }

    @Test
    @DisplayName("St John's wort matches despite inconsistent stemming of -ой / -я")
    void stJohnsWortMatchesAcrossSuffixRules() {
        // "зверобоя" -> "зверобо", stored "зверобой" -> "звероб": not equal, same word.
        List<String> queryTerms = analyzer.queryTerms("Какие есть противопоказания у зверобоя?");
        Set<String> documentTokens = analyzer.documentTokens("Hypericum perforatum Зверобой продырявленный");

        assertTrue(analyzer.countMatches(queryTerms, documentTokens) > 0,
                "terms=" + queryTerms + " docTokens=" + documentTokens);
    }

    @Test
    @DisplayName("Prefix tolerance does not collapse genuinely different words")
    void prefixToleranceStaysNarrow() {
        assertFalse(analyzer.tokenMatches("мят", "мед"), "different words must not match");
        assertFalse(analyzer.tokenMatches("ром", "ромашк"), "a three-letter stem is too short to match on");
        assertTrue(analyzer.tokenMatches("зверобо", "звероб"), "same word, one suffix rule apart");
        assertTrue(analyzer.tokenMatches("ромашк", "ромашк"), "identical stems always match");
    }

    @Test
    @DisplayName("Tokens shorter than four characters are left alone")
    void shortTokensAreNotStemmed() {
        assertEquals("чай", analyzer.stem("чай"));
        assertEquals("мед", analyzer.stem("мед"));
    }

    @Test
    @DisplayName("A stem never shrinks below three characters")
    void stemKeepsAtLeastThreeCharacters() {
        // "мята" is four characters, so the trailing vowel goes and "мят" remains.
        assertEquals("мят", analyzer.stem("мята"));
        // Stripping "ами" from "рамы" would leave too little, so the shorter rule applies.
        assertTrue(analyzer.stem("травами").length() >= 3, analyzer.stem("травами"));
    }
}
