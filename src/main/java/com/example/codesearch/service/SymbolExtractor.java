package com.example.codesearch.service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds the names of classes and functions that are introduced by a keyword, for typeahead. */
final class SymbolExtractor {

    record Symbol(String name, int line) {
    }

    // At the start of a line apart from modifiers, so that comments and strings rarely match
    private static final Pattern DECLARATION = Pattern.compile(
            "^\\s*(?:(?:public|protected|private|static|final|abstract|sealed|non-sealed|strictfp|export|default|async)\\s+)*"
                    + "(?:class|@?interface|enum|record|trait|struct|def|function)\\s+([A-Za-z_$][\\w$]*)");

    private SymbolExtractor() {
    }

    static List<Symbol> extract(String content) {
        List<Symbol> symbols = new ArrayList<>();
        int number = 0;
        for (String line : content.split("\\R", -1)) {
            number++;
            if (line.length() > 1000) {
                continue; // minified
            }
            Matcher matcher = DECLARATION.matcher(line);
            if (matcher.find()) {
                symbols.add(new Symbol(matcher.group(1), number));
            }
        }
        return symbols;
    }
}
