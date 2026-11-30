package com.ukti.education.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/** Several roll changes saved together (swaps and chains such as 1→2, 2→3, 3→1 are allowed). */
@Data
public class RenumberStudentsRequest {

    @NotEmpty(message = "changes are required")
    @Valid
    private List<Change> changes;

    @Data
    public static class Change {
        @NotBlank(message = "studentId is required")
        private String studentId;

        @NotBlank(message = "rollNumber is required")
        @Size(max = 20, message = "rollNumber must be at most 20 characters")
        private String rollNumber;
    }
}
