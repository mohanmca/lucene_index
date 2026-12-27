package com.example.codesearch.service;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.LowerCaseFilter;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.Tokenizer;
import org.apache.lucene.analysis.core.FlattenGraphFilter;
import org.apache.lucene.analysis.miscellaneous.WordDelimiterGraphFilter;
import org.apache.lucene.analysis.miscellaneous.WordDelimiterIterator;
import org.apache.lucene.analysis.standard.StandardTokenizer;

import static org.apache.lucene.analysis.miscellaneous.WordDelimiterGraphFilter.GENERATE_NUMBER_PARTS;
import static org.apache.lucene.analysis.miscellaneous.WordDelimiterGraphFilter.GENERATE_WORD_PARTS;
import static org.apache.lucene.analysis.miscellaneous.WordDelimiterGraphFilter.PRESERVE_ORIGINAL;
import static org.apache.lucene.analysis.miscellaneous.WordDelimiterGraphFilter.SPLIT_ON_CASE_CHANGE;

/** Splits names such as org.apache.LuceneConfig into their words, and keeps the whole name as well. */
final class CodeAnalyzer extends Analyzer {

    private static final int SPLITTING =
            GENERATE_WORD_PARTS | GENERATE_NUMBER_PARTS | SPLIT_ON_CASE_CHANGE | PRESERVE_ORIGINAL;

    private final boolean forIndexing;

    private CodeAnalyzer(boolean forIndexing) {
        this.forIndexing = forIndexing;
    }

    static Analyzer forIndexing() {
        return new CodeAnalyzer(true);
    }

    static Analyzer forQueries() {
        return new CodeAnalyzer(false);
    }

    @Override
    protected TokenStreamComponents createComponents(String field) {
        Tokenizer tokenizer = new StandardTokenizer();
        // true: each part keeps its own position, so that only the matching part gets highlighted
        TokenStream tokens = new WordDelimiterGraphFilter(
                tokenizer, true, WordDelimiterIterator.DEFAULT_WORD_DELIM_TABLE, SPLITTING, null);
        if (forIndexing) {
            // An index can't store alternatives of different lengths, while a query can use them
            tokens = new FlattenGraphFilter(tokens);
        }
        return new TokenStreamComponents(tokenizer, new LowerCaseFilter(tokens));
    }

    @Override
    protected TokenStream normalize(String field, TokenStream in) {
        return new LowerCaseFilter(in);
    }
}
