package kz.iitu.medicineplatform.search;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

/**
 * Shared query analysis for the unified search and the assistant (spec item B2).
 *
 * <p>Both used to tokenize on their own, and only the unified search applied stemming.
 * The assistant therefore matched raw inflected forms: a question about
 * "показания валерианы" never found the Valeriana claims, because "валерианы" is not
 * a substring of "Валериана" and not equal to the token "валериана". Queries about
 * indeclinable names such as "гинкго билоба" worked, which masked the defect.
 *
 * <p>Stemming is intentionally applied to BOTH sides: the query terms and the tokens
 * taken from a claim. Stemming only the query would still fail exact-token comparisons.
 */
@Component
public class SearchTermAnalyzer {

    private static final Pattern TOKEN_SPLIT = Pattern.compile("[^\\p{L}\\p{N}]+");

    /** Russian and English function words that carry no retrieval signal. */
    private static final Set<String> STOP_WORDS = Set.of(
            "а", "без", "бы", "в", "во", "для", "до", "же", "за", "из", "или", "как", "ли",
            "на", "над", "не", "но", "об", "от", "по", "под", "при", "со", "что", "это",
            "есть", "можно", "какие", "какой", "какая", "про",
            "and", "for", "from", "the", "with", "what"
    );

    /** Kazakh query words mapped to Russian equivalents present in the knowledge base. */
    private static final Map<String, List<String>> ALIASES = Map.of(
            "ұйқы", List.of("бессонница", "валериана", "седативное"),
            "жөтел", List.of("кашель", "тимьян", "солодка", "отхаркивающее"),
            "бауыр", List.of("печень", "расторопша", "гепатопротекторное")
    );

    /**
     * Suffixes stripped by the lightweight Russian stemmer, longest first so that
     * "иями" is removed before "ями". Kept identical to the previous private
     * implementation in the unified search so its benchmark behaviour does not move.
     */
    private static final String[] ENDINGS = {
            "иями", "ями", "ами", "его", "ого", "ему", "ому", "ее", "ие", "ые", "ая", "яя",
            "ое", "ый", "ий", "ой", "ую", "юю", "ых", "их", "ам", "ям", "ом", "ем", "ах", "ях",
            "ов", "ев", "ей", "ы", "и", "а", "я", "у", "ю", "е", "о"
    };

    /** Lowercases and NFKC-normalizes free text before tokenizing. */
    public String normalize(String text) {
        if (text == null) {
            return "";
        }
        return Normalizer.normalize(text.toLowerCase(Locale.ROOT), Normalizer.Form.NFKC);
    }

    /** Strips a common Russian inflectional ending, leaving a stem of at least 3 characters. */
    public String stem(String token) {
        if (token == null || token.length() < 4) {
            return token;
        }
        for (String ending : ENDINGS) {
            if (token.endsWith(ending) && token.length() - ending.length() >= 3) {
                return token.substring(0, token.length() - ending.length());
            }
        }
        return token;
    }

    /**
     * Query terms: stemmed, stop-worded, alias-expanded, order preserved and capped.
     * The cap keeps the per-term repository round trips bounded.
     */
    public List<String> queryTerms(String text, int limit) {
        return TOKEN_SPLIT.splitAsStream(normalize(text))
                .filter(this::significant)
                .map(this::stem)
                .flatMap(token -> Stream.concat(
                        Stream.of(token),
                        ALIASES.entrySet().stream()
                                .filter(entry -> token.startsWith(entry.getKey()))
                                .flatMap(entry -> entry.getValue().stream())
                                .map(this::stem)))
                .distinct()
                .limit(limit)
                .collect(Collectors.toCollection(LinkedHashSet::new))
                .stream()
                .toList();
    }

    /** Document-side tokens: stemmed the same way, for exact-token comparison against query terms. */
    public Set<String> documentTokens(String text) {
        return TOKEN_SPLIT.splitAsStream(normalize(text))
                .filter(this::significant)
                .map(this::stem)
                .collect(Collectors.toSet());
    }

    private boolean significant(String token) {
        return token.length() >= 2 && !STOP_WORDS.contains(token);
    }

    /** Shortest stem pair still considered the same word by {@link #tokenMatches}. */
    private static final int PREFIX_MATCH_MIN = 4;

    /**
     * True when two stems denote the same word, tolerating a one-rule disagreement
     * in the suffix stripper.
     *
     * <p>The stripper is a suffix list, not a morphological analyser, so a noun whose
     * stem ends in an adjectival ending stems inconsistently: "зверобоя" loses "я" and
     * yields "зверобо", while the stored "зверобой" loses "ой" and yields "звероб".
     * Exact equality rejected that pair, so a question about противопоказания зверобоя
     * found nothing even though the substring query had matched the row. Treating one
     * stem as a match for the other when it is a prefix of it fixes that whole class
     * without touching the stripper, whose behaviour the search benchmark depends on.
     */
    public boolean tokenMatches(String queryStem, String documentStem) {
        if (queryStem == null || documentStem == null) {
            return false;
        }
        if (queryStem.equals(documentStem)) {
            return true;
        }
        int shared = Math.min(queryStem.length(), documentStem.length());
        if (shared < PREFIX_MATCH_MIN) {
            return false;
        }
        return queryStem.startsWith(documentStem) || documentStem.startsWith(queryStem);
    }

    /** Counts how many distinct query terms are present among the document tokens. */
    public long countMatches(java.util.Collection<String> queryTerms, Set<String> documentTokens) {
        return queryTerms.stream()
                .filter(term -> documentTokens.stream().anyMatch(token -> tokenMatches(term, token)))
                .count();
    }

    /** Exposed so callers can keep their own cap while sharing the token rules. */
    public List<String> queryTerms(String text) {
        return queryTerms(text, 8);
    }

    /** Used by tests to assert the stemmer covers the forms that broke the assistant. */
    public static List<String> endingsForTest() {
        return Arrays.stream(ENDINGS).toList();
    }
}
