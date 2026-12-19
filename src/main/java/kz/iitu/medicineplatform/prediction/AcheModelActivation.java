package kz.iitu.medicineplatform.prediction;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Decides at startup whether the AChE model version is active, and refreshes its
 * metrics from the artifact's metrics.json (spec item C4).
 *
 * <p>Migration V5 declared the model active unconditionally, so a clean clone without
 * the artifact advertised a model it could not run. Activation now follows the artifact:
 * present and valid, or inactive and the endpoint answers 503 MODEL_NOT_LOADED.
 *
 * <p>Metrics are copied from metrics.json rather than written by hand in SQL, which is
 * how the numbers in V5, V6, the documentation and the warning string drifted apart.
 */
@Component
public class AcheModelActivation {

    private static final Logger log = LoggerFactory.getLogger(AcheModelActivation.class);

    private final ModelVersionRepository modelVersions;
    private final AChEBaselinePredictionProvider baselineProvider;
    private final ObjectMapper objectMapper;

    public AcheModelActivation(ModelVersionRepository modelVersions,
                               AChEBaselinePredictionProvider baselineProvider) {
        this.modelVersions = modelVersions;
        this.baselineProvider = baselineProvider;
        // No ObjectMapper bean is exposed in this application, which is why the
        // prediction configuration also builds its own.
        this.objectMapper = new ObjectMapper();
    }

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void synchronizeWithArtifact() {
        var rows = modelVersions.findAll().stream()
                .filter(version -> AcheModelArtifact.ACTIVITY_CODE.equals(version.getActivityCode()))
                .toList();
        if (rows.isEmpty()) {
            return;
        }

        AcheModelArtifact artifact;
        try {
            artifact = baselineProvider.loadArtifact();
        } catch (ModelNotLoadedException exception) {
            for (ModelVersion version : rows) {
                if (version.isActive()) {
                    version.setActive(false);
                    modelVersions.save(version);
                }
            }
            log.warn("AChE model artifact did not load, so the model version is marked inactive: {}",
                    exception.getMessage());
            return;
        }

        String metricsJson = null;
        if (artifact.metrics() != null) {
            try {
                metricsJson = objectMapper.writeValueAsString(artifact.metrics());
            } catch (com.fasterxml.jackson.core.JsonProcessingException exception) {
                log.warn("Could not serialize metrics.json for the model version: {}", exception.getMessage());
            }
        }

        for (ModelVersion version : rows) {
            boolean matches = artifact.modelVersion().equals(version.getVersion());
            version.setActive(matches);
            if (matches && metricsJson != null) {
                version.setMetricsJson(metricsJson);
                version.setTrainingDataDescription(describe(artifact));
            }
            modelVersions.save(version);
        }
        log.info("AChE artifact loaded: schema {}, model {} {}. Active row set accordingly.",
                artifact.schemaVersion(), artifact.modelName(), artifact.modelVersion());
    }

    private String describe(AcheModelArtifact artifact) {
        var data = artifact.metrics() == null ? null : artifact.metrics().path("data");
        if (data == null || data.isMissingNode()) {
            return "Local artifact " + artifact.modelVersion() + "; no metrics file.";
        }
        return String.format("%d compounds (%d active, %d inactive), %d scaffolds; %s",
                data.path("compounds").asInt(), data.path("positives").asInt(), data.path("negatives").asInt(),
                data.path("distinctScaffolds").asInt(), artifact.metrics().path("evaluation").asText(""));
    }
}
