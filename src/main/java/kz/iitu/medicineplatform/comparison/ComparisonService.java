package kz.iitu.medicineplatform.comparison;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import kz.iitu.medicineplatform.activity.ActivityMeasurementRepository;
import kz.iitu.medicineplatform.activity.ActivityMeasurementResponse;
import kz.iitu.medicineplatform.activity.AssayRepository;
import kz.iitu.medicineplatform.compound.Compound;
import kz.iitu.medicineplatform.compound.CompoundRepository;
import kz.iitu.medicineplatform.compound.CompoundSummaryResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ComparisonService {
    private static final String NOTICE = "Candidates are compared by matching assay and unit. Measurements remain as reported; values from different assays or units are not combined.";
    private final CompoundRepository compounds;
    private final ActivityMeasurementRepository measurements;
    private final AssayRepository assays;

    public ComparisonService(CompoundRepository compounds, ActivityMeasurementRepository measurements,
                             AssayRepository assays) {
        this.compounds = compounds;
        this.measurements = measurements;
        this.assays = assays;
    }

    @Transactional(readOnly = true)
    public ComparisonResponse compare(ComparisonRequest request) {
        String activityCode = request.activityCode() == null || request.activityCode().isBlank()
                || "all".equalsIgnoreCase(request.activityCode()) ? null : request.activityCode();
        if (activityCode != null && !assays.existsByActivityCode(activityCode)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Unknown activityCode: " + activityCode);
        }
        if (request.candidateIds().stream().distinct().count() != request.candidateIds().size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "candidateIds must not contain duplicates");
        }
        Map<Long, Compound> found = compounds.findAllById(request.candidateIds()).stream()
                .collect(Collectors.toMap(Compound::getId, Function.identity()));
        if (found.size() != request.candidateIds().size()) {
            List<Long> missing = request.candidateIds().stream().filter(id -> !found.containsKey(id)).toList();
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown compound IDs: " + missing);
        }
        var rows = activityCode == null
                ? measurements.findForComparison(request.candidateIds())
                : measurements.findByCompoundIdsAndActivityCode(request.candidateIds(), activityCode);
        Map<Long, List<ActivityMeasurementResponse>> byCompound = rows.stream()
                .map(ActivityMeasurementResponse::from)
                .collect(Collectors.groupingBy(item -> item.compoundId() == null ? -1L : item.compoundId()));
        List<ComparisonResponse.CandidateComparison> items = request.candidateIds().stream()
                .map(id -> new ComparisonResponse.CandidateComparison(CompoundSummaryResponse.from(found.get(id)),
                        byCompound.getOrDefault(id, List.of())))
                .toList();
        return new ComparisonResponse(activityCode == null ? "all" : activityCode, NOTICE, items);
    }
}
