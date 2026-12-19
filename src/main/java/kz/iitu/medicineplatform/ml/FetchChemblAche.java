package kz.iitu.medicineplatform.ml;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Fetches human acetylcholinesterase IC50 measurements from the ChEMBL web API and
 * writes them to a local CSV, so that training itself stays offline and reproducible
 * (R15 / C3).
 *
 * <p>Separate step on purpose: the network is not a build dependency. Training reads
 * the CSV if it is there and works without it, so a clone with no network still
 * trains on IMPPAT alone.
 *
 * <p>Two phases, because the activity endpoint does not return InChIKeys and the
 * audit established the full InChIKey as the only acceptable merge key:
 * <ol>
 *   <li>activities for target CHEMBL220, IC50, nM, Homo sapiens;</li>
 *   <li>the InChIKey of every molecule those activities reference.</li>
 * </ol>
 *
 * <p>ChEMBL data is licensed CC BY-SA 3.0. The CSV lands in the git-ignored
 * {@code data/processed/}, so nothing is redistributed by committing. Check the
 * licence before publishing a model artifact trained on it.
 */
public final class FetchChemblAche {

    private static final String BASE = "https://www.ebi.ac.uk/chembl/api/data";
    private static final String TARGET = "CHEMBL220";
    private static final int PAGE = 1000;
    /** The API rejects very long URLs, so molecule ids are requested in chunks. */
    private static final int MOLECULE_CHUNK = 50;
    private static final String USER_AGENT = "medicine-platform-research-baseline/1.0";

    private FetchChemblAche() {}

    private record Activity(String moleculeId, String value, String relation, String assayId) {}

    public static void main(String[] args) throws Exception {
        Path output = Path.of("data", "processed", "chembl-ache.csv");
        for (int i = 0; i < args.length - 1; i++) {
            if ("--out".equals(args[i])) output = Path.of(args[i + 1]);
        }

        // HTTP/1.1 on purpose: over HTTP/2 this endpoint closes the stream early and
        // the client fails with "EOF reached while reading" on the first request.
        HttpClient client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(30))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        ObjectMapper mapper = new ObjectMapper();

        List<Activity> activities = fetchActivities(client, mapper);
        System.out.printf("Activities fetched: %d%n", activities.size());

        Set<String> moleculeIds = new LinkedHashSet<>();
        for (Activity activity : activities) {
            moleculeIds.add(activity.moleculeId());
        }
        System.out.printf("Distinct molecules: %d%n", moleculeIds.size());

        Map<String, String> inchiKeyByMolecule = fetchInchiKeys(client, mapper, moleculeIds);
        System.out.printf("Molecules with an InChIKey: %d%n", inchiKeyByMolecule.size());

        int written = 0;
        int withoutKey = 0;
        StringBuilder csv = new StringBuilder("inchi_key,molecule_chembl_id,standard_value,relation,assay_chembl_id\n");
        for (Activity activity : activities) {
            String inchiKey = inchiKeyByMolecule.get(activity.moleculeId());
            if (inchiKey == null || inchiKey.isBlank()) {
                withoutKey++;
                continue;
            }
            csv.append(inchiKey).append(',')
                    .append(activity.moleculeId()).append(',')
                    .append(activity.value()).append(',')
                    .append(activity.relation()).append(',')
                    .append(activity.assayId() == null ? "" : activity.assayId()).append('\n');
            written++;
        }

        Files.createDirectories(output.getParent());
        Files.writeString(output, csv.toString());
        System.out.printf("Rows written: %d (skipped %d without an InChIKey)%n", written, withoutKey);
        System.out.println("Output: " + output.toAbsolutePath());
        System.out.println();
        System.out.println("ChEMBL data is CC BY-SA 3.0. The file is git-ignored; check the licence "
                + "before publishing any artifact trained on it.");
    }

    private static List<Activity> fetchActivities(HttpClient client, ObjectMapper mapper) throws Exception {
        List<Activity> activities = new ArrayList<>();
        int offset = 0;
        while (true) {
            String url = BASE + "/activity.json"
                    + "?target_chembl_id=" + TARGET
                    + "&standard_type=IC50"
                    + "&standard_units=nM"
                    + "&target_organism=" + URLEncoder.encode("Homo sapiens", StandardCharsets.UTF_8)
                    + "&only=" + URLEncoder.encode(
                            "molecule_chembl_id,standard_value,standard_relation,assay_chembl_id",
                            StandardCharsets.UTF_8)
                    + "&limit=" + PAGE + "&offset=" + offset;
            JsonNode root = getJson(client, mapper, url);
            JsonNode page = root.path("activities");
            if (!page.isArray() || page.isEmpty()) break;
            for (JsonNode node : page) {
                String moleculeId = node.path("molecule_chembl_id").asText("");
                String value = node.path("standard_value").asText("");
                String relation = node.path("standard_relation").asText("");
                if (moleculeId.isBlank() || value.isBlank() || relation.isBlank()) continue;
                activities.add(new Activity(moleculeId, value, relation,
                        node.path("assay_chembl_id").asText("")));
            }
            int total = root.path("page_meta").path("total_count").asInt(-1);
            offset += PAGE;
            System.out.printf("  activities %d/%s%n", Math.min(offset, total < 0 ? offset : total),
                    total < 0 ? "?" : String.valueOf(total));
            if (total >= 0 && offset >= total) break;
        }
        return activities;
    }

    private static Map<String, String> fetchInchiKeys(HttpClient client, ObjectMapper mapper,
                                                      Set<String> moleculeIds) throws Exception {
        Map<String, String> keys = new LinkedHashMap<>();
        List<String> ids = new ArrayList<>(moleculeIds);
        for (int start = 0; start < ids.size(); start += MOLECULE_CHUNK) {
            List<String> chunk = ids.subList(start, Math.min(start + MOLECULE_CHUNK, ids.size()));
            String url = BASE + "/molecule.json"
                    + "?molecule_chembl_id__in=" + String.join(",", chunk)
                    + "&only=" + URLEncoder.encode("molecule_chembl_id,molecule_structures",
                            StandardCharsets.UTF_8)
                    + "&limit=" + MOLECULE_CHUNK;
            JsonNode root = getJson(client, mapper, url);
            for (JsonNode node : root.path("molecules")) {
                String moleculeId = node.path("molecule_chembl_id").asText("");
                String inchiKey = node.path("molecule_structures").path("standard_inchi_key").asText("");
                if (!moleculeId.isBlank() && !inchiKey.isBlank()) {
                    keys.put(moleculeId, inchiKey);
                }
            }
            System.out.printf("  molecules %d/%d%n", Math.min(start + MOLECULE_CHUNK, ids.size()), ids.size());
        }
        return keys;
    }

    private static JsonNode getJson(HttpClient client, ObjectMapper mapper, String url) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
                .timeout(Duration.ofSeconds(120))
                .GET()
                .build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("ChEMBL returned HTTP " + response.statusCode() + " for " + url);
        }
        return mapper.readTree(response.body());
    }
}
