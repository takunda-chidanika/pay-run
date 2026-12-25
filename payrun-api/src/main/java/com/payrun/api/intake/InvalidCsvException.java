package com.payrun.api.intake;

import java.util.List;

public class InvalidCsvException extends RuntimeException {

    private final List<String> errors;

    public InvalidCsvException(List<String> errors) {
        super("The CSV file is not valid");
        this.errors = List.copyOf(errors);
    }

    public List<String> errors() {
        return errors;
    }
}
