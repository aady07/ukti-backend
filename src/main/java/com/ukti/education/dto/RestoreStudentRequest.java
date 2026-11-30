package com.ukti.education.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

/** Restore an archived student; rollNumber defaults to the roll they had when archived. */
@Data
public class RestoreStudentRequest {

    @Size(max = 20, message = "rollNumber must be at most 20 characters")
    private String rollNumber;
}
