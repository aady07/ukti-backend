package com.ukti.education.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

/** PATCH a student: either field may be omitted (null = unchanged). */
@Data
public class UpdateStudentRequest {

    @Size(max = 120, message = "name must be at most 120 characters")
    private String name;

    @Size(max = 20, message = "rollNumber must be at most 20 characters")
    private String rollNumber;
}
