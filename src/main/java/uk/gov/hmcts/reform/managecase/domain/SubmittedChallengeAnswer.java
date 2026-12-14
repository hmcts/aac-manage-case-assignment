package uk.gov.hmcts.reform.managecase.domain;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import static uk.gov.hmcts.reform.managecase.api.errorhandling.noc.NoCValidationError.NOC_QUESTION_ID_REQUIRED;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class SubmittedChallengeAnswer {

    @JsonProperty("question_id")
    @NotNull(message = NOC_QUESTION_ID_REQUIRED)
    @Schema(description = "Question ID for which the answer relates to", 
            requiredMode = RequiredMode.REQUIRED, example = "Question1")
    private String questionId;

    @Schema(description = "Submitted answer value", 
            requiredMode = RequiredMode.REQUIRED, example = "Answer for Question1")
    private String value;
}
