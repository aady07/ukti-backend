package com.ukti.education.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** Active + archived students of a class, returned after every roster change so the UI updates without a refetch. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ClassRosterResponse {

    private List<StudentResponse> students;
    private List<StudentResponse> archived;
}
