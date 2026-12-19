package kz.iitu.medicineplatform.search;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import kz.iitu.medicineplatform.knowledge.ClaimType;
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

    /**
     * Kazakh and English query words and phrases mapped to terms that occur in the
     * Russian knowledge base, loaded from {@code search/aliases.tsv}.
     */
    private static final Map<String, List<String>> WORD_ALIASES;
    private static final Map<String, List<String>> PHRASE_ALIASES;

    /** A query word matches a single-word alias when it starts with it and adds at most this many letters. */
    private static final int MAX_ALIAS_SUFFIX = 5;

    static {
        Map<String, List<String>> words = new LinkedHashMap<>();
        Map<String, List<String>> phrases = new LinkedHashMap<>();
        try (InputStream in = SearchTermAnalyzer.class.getResourceAsStream("/search/aliases.tsv")) {
            if (in == null) {
                throw new IllegalStateException("search/aliases.tsv is missing from the classpath");
            }
            new String(in.readAllBytes(), StandardCharsets.UTF_8).lines()
                    .filter(line -> !line.isBlank() && !line.startsWith("#"))
                    .forEach(line -> {
                        String[] cols = line.split("\t");
                        if (cols.length != 2) {
                            throw new IllegalStateException("search/aliases.tsv: expected alias<TAB>expansions: " + line);
                        }
                        // Tokenized like a question, so "st john's wort" becomes "st john s wort".
                        String alias = String.join(" ", TOKEN_SPLIT.split(Normalizer.normalize(
                                cols[0].trim().toLowerCase(Locale.ROOT), Normalizer.Form.NFKC)));
                        List<String> expansions = Arrays.stream(cols[1].split(","))
                                .map(String::trim).filter(s -> !s.isEmpty()).toList();
                        (alias.contains(" ") ? phrases : words).put(alias, expansions);
                    });
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
        WORD_ALIASES = Map.copyOf(words);
        PHRASE_ALIASES = Map.copyOf(phrases);
    }

    /** What a question asks about, matched against a claim's type. Checked in this order. */
    private static final Map<ClaimType, Pattern> INTENT_PATTERNS = intentPatterns();

    private static Map<ClaimType, Pattern> intentPatterns() {
        int flags = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
        Map<ClaimType, Pattern> patterns = new LinkedHashMap<>();
        patterns.put(ClaimType.INTERACTION, Pattern.compile(
                "(?<![\\p{L}\\p{N}])(взаимодейств|совместим|совместн|вместе|сочетан|сочета|алкогол|антидепрессант|барбитурат|контрацептив|циклоспорин|гликозид|антикоагулянт|варфарин|снотворн|седативн|өзара|бірге|interact|combine|combined|together|antidepressant|aspirin|warfarin|alcohol|sedative|contraceptive|glycoside)[\\p{L}\\p{N}]*",
                flags));
        patterns.put(ClaimType.CONTRAINDICATION, Pattern.compile(
                "(?<![\\p{L}\\p{N}])(противопоказан|нельзя|вред|ограничен|запрещ|аллерг|давлен|гипертенз|тромб|флебит|варикоз|сезімтал|қауіп|қысым|қарсы\\s+көрсет|contraindicat|unsafe|safety|risk|allerg|hypertension|blood\\s+pressure|harm|avoid)[\\p{L}\\p{N}]*",
                flags));
        patterns.put(ClaimType.INDICATION, Pattern.compile(
                "(?<![\\p{L}\\p{N}])(от|при|для|помогает|лечит|применя|показан|улучш|профилакт|көмектес|арналған|қарсы|used|treat|relief|benefit|support|for|helps?)[\\p{L}\\p{N}]*",
                flags));
        return patterns;
    }

    /**
     * The claim type a question asks about, or null when it names none. Interaction
     * is checked first because "with" questions often also contain "для"/"при".
     */
    public ClaimType detectIntent(String text) {
        String normalized = normalize(text);
        for (Map.Entry<ClaimType, Pattern> entry : INTENT_PATTERNS.entrySet()) {
            if (entry.getValue().matcher(normalized).find()) {
                return entry.getKey();
            }
        }
        return null;
    }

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
        String normalized = normalize(text);
        // Phrase aliases first ("milk thistle", "қан кет"): their expansions carry the
        // meaning, while the separate words ("milk", "thistle") match nothing.
        String padded = " " + String.join(" ", TOKEN_SPLIT.split(normalized)) + " ";
        Stream<String> phraseExpansions = PHRASE_ALIASES.entrySet().stream()
                .filter(entry -> padded.contains(" " + entry.getKey()))
                .flatMap(entry -> entry.getValue().stream());
        Stream<String> wordTerms = TOKEN_SPLIT.splitAsStream(normalized)
                .filter(this::significant)
                .flatMap(token -> Stream.concat(
                        Stream.of(token),
                        wordAliases(token).stream()));
        return Stream.concat(phraseExpansions, wordTerms)
                .flatMap(term -> TOKEN_SPLIT.splitAsStream(normalize(term)))
                .filter(this::significant)
                .map(this::stem)
                .distinct()
                .limit(limit)
                .collect(Collectors.toCollection(LinkedHashSet::new))
                .stream()
                .toList();
    }

    /**
     * The question's concepts: each significant word, or alias phrase, together with
     * the stems of its expansions. The assistant's "at least two matches" rule counts
     * concepts, not terms. Counting terms let one word vouch for itself twice: "blood
     * pressure" expands to "гипертензия" and "давление", and a question about garlic and
     * blood pressure qualified a licorice claim on that phrase alone.
     */
    public List<Set<String>> queryConcepts(String text) {
        String normalized = normalize(text);
        String padded = " " + String.join(" ", TOKEN_SPLIT.split(normalized)) + " ";
        List<Set<String>> concepts = new java.util.ArrayList<>();
        PHRASE_ALIASES.entrySet().stream()
                .filter(entry -> padded.contains(" " + entry.getKey()))
                .forEach(entry -> concepts.add(stems(entry.getValue().stream())));
        TOKEN_SPLIT.splitAsStream(normalized)
                .filter(this::significant)
                .distinct()
                .forEach(token -> concepts.add(stems(Stream.concat(Stream.of(token), wordAliases(token).stream()))));
        return concepts;
    }

    /** How many concepts have at least one stem among the document tokens. */
    public long countMatchedConcepts(List<Set<String>> concepts, Set<String> documentTokens) {
        return concepts.stream()
                .filter(concept -> countMatches(concept, documentTokens) > 0)
                .count();
    }

    private Set<String> stems(Stream<String> terms) {
        return terms.flatMap(term -> TOKEN_SPLIT.splitAsStream(normalize(term)))
                .filter(this::significant)
                .map(this::stem)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private List<String> wordAliases(String token) {
        return WORD_ALIASES.entrySet().stream()
                .filter(entry -> token.startsWith(entry.getKey())
                        && token.length() - entry.getKey().length() <= MAX_ALIAS_SUFFIX)
                .flatMap(entry -> entry.getValue().stream())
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
        // 12 rather than 8: alias expansions add terms, and a cap that drops the
        // question's own words in favour of expansions would lose its subject.
        return queryTerms(text, 12);
    }

    /** Used by tests to assert the stemmer covers the forms that broke the assistant. */
    public static List<String> endingsForTest() {
        return Arrays.stream(ENDINGS).toList();
    }
}
