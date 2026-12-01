package com.delivery.io;

import com.delivery.dto.input.InputIssue;
import java.util.List;
import java.util.stream.Collectors;

public class InputValidationException extends IllegalArgumentException {
    private final List<InputIssue> issues;
    public InputValidationException(List<InputIssue> issues) {
        super("Ошибки входных данных:\n" + issues.stream().map(i -> i.location() + ": " + i.message()).collect(Collectors.joining("\n")));
        this.issues = List.copyOf(issues);
    }
    public List<InputIssue> getIssues() { return issues; }
}
