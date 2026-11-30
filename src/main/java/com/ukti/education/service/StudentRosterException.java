package com.ukti.education.service;

/**
 * Roster change rejected (edit / renumber / archive / restore).
 * Codes: NOT_FOUND (404), ROLL_TAKEN (409), BAD_REQUEST (400).
 */
public class StudentRosterException extends RuntimeException {
    private final String code;

    public StudentRosterException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
