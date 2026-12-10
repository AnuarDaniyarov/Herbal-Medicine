package kz.iitu.medicineplatform.assistant;

import java.util.List;
import kz.iitu.medicineplatform.knowledge.KnowledgeClaimResponse;
import org.springframework.stereotype.Component;

/** Safe initial provider: quotes publishable database claims and does not claim to be an LLM. */
@Component
public class SourceExtractiveAnswerGenerator implements AssistantAnswerGenerator {
    private static final String SOURCE_CITED_NOTE =
            " [составлено по источнику, экспертную проверку не проходило]";
    @Override
    public AssistantGeneration generate(String question, List<KnowledgeClaimResponse> evidence) {
        StringBuilder answer = new StringBuilder();
        answer.append("По вашему вопросу в базе знаний найдены следующие сведения с указанием источника:\n\n");
        for (int i = 0; i < evidence.size(); i++) {
            KnowledgeClaimResponse claim = evidence.get(i);
            String subject = claim.plantName() != null ? claim.plantName() : claim.preparationName();
            String type = claim.claimType() == null ? "СВЕДЕНИЕ" : claim.claimType().name();
            answer.append(i + 1).append(". ").append(subject == null ? "Объект" : subject)
                    .append(" — ").append(type).append(". ")
                    .append(claim.title()).append(": ")
                    .append(claim.claimText()).append("\n")
                    .append("   Источник: ").append(claim.source().title());
            if (claim.sourceLocator() != null && !claim.sourceLocator().isBlank()) {
                answer.append("; локатор: ").append(claim.sourceLocator());
            }
            answer.append(".");
            // State the review status per citation: a source-cited claim must never
            // be presented as if an expert had checked it.
            if (claim.reviewStatus() == kz.iitu.medicineplatform.knowledge.ReviewStatus.SOURCE_CITED) {
                answer.append(SOURCE_CITED_NOTE);
            }
            answer.append("\n\n");
        }
        answer.append("Это справочная выдержка из базы данных без медицинской интерпретации. "
                + "Для решения о лечении, дозировке или совместимости обратитесь к врачу или фармацевту.");
        return new AssistantGeneration(
                answer.toString(), "SOURCE_EXTRACTIVE", false,
                evidence.stream().map(KnowledgeClaimResponse::id).toList());
    }
}
