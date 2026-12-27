package com.example.codesearch.controller;

import com.example.codesearch.service.SearchMode;
import org.springframework.core.convert.converter.Converter;
import org.springframework.stereotype.Component;

import java.util.Locale;

/** Accepts mode=semantic as well as mode=SEMANTIC; anything unknown is answered with 400. */
@Component
public class SearchModeConverter implements Converter<String, SearchMode> {

    @Override
    public SearchMode convert(String source) {
        return SearchMode.valueOf(source.trim().toUpperCase(Locale.ROOT));
    }
}
